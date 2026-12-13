#!/usr/bin/env python3
"""Checks a Lunar Client run against LunarFake, from outside the game.

  lunar_check.py <data dir> <prometheus folder> [seconds] [--run <command file> <output file>]
                 [--junit <file> <name>] [--coverage <jacococli.jar> <exec file>]

With --run it starts the game itself, from <command file> (lunar_client.py command's output, one argument per line),
with its output in <output file>, under Xvfb on Linux without a display, with Mesa's software OpenGL picked where it's
installed, and stops it once the check is done or the game exits. Otherwise it only watches a game started elsewhere.
With --junit it also writes the checks as JUnit XML, one test case each, in a test suite called <name>. With
--coverage it fetches the JaCoCo agent's data from the game (started with output=tcpserver on 127.0.0.1:%d) into
<exec file> before stopping it: the game is killed, so the agent never writes it on exit.

Waits up to [seconds] (300 by default) for the run to show, then passes or fails:
  - the game signed in: LunarFake's record (<data dir>/fake/record.txt) has the authenticator's success and the
    websocket's handshake;
  - the patch answered each service's login itself: lunar.log has its "<service> login: unlocked all" line, and
    LunarFake saw no RPC for those services, so none reached the server;
  - the cosmetics login made the player Lunar+ and sent a logo color (its "lunar+ #" and "logo #");
  - the patch found Lunar's staff mods and keeps them unlocked;
  - the patch logged no WARN or ERROR.
Exits 0 when all hold, 1 otherwise, with each check on its own line (and in $GITHUB_STEP_SUMMARY on Actions).
"""
import os
import shutil
import signal
import subprocess
import sys
import time
from xml.sax.saxutils import escape, quoteattr

# Where the game's JaCoCo agent serves its data (-javaagent:jacocoagent.jar=output=tcpserver,port=...).
JACOCO_PORT = 6300

# The services the patch answers, as LunarFake records them and as lunar.log names them.
SERVICES = {
    "lunarclient.websocket.cosmetic.v2.CosmeticService": "cosmetics",
    "lunarclient.websocket.emote.v1.EmoteService": "emotes",
    "lunarclient.websocket.spray.v1.SprayService": "sprays",
    "lunarclient.websocket.badge.v1.BadgeService": "badges",
}


def read(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as source:
            return source.read().splitlines()
    except OSError:
        return []


def results(root, folder):
    record = read(os.path.join(root, "fake", "record.txt"))
    log = read(os.path.join(folder, "logs", "lunar.log"))
    checks = [
        ("signed in to the fake authenticator", "auth success" in record),
        ("connected to the fake websocket", "handshake" in record),
    ]
    for service, name in sorted(SERVICES.items(), key=lambda item: item[1]):
        answered = any(" %s login: unlocked all" % name in line for line in log)
        reached = [line for line in record if line.startswith("rpc %s " % service)]
        checks.append(("%s login answered by the patch" % name, answered))
        checks.append(("no %s RPC reached the server" % name, not reached))
    logins = [line for line in log if " cosmetics login: unlocked all" in line]
    checks.append(("cosmetics login made the player Lunar+ with a logo color",
                   any(" lunar+ #" in line and " logo #" in line for line in logins)))
    checks.append(("staff mods found and kept unlocked", any(" staff mods: unlocked " in line for line in log)))
    problems = [line for line in log if " WARN " in line or " ERROR " in line]
    checks.append(("the patch logged no WARN or ERROR", not problems))
    return checks, record, problems


def start_game(command_file, output_file, cwd):
    with open(command_file, encoding="utf-8") as source:
        args = [line.rstrip("\r\n") for line in source if line.strip()]
    env = dict(os.environ, LIBGL_ALWAYS_SOFTWARE="1", GALLIUM_DRIVER="llvmpipe")
    if sys.platform.startswith("linux") and not os.environ.get("DISPLAY"):
        if not shutil.which("xvfb-run"):
            raise SystemExit("no display and no xvfb-run")
        # LWJGL 2 (1.12.2 and older) lists display modes with the xrandr command, so RANDR must be on.
        args = ["xvfb-run", "-a", "-s", "-screen 0 1280x720x24 +extension GLX +extension RANDR +render"] + args
        # Minecraft 26.3+ opens its window with SDL3, which needs EGL: Xvfb's GLX visuals aren't sRGB-capable.
        env["SDL_VIDEO_FORCE_EGL"] = "1"
    flags = {"creationflags": subprocess.CREATE_NEW_PROCESS_GROUP} if os.name == "nt" else {"start_new_session": True}
    output = open(output_file, "w", encoding="utf-8", errors="replace")
    return subprocess.Popen(args, stdout=output, stderr=subprocess.STDOUT, cwd=cwd, env=env, **flags)


def stop_game(game):
    if game.poll() is not None:
        return
    if os.name == "nt":
        subprocess.run(["taskkill", "/F", "/T", "/PID", str(game.pid)], stdout=subprocess.DEVNULL,
                       stderr=subprocess.DEVNULL)
    else:
        try:
            os.killpg(game.pid, signal.SIGKILL)
        except OSError:
            pass
    game.wait()


def option(argv, name):
    """Takes "<name> <a> <b>" out of argv; returns the two values, or None."""
    if name not in argv:
        return None
    at = argv.index(name)
    if len(argv) < at + 3:
        raise SystemExit(__doc__ % JACOCO_PORT)
    values = argv[at + 1:at + 3]
    del argv[at:at + 3]
    return values


def dump_coverage(jacococli, destination):
    """Fetches the agent's data; a game that never started the agent leaves no file, which CI reports."""
    try:
        subprocess.run(["java", "-jar", jacococli, "dump", "--address", "127.0.0.1", "--port", str(JACOCO_PORT),
                        "--destfile", destination, "--retry", "3"], stdout=subprocess.DEVNULL,
                       stderr=subprocess.STDOUT, timeout=60)
    except (OSError, subprocess.SubprocessError) as e:
        print("Could not fetch the game's coverage: %s" % e)


def write_junit(path, suite, checks, details):
    cases = []
    for name, ok in checks:
        case = "  <testcase classname=%s name=%s>" % (quoteattr(suite), quoteattr(name))
        if not ok:
            case += "\n    <failure message=%s>%s</failure>\n  " % (quoteattr("FAIL " + name), escape(details))
        cases.append(case + "</testcase>")
    failures = sum(1 for _, ok in checks if not ok)
    with open(path, "w", encoding="utf-8") as out:
        out.write('<?xml version="1.0" encoding="UTF-8"?>\n')
        out.write('<testsuite name=%s tests="%d" failures="%d" errors="0" skipped="0">\n'
                  % (quoteattr(suite), len(checks), failures))
        out.write("\n".join(cases) + "\n</testsuite>\n")


def main(argv):
    game = None
    argv = list(argv)
    run = option(argv, "--run")
    junit = option(argv, "--junit")
    coverage = option(argv, "--coverage")
    if len(argv) < 2:
        raise SystemExit(__doc__ % JACOCO_PORT)
    root, folder = argv[0], argv[1]
    deadline = time.time() + (float(argv[2]) if len(argv) > 2 else 300)
    if run:
        game = start_game(run[0], run[1], root)
    try:
        while True:
            checks, record, problems = results(root, folder)
            # Done once every login is in, or failed for sure (an RPC reached the server, the patch complained).
            settled = all(ok for _, ok in checks) or any(
                not ok for name, ok in checks if name.startswith("no ") or name.startswith("the patch"))
            if settled or time.time() > deadline or (game is not None and game.poll() is not None):
                break
            time.sleep(2)
    finally:
        exited = game is not None and game.poll() is not None
        if game is not None:
            if coverage and not exited:
                dump_coverage(coverage[0], coverage[1])
            stop_game(game)

    lines = ["%s %s" % ("PASS" if ok else "FAIL", name) for name, ok in checks]
    if exited:
        lines.append("The game exited early, with code %s; the last causes in its output:" % game.returncode)
        causes = [line.strip() for line in read(run[1]) if line.strip().startswith("Caused by")]
        lines += ["  " + line[:300] for line in causes[-5:]]
    lines += ["  " + line for line in problems[:20]]
    unanswered = sorted({line for line in record if line.startswith("rpc ") or line.startswith("http ")})
    if unanswered:
        lines.append("Requests LunarFake left unanswered:")
        lines += ["  " + line for line in unanswered]
    print("\n".join(lines))
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as out:
            out.write("```\n" + "\n".join(lines) + "\n```\n")
    if junit:
        write_junit(junit[0], junit[1], checks, "\n".join(lines))
    return 0 if all(ok for _, ok in checks) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
