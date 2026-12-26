# minecraft-lunar

A [Prometheus](https://github.com/prometheusreengineering/prometheus-minecraft) patch for Lunar Client that unlocks every
cosmetic, emote, spray and badge in your game, plus Lunar+ and staff mods.

[![Download Count](https://img.shields.io/github/downloads/prometheusreengineering/minecraft-lunar/total?style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-lunar/releases/)
[![Discord](https://img.shields.io/discord/1197794960985043034?style=for-the-badge&label=Discord&color=rgb(88%2C%20101%2C%20242)%20)](https://discord.gg/BFDWmPfmXg)
[![Unit tests](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fminecraft-lunar%2Fbadges%2Funit-tests.json&style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-lunar/actions/workflows/verity.yml)
[![Verity](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fminecraft-lunar%2Fbadges%2Fgames.json&style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-lunar/actions/workflows/verity.yml)
[![Coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fminecraft-lunar%2Fbadges%2Fcoverage.json&style=for-the-badge)](https://github.com/prometheusreengineering/minecraft-lunar/actions/workflows/verity.yml)

## Compatibility

| Loader | Versions      |
|:-------|---------------|
| Forge  | 1.8.9, 1.12.2 |
| Fabric | 1.16.5+       |

That's every Forge and Fabric version Lunar Client ships. Its other versions load no mods, so
Prometheus can't run there.

> [!IMPORTANT]
> This repo's releases aren't for you to download: they're for the
> [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft/releases/latest), which installs
> them for you.

## Features

- **Every cosmetic, emote, spray and badge unlocked**, so you can equip anything Lunar offers.
- **Lunar+ unlocked**: every plus icon color, the logo colors and cloth cloaks.
- **Staff mods on every server**, such as Xray, which Lunar normally enables only where a server allows it.
- **What you equip is kept**: outfits, emotes, sprays, your badge and Lunar+ colors are saved on this computer and
  come back after a restart.
- **Nothing goes away**: a cosmetic, emote, spray or badge Lunar stops offering stays in your game.
- **Safe across Lunar updates**: if an update moves something Prometheus hooks into, that feature stays locked
  instead of crashing your game.
- **Checked on every Lunar version**: every Forge and Fabric version Lunar ships is started in game every day.

> [!NOTE]
> Everything is unlocked in your game only. Lunar's servers never see what you equip with Prometheus, so other players
> don't either.

## Files

Prometheus keeps its files in one folder, shared by every instance and launcher:

| OS      | Folder                                                 |
|:--------|--------------------------------------------------------|
| Windows | `%APPDATA%\.minecraft\prometheus`                       |
| macOS   | `~/Library/Application Support/prometheus`             |
| Linux   | `~/.local/share/prometheus`, or under `$XDG_DATA_HOME`  |

To use another folder, set the `PROMETHEUS_FOLDER` environment variable. Inside it:

| File                 | What it holds                                                                |
|:---------------------|------------------------------------------------------------------------------|
| `lunar/`             | What you equip: outfits, emotes, sprays, your badge, Lunar+ and logo colors. `gone.json` is what Lunar no longer offers. |
| `logs/lunar.log`     | What Prometheus did, and anything it had to skip. Attach it to bug reports.  |

## Disclaimer

This project is intended for educational purposes only. We are not responsible for any damage caused by this project.

Prometheus is not affiliated with or endorsed by Lunar Client or its developers. Lunar Client and its cosmetics belong
to their owners. Using Prometheus may go against Lunar Client's terms of service: you use it at your own risk,
including to your Lunar Client account.

## License

AGPL-3.0-or-later © Prometheus Reengineering
