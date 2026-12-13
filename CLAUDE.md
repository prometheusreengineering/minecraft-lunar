# CLAUDE.md

Prometheus patch for Lunar Client: a set of Mixins that unlock every Lunar cosmetic, emote, spray and badge client-side, and save what the player equips to disk. Read [CONTRIBUTING.md](CONTRIBUTING.md) for patch design, commit style (Conventional Commits) and the project's AI policy.

## Layout

- Everything is under `ing.prometheusreengineer.minecraft.lunar`, so no other patch on the same class path can clash with it. `mixin/com/lunarclient/...` mirrors the package of the Lunar class each mixin targets. Mixin classes are named `Mixin<Target>`, with `$Stub` for a nested `Stub` class. Every mixin must be listed in `src/main/resources/prometheus.lunar.mixins.json` (`required: true`, `defaultRequire: 1`, so a missing target crashes on launch).
- `util/FileUtils` holds our own state. Files are protobuf binaries under `OS.getConfigFolder()/lunar/` (`OS` is minecraft-lib's). That's `%APPDATA%/.minecraft/prometheus/lunar` on Windows, the same per-OS folders as essential on macOS/Linux, and it can be overridden with `PROMETHEUS_FOLDER`. Never use a path relative to the working directory, since Lunar's working directory changes with how it's launched. On startup, files from the old relative `prometheus/saved/` are copied over if missing.
  - `badge.bin`: the equipped badge ID as a 4-byte int; `-1` means no badge. Older files are a single byte (where `0xFF` meant `-1`), and `readBadge` still accepts them.
  - `outfits.bin`: length-delimited `Outfit` list. Every outfit gets a random `Uuid`, because Lunar keys outfits by id. A legacy single `outfit.bin` is read when `outfits.bin` doesn't exist yet.
  - `outfit_tree.bin`: the `OutfitTree`, i.e. the default outfit plus conditional ones. `fixOutfitTree` drops references to deleted outfits.
  - `emotes.bin` / `sprays.bin`: length-delimited `EquippedEmote` / `EquippedSpray` lists.
  - `lunar_plus.bin`: Lunar's own `UpdateLunarPlusColorRequest` (plus color, plus hidden). `logo_color.bin`: a `Color`. A saved color that `LunarPlus` no longer offers reads back as the default.
- **No entry points or mod metadata.** The [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft)'s core adds the jar to the game's class path, registers `prometheus.lunar.mixins.json` and calls `PrometheusLunar` (a `PrometheusPatch` from minecraft-lib, declared in `META-INF/services`), which only logs: it runs before Lunar's classes load and must never touch them, `FileUtils` included (it uses Lunar's protobuf types). The manifest keeps `MixinConfigs` with `FMLModType: GAMELIBRARY` and `Automatic-Module-Name: prometheus.lunar`. minecraft-lib, Mixin, Guava and ASM are `provided`.

## How unlocking works (non-obvious)

- Lunar talks to its backend over a websocket RPC layer of generated protobuf services (`com.lunarclient.websocket.<feature>.v<N>.<Feature>Service.Stub`). We `@Overwrite` the stub methods, so **the request never reaches the server**. Instead we build the response ourselves and pass it to `Replies.reply(rpcCallback, response)`, and Lunar handles it like a real server reply. Never call `rpcCallback.run` directly: Lunar runs server replies on the game's main thread, and some callbacks must run there (the sprays login uploads textures, which 1.21 only allows on the render thread; run on the websocket thread it throws and cuts off the rest of Lunar's logins). `Replies` finds Lunar's obfuscated helper for that by structure (the one class declaring a public static `void (Object, com.google.protobuf.RpcCallback)`) and falls back to the calling thread, with a warning, if it can't.
- `login` responses set the `hasAll<X>Flag` (plus `artistTools` for cosmetics) and fill in the equipped state from `FileUtils`. Lunar unlocks everything from that flag; we never list individual cosmetic IDs.
- Update/equip methods (`updateOutfit`, `equipBadge`, `updateEquipped*`) just persist the request to disk and never run the callback; Lunar passes empty callbacks for these. Since the server never sees them, our files are the only source of truth across restarts.
- Outfit management (`createOutfit`, `deleteOutfit`, `selectOutfit`) is handled locally too and replies `STATUS_OK`. Lunar only applies these changes on an OK reply, and the real server doesn't know our outfits.
- Any stub method we don't overwrite still goes to the real server. Before adding a feature, list a stub's methods (`javap -p`) to see which calls are still unpatched.
- Use methods (`useEmote`, `useSpray`) reply `STATUS_OK` so Lunar plays them locally.
- Lunar+ has no flag: Lunar counts you as a subscriber when the cosmetic `login` sends a `plusColor` above 0 (even with `plusHidden`), and that one check also gates cloth cloaks. The login also has to send `logoColor`: Lunar has no fallback and draws the logo black without one. Lunar has no color lists of its own; `util/LunarPlus` holds the store's (store.lunarclient.com/category/plus, read from its HTML), plus colors in milestone order, since Lunar labels slot 0 "Original" and slot i "3·i months". `updateLunarPlusColor` / `updateLogoColor` only persist, like the other update methods.
- Only the cosmetic service has two versions in the jar (`cosmetic/v1` and `cosmetic/v2`). We patch `v2`. If Lunar bumps a service version, the new package needs its own mixin.
- Staff mods (only Xray today) are the one thing with no unobfuscated hook. Lunar marks one available only when the server sends Apollo's `EnableStaffModsMessage`, and the Xray mod clears that flag on every disconnect. `util/StaffMods` (started from the cosmetic `login`) works around this without naming obfuscated classes:
  - It scans Lunar's jar once for the staff-mod class: a small class containing the strings `Xray` and `getOrdinal`, with lombok's unobfuscated `getName()`/`getOrdinal()`, exactly one instance `()Z` getter and one `(Z)V` setter, and `public static final` fields of its own type.
  - It then sets every such instance available again every second, on a daemon thread.
  - If the structure no longer matches, it logs a warning and staff mods stay locked; it never crashes. Check it against a new build by running `StaffMods.unlock()` in a harness on the mock jar.

## Mixin rules

- Target only the **unobfuscated** packages: `com.lunarclient.websocket` (protobuf stubs/messages) and `com.google.protobuf`. `com.moonsworth.lunar` is ProGuard-obfuscated (`HHICICROOC...`-style names), and those names change between Lunar builds. When there is truly no unobfuscated hook, find the class by structure at runtime, as `StaffMods` does, instead of hardcoding obfuscated names.
- Always use `remap = false`. The targets aren't Minecraft classes, so there are no mappings for them.
- Before adding or changing a target, verify it exists in the current Lunar build. The jar is at `~/.lunarclient/offline/multiver/lunar.jar`; `lib/lunar.mock.jar` is a copy of it (check `lunarBuildData.txt` inside for the version). To inspect a class: `unzip` it, then `javap -p -c -cp <dir> <class> | grep <target>`.
- Logging uses minecraft-lib's `Log`, never `java.util.logging`, which Lunar silences, and follows the lib's rules (format, levels, wording, exceptions; its CLAUDE.md). Every line goes to the loader folder's `logs/lunar.log`. Topics: `services` (the websocket mixins, through `ServiceLog.log`, since mixins can't declare static fields), `saves` (`FileUtils`) and `staff` (`StaffMods`). Each request a mixin answers is one INFO line, logged after it acts, with what it did (`badge 12: equipped, saved`). `FileUtils.failed` reports file errors: a file not saved yet is DEBUG, disk and format errors one line, anything else a stack trace.

## Reading Lunar's code

The jar has class files only (plus some bundled library sources, e.g. geckolib). Decompile with IntelliJ's bundled Vineflower, which needs Java 25, i.e. IntelliJ's JBR; the system JDK is 21:
```
"C:/Program Files/JetBrains/IntelliJ IDEA 2025.3/jbr/bin/java.exe" -cp "C:/Program Files/JetBrains/IntelliJ IDEA 2025.3/plugins/java-decompiler/lib/java-decompiler.jar" org.jetbrains.java.decompiler.main.decompiler.ConsoleDecompiler -dgs=1 <classes-dir>/ <out-dir>/
```
Extract only the packages you need into a scratch dir first; the jar holds ~18700 classes (the protobuf stubs alone are ~2400 under `com/lunarclient/websocket`).

## Building / checking

- Maven isn't on PATH on this machine (the Nix flake provides it elsewhere). To type-check without it, run `javac` against the mock jar plus the Mixin jar from `~/.m2`. Pass Windows paths (`cygpath -w`) in the classpath. Use `-proc:none`, since the Mixin annotation processor needs Guava, and `--release 8`. Use `-implicit:none -sourcepath ""` too, because the mock jar contains `.java` files that javac would otherwise try to compile:
  ```
  javac -proc:none --release 8 -implicit:none -sourcepath "" -Xlint:-options -cp "lib/lunar.mock.jar;<m2>/org/spongepowered/mixin/0.8.7/mixin-0.8.7.jar;<m2>/ing/prometheusreengineer/minecraft/minecraft-lib/1.1.0/minecraft-lib-1.1.0.jar" -d <out> $(find src/main/java -name "*.java")
  ```
- In-game checks run in `.github/workflows/in-game.yml`, on every Forge and Fabric version Lunar ships (`lunar_client.py targets` asks Lunar's launcher API, releases only; Lunar's other modules load no mods, so e.g. 1.7.10 can't be tested), headless on Linux (Xvfb, Mesa; only what the runner image lacks is installed, from .deb files cached by image version) and Windows (mesa-dist-win's x64 DLLs next to Lunar's `java.exe`, cached by release, which the setup job looks up). Verity can't launch Lunar, so the scripts in `.github/scripts/` do it, and work locally too:
  1. `lunar_client.py fetch <version> <module> <dir>` downloads the build from Lunar's launch API with a random installation id (nothing from an account); `jar` downloads only `lunar.jar` (the build job compiles against it as `lib/lunar.mock.jar`).
  2. `lunar_profile.py <dir> <patch jar> <loader dir>` puts stage 0 in `<dir>/mods/<module>-<version>/` (Lunar's mods folder for that version) and points the loader at the core and patch, with the prometheus folder inside `<dir>`.
  3. `lunar_fake.py start <dir>` starts `LunarFake` (`.github/lunar-fake/`) on 127.0.0.1:443 and writes a made-up account to `<dir>/settings/game/accounts.json`. Lunar ignores its `serviceOverride*` properties in production builds, so the redirect is `-Djdk.net.hosts.file` (Java resolves only names in that file, so hosts the game needs for real are resolved at start; add any new one to `PASSTHROUGH`) plus a truststore with a CA made per run. CI's setup job, next to the build, runs `lunar_fake.py prepare <lunar.jar> <out>` once (the classes and the served certificate, the CA's key deleted after signing), and each game job `start <dir> 443 --prepared <out>`, which only copies the game JRE's cacerts. The fake does the real authenticator exchange with a made-up JWT, answers Mojang's `join`, and records every RPC without answering it. On Linux, port 443 needs `sysctl net.ipv4.ip_unprivileged_port_start=443`.
  4. `lunar_client.py command <dir> --jvm <dir>/fake/jvm.args --jvm <dir>/prometheus.args > cmd.txt`, then `lunar_check.py <dir> <dir>/prometheus 600 --run cmd.txt game.out` starts the game and passes when the patch answered the cosmetics, emotes, sprays and badges logins (its `lunar.log` lines), none of those RPCs reached the fake, and the patch logged no WARN or ERROR. `lunar_fake.py stop <dir>` stops the fake.
  No account or token is involved anywhere, so pull requests run as is. A new service the patch answers goes in `lunar_check.py`'s `SERVICES`.
- No test suite. For `FileUtils` round-trips, a throwaway harness on the mock jar classpath can call the real protobuf message classes. Set `PROMETHEUS_FOLDER` to a scratch dir so files don't land in the real save folder.
- Code targets Java 8: no `var`, `List.of`, records, etc.
- In-game testing is done by the user; report what was and wasn't verified.
