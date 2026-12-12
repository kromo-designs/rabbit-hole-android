# Setting up Rabbithole

Rabbithole plays **your own copy** of *Subarashiki Hibi \~Furenzoku Sonzai\~ HD* (Windows) with the
**Oneline English patch**. The app contains no game files: it patches the game folder on your phone from
the files you copy there.

## 1. Prepare the game on a computer

You need two things. See [Get the game](README.md#get-the-game) for where they come from.

1. Install *Subarashiki Hibi \~Furenzoku Sonzai\~ Full Voice HD* for Windows, then run the official update
   `SubahibiHDPatch100.exe`. Other editions are different game versions and are not supported.
2. Download the Oneline English patch. **Don't extract it:** Rabbithole installs it on the phone for you.
3. Check that the game folder holds `BGI.exe`, `sysprg.arc`, `sysgrp.arc`, `system.arc` and all the
   `data*.arc` files.

   Optional: `BGI.gdb` and `UserData/`, if you want to keep your PC saves and unlocks.

You can leave out the installers (`SubahibiHDPatch100.exe`, `SubahibiHDUpdate100.exe`,
`Uninstaller.exe`) to save space.

## 2. Copy the game and the patch to the phone

1. Copy the whole game folder into the phone's **Download** folder and name it `rabbit-hole`:

   ```
   Internal storage/Download/rabbit-hole/BGI.exe
   Internal storage/Download/rabbit-hole/data01000.arc
   ...
   ```

2. Copy the English patch's downloaded files into **Download** as they are, still zipped. Rabbithole
   reads `.zip` and `.7z` files, including split ones (`.001`, `.002` …) and patches spread over several
   downloads. You can also put them inside `rabbit-hole`, or download them straight to the phone.

The easiest way is USB: connect the phone in *File transfer* mode and drag the files in. On a Mac, use
OpenMTP or Android File Transfer. The game folder is about 4.5 GB.

Already installed the patch on your PC? That works too: copying the game folder with its `Script`,
`Graphic` and `ipl._bp` brings the patch along.

If you keep the game somewhere else, Rabbithole lets you pick that folder later.

## 3. Install the app

1. Download `Rabbithole-v1.5.apk` from [Releases](../../releases) on the phone.
2. Open it. When Android asks, allow your browser or file manager to **install unknown apps**, then tap
   *Install*.

Your phone needs Android 8 or newer with a 64-bit ARM processor (nearly every phone from the last
several years), plus about 1.5 GB free for the app's runtime.

## 4. First start

1. Open **Rabbithole** and allow access to files when asked.
2. The launcher shows `GAME FOLDER /storage/emulated/0/Download/rabbit-hole` and the English patch's
   state: *English patch found* (it will be installed at PLAY) or *English patch installed*.
   - If it says *English patch not found*, check that the patch files are in Download. Tap the note for help.
   - RAR downloads can't be opened on the phone. Use a .zip or .7z download, or extract it and copy the folder.
   - If it says the game was not found, tap the folder icon next to *Advanced* and choose your game folder.
3. Tap **PLAY**.
   - The first launch installs the English patch (each file is checked before it is used) and unpacks the
     Windows runtime, which takes 1–3 minutes. Afterwards you can delete the patch downloads.
   - It also patches the game folder for phone reading. Every file it replaces is first kept beside it as
     `<name>.orig`, so you can always undo.
   - After that, the game reaches its title screen in about 40 seconds.
4. Back on the launcher, the status line should read `✓ Phone text patches applied`.
   - If it lists files that *could not be patched* or come from a *different game version*, your game or
     English patch is a different release. The game still runs, but without those changes.

## Launcher options

| Option | What it does |
|---|---|
| Skip opening & content warning | Starts at the title menu (on by default). |
| Unlock all CGs & scenes | Opens every CG and scene replay in EXTRA. Your save is not changed, so switching it off shows your real progress again. It takes effect at the next PLAY. Replaying a scene you have not reached may count its CGs as seen. |
| Short ending credits | The staff roll passes in about 8 seconds instead of about 5 minutes (on by default). Switch it off for the full-length credits. It takes effect at the next PLAY. |
| Touch controls | A quick guide to the gestures and side buttons. |
| Advanced (Winlator settings) | The underlying Winlator settings, for troubleshooting. |

Tap the banner to change its colours.

## Touch controls

| Gesture | Action |
|---|---|
| Tap | Advance text, press buttons |
| Long-press, or two-finger tap | Game menu (Save, Load, Config…) |
| Swipe down / up | Open the backlog / scroll through it |
| Sideways drag | Drag sliders |
| Back gesture | Esc: hide the text window, close menus |

The side buttons in the black bars are:

- **Left:** MENU, LOG and HIDE.
- **Right:**
  - SKIP: skips text you have already read, and stops at new text. Tap the screen to stop.
  - AUTO.
  - SYSTEM: keyboard, exit and so on.
  - NEXT.

## Saves

Saves stay in the game folder (`Download/rabbit-hole/UserData` and `BGI.gdb`). They survive updating or
uninstalling the app, and you can copy them between PC and phone.

## Troubleshooting

- **Black screen or crash on start:**
  1. Open *Advanced → Containers*.
  2. Edit the game's container.
  3. Try the graphics driver *VirGL*, the DX wrapper *WineD3D*, or the Box64 preset *Stability*.
- **Crackling audio:** raise the audio latency in the container's audio settings.
- **Start over:** go to *Android Settings → Apps → Rabbithole → Storage → Clear data*. The game folder
  and your saves are not touched.
- **Undo the patches:** in `Download/rabbit-hole`, replace each patched file with its `<name>.orig` copy.
  Rabbithole re-applies the patches the next time you press PLAY.
