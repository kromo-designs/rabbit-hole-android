<p align="center"><img src="docs/banner.png" alt="Rabbithole" width="100%"></p>

# Rabbithole

**Rabbithole** is an unofficial Android port of the visual novel *Subarashiki Hibi \~Furenzoku Sonzai\~ HD*
(素晴らしき日々 ～不連続存在～ HD) with the Oneline English patch. It runs the original Windows game on your
phone through Wine and Box64 (a customised [Winlator](https://github.com/brunodev85/winlator)), with a launcher
and touch controls made for reading a visual novel.

> **No game files are included.** You need your own copy of the game (Windows, Full Voice HD edition) and
> the Oneline English patch, which Rabbithole installs for you straight from its download. Everything Rabbithole changes in the game is rebuilt on your phone from
> your own files. See [SETUP.md](SETUP.md).

Rabbithole is a fan project. It is not affiliated with or endorsed by KeroQ, the game's publishers or the
Oneline translation team.

## Features

<p align="center"><img src="docs/before-after.png" alt="The same line before and after: the original small, thin text over a pale box, and Rabbithole's larger serif text in a dark box" width="100%"></p>

- **Boots straight into the game.** Tap PLAY. The Windows environment sets itself up on first launch.
- **Installs the English patch for you.** Drop the patch download in your Download folder, zipped (.zip,
  .7z or split parts). Rabbithole finds it, checks every file and installs it at PLAY.
- **Touch controls for reading.** Tap to advance, long-press for the menu, swipe down for the backlog, and
  side buttons in the black bars (MENU, LOG, HIDE, SKIP, AUTO, SYSTEM, NEXT).
- **Text made for a phone screen.**
  - English in a proportional font at 1.5x size, with a wide shadow and word wrapping that never splits a word.
  - Dark dialogue box, backlog, save screens and pop-ups.
  - Bigger page numbers.
- **Quality of life.**
  - The EXTRA menu is on the title screen from the start.
  - Optionally skip the opening logo and content warning.
  - Shorter staff rolls.
  - SKIP stops at unread text.
  - Start-up about 30 seconds faster.
- **Unlock all CGs & scenes** switch. Your save is never changed: switch it off to see your real progress.
- **Total time played** shown on the launcher.
- A loading screen with drifting light motes. Tap it to hear a short voice line from the game.

## Requirements

| | |
|---|---|
| Phone | Android 8 or newer, 64-bit ARM (arm64). Tested on a Nothing Phone (4a) Pro (Snapdragon). |
| Storage | About 4.5 GB for the game folder, plus about 1.5 GB for the app's runtime. |
| Game | *Subarashiki Hibi Full Voice HD* for Windows, updated, with the full Oneline English patch. See [Get the game](#get-the-game). |

## Get the game

Rabbithole needs a legally bought copy of the game. Please support the people who made it.

1. **The game:** *Subarashiki Hibi \~Furenzoku Sonzai\~ **Full Voice HD*** (素晴らしき日々 ～不連続存在～ フルボイスHD)
   for Windows, by KeroQ, in Japanese. Buy it from a Japanese retailer that sells the download or the disc,
   then install the official update `SubahibiHDPatch100.exe`. Other editions, such as the 15th Anniversary
   edition, are different game versions and Rabbithole cannot patch them.
2. **The English patch:** the Oneline patch for the Full Voice HD edition. It is announced on the
   [Oneline Discord](https://discord.gg/zzjpgFD), as listed in the patch's own readme.

If you only want to read the story in English on a PC, the official English edition is
*Wonderful Everyday \~Diskontinuierliches Dasein\~* by Frontwing. It is a different release from the one
Rabbithole runs, so it does not work with this app.

Rabbithole does not link to or support unofficial downloads of the game.

## Install

1. Download `Rabbithole-v1.5.apk` from [Releases](../../releases).
2. Follow **[SETUP.md](SETUP.md)** to copy your game to the phone and start it.

## How it stays game-free

The release contains no images, scripts, voices or text from the game. Instead:

- `assets/subahibi/delta/` holds XOR differences between each modified file and the player's original.
- `assets/subahibi/gamepatch.txt` holds byte patches stored only as checksums plus XOR differences.
- `assets/subahibi/voices.txt` holds the names of the voice clips to pull from the game's archives.
- `assets/subahibi/englishpatch.txt` holds the size and MD5 of each English patch file, so the app can find
  the patch in the player's own download and check what it extracts. The patch itself is never included.

At PLAY, `GamePatcher` reads the player's own files. `BgiCodec` decodes the engine's archive and image
formats: BURIKO ARC20, DSC, and CompressedBG v1/v2. The patcher then applies the differences and checks each
result against an MD5 before writing it. A different game version is reported, not patched. The first time a
file is replaced, the original is kept beside it as `<name>.orig`.

## Building

Requirements: JDK 17, Android SDK 35, NDK 24.0.8215888 and CMake 3.22.1. `build_android.sh` expects them in
`~/android-toolchain`.

```bash
./build_android.sh
```

Release signing reads `../keystore/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`,
`keyPassword`) if it exists. Without it you get an unsigned release APK. Sign it with your own key, or use
`assembleDebug`.

The `tools/` folder holds the Python scripts that produced the patches. They read a local copy of the game:

- `patch_bgi.py`: the engine patches.
- `wrap_scripts.py`: word wrapping.
- `make_msgbox.py`, `recolor_msgwnd.py`, `make_pagebuttons.py` and `enlarge_poem.py`: the UI images.
- `patch_title.py`, `patch_credits.py` and `patch_unlock.py`: the menu scripts.
- `make_reading_font.py`: the font.
- `make_patch_list.py` and `make_deltas.py`: turn the results into the game-free patch data above.
- `make_englishpatch_manifest.py`: the English patch fingerprints.
- `make_graphics.py`: draws the launcher artwork.

## Privacy

Rabbithole collects nothing and has no analytics. See [PRIVACY.md](PRIVACY.md).

## Licence and credits

- The app is a modified Winlator, licensed under the **GNU LGPL 2.1** ([LICENSE](LICENSE)). The changes and
  tools in this repository are released under the same licence.
- Winlator is by brunodev85. Wine, Box64, Mesa and the other runtime components keep their own licences.
  See [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
- The CompressedBG v2 decoder follows GARbro by morkt (MIT).
- Fonts: Roboto, Noto Sans CJK and Liberation Serif (SIL Open Font License), and IPA fonts (IPA Font License).
- Launcher design and artwork by **kromo.designs**.
- *Subarashiki Hibi* © KeroQ. The English translation is by the Oneline team. Neither is distributed here.
