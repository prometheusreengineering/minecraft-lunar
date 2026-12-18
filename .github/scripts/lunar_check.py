#!/usr/bin/env python3
"""Checks a Lunar Client run against LunarFake, from outside the game.

  lunar_check.py <data dir> <prometheus folder> [seconds] [--run <command file> <output file>]
                 [--junit <file> <name>] [--coverage <jacococli.jar> <exec file>] [--self-test]

With --run it starts the game itself, from <command file> (lunar_client.py command's output, one argument per line),
with its output in <output file>, under Xvfb on Linux without a display, with Mesa's software OpenGL picked where it's
installed, and stops it once the check is done or the game exits. Otherwise it only watches a game started elsewhere.
With --junit it also writes the checks as JUnit XML, one test case each, in a test suite called <name>. With
--coverage it fetches the JaCoCo agent's data from the game (started with output=tcpserver on 127.0.0.1:%d) into
<exec file> before stopping it: the game is killed, so the agent never writes it on exit.

With --run and --self-test it starts the game twice, with the patch's self test (SelfTest.java). The first launch
(-Dprometheus.lunar.selftest=write) makes a player's changes through Lunar's service stubs and locks the staff mods;
the second (read), in the same folders, has to restore them. The second launch's output and coverage go next to the
first's, with "-relaunch" in their names, its agent on the next port (the first's may not be free yet), and its checks
are named "relaunch: ...". Each launch is judged on what it added to LunarFake's record, which keeps growing, and
to lunar.log, which each game moves to lunar.1.log first.

With --run, a JVM crash writes its report (hs_err_pid<pid>.log) to <data dir>. A game that crashes in native code
(Windows' access violation) before it signed in is started once more: on Windows runners it sometimes does while
opening its window, before the patch has run. The crashed launch's output is kept, with "-crash" in its name.

Waits up to [seconds] (300 by default) for the run to show, then passes or fails:
  - the game signed in: LunarFake's record (<data dir>/fake/record.txt) has the authenticator's success and the
    websocket's handshake;
  - the patch answered each service's login itself: lunar.log has its "<service> login: unlocked all" line, and
    LunarFake saw no RPC for those services, so none reached the server;
  - the cosmetics login made the player Lunar+ and sent a logo color (its "lunar+ #" and "logo #");
  - the patch found Lunar's staff mods and keeps them unlocked;
  - the patch logged no WARN or ERROR;
  - with --self-test, the first launch saved every change and got its replies on the game's thread, the staff mods
    came back after being locked, and the second launch's logins restored the saves.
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
# A Windows process's exit code when it dies of an access violation (EXCEPTION_ACCESS_VIOLATION).
ACCESS_VIOLATION = 0xC0000005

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


# What the self test's first launch saves (SelfTest.java's constants), as lunar.log shows it.
SAVED = [
    ("outfit created, updated and selected", ["outfit 'Prometheus CI': created",
                                              "outfit 'Prometheus CI': updated with 2 cosmetic(s), saved",
                                              "outfit selection: saved"]),
    ("logo and Lunar+ colors saved", ["logo color #FFFFFF: equipped, saved", "lunar+ color #FFFF55: equipped, saved",
                                      "lunar+ plus: hidden, saved"]),
    ("badge, emotes and sprays saved", ["badge 3: equipped, saved", "equipped emotes: 2 saved",
                                        "equipped sprays: 1 saved"]),
    ("emote and spray used", ["emote 5: used, allowed", "spray 2: used, allowed"]),
]
# What the second launch's logins restore from those saves: Lunar's default outfit is saved along with ours.
RESTORED = [
    ("cosmetics login restored the outfits and colors",
     ["cosmetics login: unlocked all, artist tools on, lunar+ #FFFF55 (hidden), logo #FFFFFF, restored 2 outfit(s)"]),
    ("badges login restored the badge", ["badges login: unlocked all, restored badge 3"]),
    ("emotes login restored the emotes", ["emotes login: unlocked all, restored 2 equipped emote(s)"]),
    ("sprays login restored the sprays", ["sprays login: unlocked all, restored 1 equipped spray(s)"]),
    ("the saves match what the first launch made", ["self test: saves restored"]),
    ("the outfit was deleted", ["outfit 'Prometheus CI': deleted"]),
]


def logged(log, text):
    return any(" %s" % text in line for line in log)


def self_test_checks(log, mode):
    if mode == "write":
        checks = [("self test: " + name, all(logged(log, line) for line in lines)) for name, lines in SAVED]
        # the message names the threads the replies ran on; the line's own thread is the self test's
        replies = [line.split(" self test: 4 replies ran on ", 1)[1] for line in log if " self test: 4 replies ran on " in line]
        checks.append(("self test: replies ran on the game's thread",
                       bool(replies) and not any("Prometheus - Self Test" in threads for threads in replies)))
        checks.append(("self test: staff mods came back after being locked",
                       any(" self test: locked " in line and " unlocked again " in line for line in log)))
        checks.append(("self test: done", logged(log, "self test: write done")))
        return checks
    checks = [("self test: " + name, all(logged(log, line) for line in lines)) for name, lines in RESTORED]
    checks.append(("self test: done", logged(log, "self test: read done")))
    return checks


def log_start(folder):
    """Where a launch's lines start in lunar.log: its length and first line now."""
    log = read(os.path.join(folder, "logs", "lunar.log"))
    return len(log), log[0] if log else None


def results(root, folder, start=(0, (0, None)), mode=None):
    record = read(os.path.join(root, "fake", "record.txt"))[start[0]:]
    log = read(os.path.join(folder, "logs", "lunar.log"))
    # Each game's first log line moves the last run's lunar.log to lunar.1.log: then all of it is this launch's.
    length, first = start[1]
    if log and log[0] == first:
        log = log[length:]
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
    if mode:
        checks += self_test_checks(log, mode)
    problems = [line for line in log if " WARN " in line or " ERROR " in line]
    checks.append(("the patch logged no WARN or ERROR", not problems))
    return checks, record, problems


def start_game(command_file, output_file, cwd, jvm=(), port=JACOCO_PORT):
    with open(command_file, encoding="utf-8") as source:
        args = [line.rstrip("\r\n") for line in source if line.strip()]
    # The first argument is Java: JVM options go right after it. A crash's report goes where CI uploads it from.
    error_file = "-XX:ErrorFile=" + os.path.join(os.path.abspath(cwd), "hs_err_pid%p.log")
    args = args[:1] + [error_file] + list(jvm) + args[1:]
    # A relaunch's agent can't have the first game's port: it may not be free yet, and the agent then stops the JVM.
    agent = "port=%d" % JACOCO_PORT
    args = [arg.replace(agent, "port=%d" % port) if arg.startswith("-javaagent:") else arg for arg in args]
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


def dump_coverage(jacococli, destination, port=JACOCO_PORT):
    """Fetches the agent's data; a game that never started the agent leaves no file, which CI reports."""
    try:
        subprocess.run(["java", "-jar", jacococli, "dump", "--address", "127.0.0.1", "--port", str(port),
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


def suffixed(path, suffix):
    stem, ext = os.path.splitext(path)
    return stem + suffix + ext


def launch(root, folder, seconds, run, coverage, mode, suffix, port=JACOCO_PORT):
    """Starts the game (with --run) or watches one, once more if it crashes in native code before it signed in."""
    checks, lines, crashed = attempt(root, folder, seconds, run, coverage, mode, suffix, port)
    if not crashed:
        return checks, lines
    # Nothing of the patch ran before the sign-in, so the crash says nothing about it: keep its output, start again.
    output = suffixed(run[1], suffix)
    os.replace(output, suffixed(output, "-crash"))
    checks, more, _ = attempt(root, folder, seconds, run, coverage, mode, suffix, port)
    return checks, ["Crashed before it signed in, started again:"] + ["  " + line for line in lines] + more


def attempt(root, folder, seconds, run, coverage, mode, suffix, port):
    """One launch, until its checks settle; returns them, its report lines and whether it crashed before signing in."""
    game = None
    start = (len(read(os.path.join(root, "fake", "record.txt"))), log_start(folder))
    deadline = time.time() + seconds
    output = suffixed(run[1], suffix) if run else None
    if run:
        jvm = ["-Dprometheus.lunar.selftest=" + mode] if mode else []
        game = start_game(run[0], output, root, jvm, port)
    try:
        while True:
            checks, record, problems = results(root, folder, start, mode)
            # Done once every check holds, or failed for sure (an RPC reached the server, the patch complained).
            settled = all(ok for _, ok in checks) or any(
                not ok for name, ok in checks if name.startswith("no ") or name.startswith("the patch"))
            if settled or time.time() > deadline or (game is not None and game.poll() is not None):
                break
            time.sleep(2)
    finally:
        exited = game is not None and game.poll() is not None
        if game is not None:
            if coverage and not exited:
                dump_coverage(coverage[0], suffixed(coverage[1], suffix), port)
            stop_game(game)

    lines = ["%s %s" % ("PASS" if ok else "FAIL", name) for name, ok in checks]
    if exited:
        lines.append("The game exited early, with code %s; the last causes in its output:" % game.returncode)
        causes = [line.strip() for line in read(output) if line.strip().startswith("Caused by")]
        lines += ["  " + line[:300] for line in causes[-5:]]
    lines += ["  " + line for line in problems[:20]]
    unanswered = sorted({line for line in record if line.startswith("rpc ") or line.startswith("http ")})
    if unanswered:
        lines.append("Requests LunarFake left unanswered:")
        lines += ["  " + line for line in unanswered]
    signed_in = dict(checks)["signed in to the fake authenticator"]
    crashed = exited and game.returncode & 0xFFFFFFFF == ACCESS_VIOLATION and not signed_in
    return checks, lines, crashed


def main(argv):
    argv = list(argv)
    run = option(argv, "--run")
    junit = option(argv, "--junit")
    coverage = option(argv, "--coverage")
    self_test = "--self-test" in argv
    if self_test:
        argv.remove("--self-test")
    if len(argv) < 2 or (self_test and not run):
        raise SystemExit(__doc__ % JACOCO_PORT)
    root, folder = argv[0], argv[1]
    seconds = float(argv[2]) if len(argv) > 2 else 300

    checks, lines = launch(root, folder, seconds, run, coverage, "write" if self_test else None, "")
    if self_test:
        relaunch, more = launch(root, folder, seconds, run, coverage, "read", "-relaunch", JACOCO_PORT + 1)
        checks += [("relaunch: " + name, ok) for name, ok in relaunch]
        lines += ["Relaunched:"] + ["  " + line for line in more]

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
