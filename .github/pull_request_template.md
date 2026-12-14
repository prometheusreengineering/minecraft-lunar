<!-- Title: Conventional Commits, e.g. `feat: unlock spray packs` or `fix: keep the equipped badge after a restart`. -->

## What and why

<!-- What this changes, and the problem it solves. Link the issue: "Fixes #123". -->

## How it was tested

<!-- `mvn package` runs the unit tests against `lib/lunar.mock.jar`. Say what you checked in game, on which Minecraft
version, loader and Lunar build. CI starts every Forge and Fabric version Lunar ships. -->

## Checklist

- [ ] `mvn package` passes.
- [ ] New code has unit tests (the Coverage check marks the lines no test or game reached).
- [ ] New code targets Java 8 (no `var`, `List.of`, records, ...).
- [ ] New mixins target only `com.lunarclient.websocket` or `com.google.protobuf` (never the obfuscated
      `com.moonsworth.lunar`), use `remap = false`, are listed in `prometheus.lunar.mixins.json`, and their targets
      exist in the current Lunar build (`MixinTargetsTest` checks them).
- [ ] Replies go through `Replies.reply`, never `rpcCallback.run`.
- [ ] I followed the [AI policy](https://github.com/prometheusreengineering/minecraft-lunar/blob/main/CONTRIBUTING.md#ai): I wrote or understand every line, and I'm the one discussing
      this PR.
