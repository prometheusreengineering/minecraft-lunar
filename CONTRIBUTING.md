# Contributing

Want help contributing? Join the [Discord](https://discord.gg/BFDWmPfmXg)!

## Code Contributions

We patch Lunar's websocket RPC stubs (`com.lunarclient.websocket.*Service.Stub`) instead of its client code, since
everything under `com.moonsworth.lunar` is obfuscated and changes between builds. The patch has no loader entry points
or mod metadata: the [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft) adds the jar
to the game's class path, registers `prometheus.lunar.mixins.json` and calls
[`PrometheusLunar`](src/main/java/ing/prometheusreengineer/minecraft/lunar/PrometheusLunar.java) (declared in
`META-INF/services`), which must never touch Lunar's classes.

Please use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) in your pull request titles.

### Building and testing

You need JDK 21 or newer, Maven and Python 3 (`nix develop` provides JDK 21 and Maven). The code itself targets Java 8, and the build checks it: a call to API newer than Java 8 fails to compile.
Prometheus compiles against Lunar's own `lunar.jar`, which you put at `lib/lunar.mock.jar`; this downloads the current
build from Lunar's launch API, the same way CI does:

```bash
curl -fsSL -o lib/lunar_client.py https://raw.githubusercontent.com/prometheusreengineering/minecraft-lunar-data/main/scripts/lunar_client.py
python3 lib/lunar_client.py jar lib/lunar.mock.jar
mvn -B package
```

`mvn package` builds `target/prometheus-*-lunar.jar`, runs the unit tests, and writes a coverage report to
`target/site/jacoco`. Among the tests, `MixinTargetsTest` checks every `@Overwrite` against Lunar's bytecode, so it
fails when a Lunar update moves a target.

On every pull request, CI also starts the patch in game on every Forge and Fabric version Lunar ships, on Linux and
Windows ([Verity](https://github.com/prometheusreengineering/verity)). The games play signed in to a recorded session of
Lunar's real servers ([minecraft-lunar-data](https://github.com/prometheusreengineering/minecraft-lunar-data)), so pull
requests from forks run it too. The Tests, Games and Coverage checks on the pull request show the results, and the
Coverage check marks the lines your change added that nothing ran.

### Running it in game

1. Install the [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft/releases/latest)
   in Lunar's mods folder for the version you test, e.g. `~/.lunarclient/profiles/1.21/mods/fabric-1.21.11/`.
2. In Lunar's launcher settings, add this JVM argument, so the loader takes your build instead of downloading the
   released patch:
   ```
   -Dprometheus.patch.minecraft-lunar.path=<this repo>/target/prometheus-<version>-lunar.jar
   ```
   Add `-Dprometheus.debug=true` for debug lines too.
3. Start the game. The patch logs to `logs/lunar.log` in the Prometheus folder (`%APPDATA%\.minecraft\prometheus` on
   Windows, `~/Library/Application Support/prometheus` on macOS, `~/.local/share/prometheus` on Linux), and keeps
   what you equip in `lunar/` next to it.

Remove the argument afterwards, or the loader keeps loading that jar.

To run CI's in-game check on your machine instead, follow "Locally" in [CLAUDE.md](CLAUDE.md#building--checking): it
downloads Lunar into a folder of its own, so your own Lunar install isn't touched.

### Mixins

[CLAUDE.md](CLAUDE.md) has the details; the rules that matter most:

- Target only `com.lunarclient.websocket` (the protobuf services and messages) and `com.google.protobuf`. Everything
  under `com.moonsworth.lunar` is obfuscated, and its names change with every Lunar build.
- Always use `remap = false`: the targets aren't Minecraft classes, so there are no mappings for them.
- List every mixin in `src/main/resources/prometheus.lunar.mixins.json`, and check its target exists in the current
  Lunar build (`javap -p` on the class in `lib/lunar.mock.jar`).
- Answer a request by building the response and passing it to `Replies.reply(rpcCallback, response)`, never
  `rpcCallback.run`: Lunar runs server replies on the game's main thread, and some callbacks must run there.

### Releasing

Write the release notes in `.github/release-notes/v<version>.md` (in [the pattern every release follows](https://github.com/prometheusreengineering/.github/blob/main/RELEASE_NOTES.md)), bump the version in `pom.xml` (`<version>-lunar`),
commit, then push a tag like `v2.1.0`. The release workflow builds and tests that version (the tag sets it) and creates
the GitHub release with the jar and those notes (GitHub's generated ones if the file is missing). The loader takes the
first `.jar` of the latest release, so a release has exactly that one jar.

### AI

The use of AI-generated code is allowed so long as
 - It is used alongside human-generated code (fully vibe-coded PRs are not allowed)
 - You are the one creating and discussing the PR. We do not want to talk to your agent.
 - You are able to explain the code your agent has written as if you wrote it.
