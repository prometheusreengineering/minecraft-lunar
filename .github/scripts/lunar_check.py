#!/usr/bin/env python3
"""Checks a Lunar Client run against LunarFake, from outside the game.

  lunar_check.py <data dir> <prometheus folder> [seconds]

Waits up to [seconds] (300 by default) for the run to show, then passes or fails:
  - the game signed in: LunarFake's record (<data dir>/fake/record.txt) has the authenticator's success and the
    websocket's handshake;
  - the patch answered each service's login itself: lunar.log has its "<service> login: unlocked all" line, and
    LunarFake saw no RPC for those services, so none reached the server;
  - the patch logged no WARN or ERROR.
Exits 0 when all hold, 1 otherwise, with each check on its own line (and in $GITHUB_STEP_SUMMARY on Actions). It
doesn't start or stop the game: run it alongside the game and stop the game after.
"""
import os
import sys
import time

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
    problems = [line for line in log if " WARN " in line or " ERROR " in line]
    checks.append(("the patch logged no WARN or ERROR", not problems))
    return checks, record, problems


def main(argv):
    if len(argv) < 2:
        raise SystemExit(__doc__)
    root, folder = argv[0], argv[1]
    deadline = time.time() + (float(argv[2]) if len(argv) > 2 else 300)
    while True:
        checks, record, problems = results(root, folder)
        # Done once every login is in, or failed for sure (an RPC reached the server, the patch complained).
        settled = all(ok for _, ok in checks) or any(
            not ok for name, ok in checks if name.startswith("no ") or name.startswith("the patch"))
        if settled or time.time() > deadline:
            break
        time.sleep(2)

    lines = ["%s %s" % ("PASS" if ok else "FAIL", name) for name, ok in checks]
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
    return 0 if all(ok for _, ok in checks) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
