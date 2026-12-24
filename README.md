<img src="branding/antimatter-logo-256.png" alt="Antimatter logo" width="128" height="128">

# Antimatter

The fastest way to play Minecraft. Higher frame rates, low latency and quicker loading. On first start Antimatter picks video settings for your device, and Auto render scale and shadow quality help integrated graphics. You can change all of them in Video Settings.

This repository is for **downloads, changelogs and issue reports**. The source code is not currently public.

## Performance

Same world, same 60 second flight through new terrain, same settings (render distance 12, Fast graphics, 1600x900), measured on a laptop with an Intel Core Ultra 5 135U and its integrated graphics. Each number is the mean of two runs.

| Setup | Average FPS | 1% low FPS |
| --- | --- | --- |
| Vanilla (NeoForge) | 163 | 45 |
| Sodium | 385 | 92 |
| **Antimatter** | **761** | **160** |
| Sodium + Iris + Sildur's Vibrant Medium | 75 | 29 |
| **Antimatter + Antimatter Shaders + Sildur's Vibrant Medium** | **142** | **57** |

| Comparison | Average | 1% low |
| --- | --- | --- |
| Antimatter vs vanilla | +367% | +252% |
| Antimatter vs Sodium | +98% | +73% |
| Antimatter + Shaders vs Sodium + Iris (Sildur's Vibrant Medium) | +91% | +99% |

Results vary between devices. Antimatter picks its Auto settings per device, and the Benchmark can tune them further.

## Download

Get the files from [vancevoj.com/download](https://vancevoj.com/download) or from [Releases](https://github.com/vancevoj/antimatter/releases).

| File | What it is |
| --- | --- |
| `antimatter-1.21.1-<version>.jar` | This core mod improves loading times & FPS across-the-board. |
| `antimatter-shaders-1.21.1-<version>.jar` | Download alongside Antimatter to use shader packs. |
| `antimatter-1.21.1-<version>-benchmark.jar` | Optional benchmark tool. Use it on its own in a separate instance. Send the report to claim a free lifetime Antimatter cape. |

Requirements: Minecraft Java 1.21.1, NeoForge 21.1, Java 21. Put the file in your instance's `mods` folder.

## Compatibility

Antimatter does the same jobs as Sodium, Lithium, FerriteCore, ModernFix and a few others, so those are blocked. Most other mods should work. If something breaks, please create an issue report.

## Capes

Open **Options > Skin Customization > Antimatter Capes** in Minecraft. Capes are cosmetic and only visible to players using Antimatter. See [vancevoj.com/capes](https://vancevoj.com/capes).

## Benchmark

The [Benchmark guide](docs/ANTIMATTER-BENCHMARK.md) explains how to run it and what a report contains.

## Report an issue

Open an [issue](https://github.com/vancevoj/antimatter/issues/new/choose) and fill in the form. Include your `latest.log` or crash report. Questions: **@vancevoj** on Discord.

## Legal

Antimatter is free to download and use for personal play. Do not re-upload or redistribute it. All rights reserved. See the [terms](https://vancevoj.com/terms) and [privacy policy](https://vancevoj.com/privacy).

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
