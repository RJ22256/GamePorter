# GamePorter

Turn a Windows PC game on your phone into **its own Android app**, with its own name and icon in your app drawer. Tap the icon and the game starts straight away.

You give GamePorter:

- the game's name
- its `.exe` file
- an icon picture

GamePorter then builds a small Android app for that game and installs it. The game runs through an open-source Winlator fork (Wine + Box64 + DXVK), which GamePorter downloads and installs for you. You can pick either:

| Engine | For | Why |
|---|---|---|
| **[WinSys](https://github.com/RJ22256/WinSys)** | 16:10 tablets with Mali GPUs, e.g. Galaxy Tab S10 Ultra | Our own build of Winlator Ludashi: defaults to 1920 × 1200, caches decoded textures and precompiles each game's shaders while it loads |
| **[Winlator Mali](https://github.com/GunaCharanTeja/WinlatorMali)** | MediaTek Dimensity, Exynos, Tensor (Mali GPUs) | Emulates the BCn texture formats Mali GPUs lack, which is what breaks DXVK on Cmod |
| **[Winlator Cmod](https://github.com/coffincolors/winlator)** | Snapdragon (Adreno GPUs) | Tuned for Adreno with Turnip drivers |

GamePorter detects your chip and recommends one (WinSys on Mali, Cmod on Snapdragon). Official Winlator also supports Mali GPUs, but other apps can't start games in it, so GamePorter can't use it.

```
 GamePorter ──builds──▶  "Hollow Knight" app  ──tap──▶  WinSys / Winlator  ──▶  game
 (this repo)             (tiny, own icon/name)          (shared engine,
                                                         installed once)
```

Each game app hands off to one shared engine instead of carrying its own copy of Wine, for two reasons:

- A full Wine setup takes 1 GB or more once unpacked, so ten copies would eat 10+ GB.
- Winlator's runtime is tied to its own app ID and breaks when you clone it under another name.

---

## 1. Get the app (no PC needed)

Every push to this repo builds the APK on GitHub's servers.

1. Open the repo's **Actions** tab and wait for the newest "Build GamePorter" run to go green (about 5 minutes).
2. Open the **Releases** page (on the repo's main page) and download `GamePorter.apk` from the newest `build-N` release.
3. Open the file on your phone and allow your browser or file manager to install apps when Android asks.

### Optional: permanent signing key (recommended)

Without this, each build is signed with a different temporary key. That means you have to uninstall GamePorter before installing a newer build, and you lose the game list it keeps.

To fix it, add two repository secrets under **Settings → Secrets and variables → Actions → New repository secret**:

| Name | Value |
|---|---|
| `KEYSTORE_BASE64` | your keystore file, base64-encoded |
| `KEYSTORE_PASSWORD` | its password (the key password must be the same, alias `gameporter`) |

Never commit the keystore itself: this repo is public.

## 2. First-time setup on the phone

1. Open GamePorter. In **1 · Engine**, tap **Allow installing apps** if it shows, and turn the switch on.
2. Check the engine picker shows the recommended engine for your chip, then tap **Download & install**. GamePorter fetches its newest release from GitHub.
3. Open the engine once and let it finish unpacking (about a minute). Then:
   - allow it **All files access**
   - make sure it has a **container** (the first one is number 1)
   - test-run your game from inside the engine once, so you know it works on your device
4. Put your games inside your phone's **Download** folder, e.g. `Download/Games/Hollow Knight/`. Both engines see Download as drive **D:**. Winlator Mali also sees your whole internal storage as **F:**.

## 3. Make a game app

In **2 · New game app**:

1. **Name**: this becomes the app's name.
2. **Choose .exe file**: browse to the game's `.exe`. The Windows path (e.g. `D:\Games\Hollow Knight\hollow_knight.exe`) fills in by itself.
3. **Icon**: choose any picture (cover art works well). By default it fills the icon shape. Tick *Show the whole picture* if the edges matter.
4. **Engine** and **container number** (usually `1`).
5. Tap **Build & install**, then confirm when Android asks.

The new app appears in your app drawer. Use **3 · Your game apps** to play, edit, rebuild or remove it. Rebuilding updates the app in place.

### Advanced settings (per game)

These override the container's settings for this game only. Leave them on *Container default* unless a game needs something different.

| Setting | What it does |
|---|---|
| Screen resolution | The resolution Wine's desktop runs at, from 800 × 600 up to 2340 × 1080 (phone) and 2960 × 1848 (tablet) |
| DirectX translation | DXVK (DX8–11 → Vulkan), VKD3D (DX12), or WineD3D (OpenGL, most compatible) |
| Box64 preset | Trade-off between speed and compatibility for x86 → ARM translation |
| Launch arguments | Extra command-line options for the game, e.g. `-windowed` |
| Frame-rate cap | Sets `DXVK_FRAME_RATE` (30/40/45/60). Needs DXVK 1.9 or newer in the container (e.g. 1.10.3) |
| Extra environment variables | `KEY=value` pairs added on top of the container's, e.g. `DXVK_HUD=fps` |
| Stretch to fill the screen | Stretches the image instead of letterboxing |
| Engine app ID / game screen | For other Winlator forks whose game screen accepts outside launches |

## Troubleshooting

**The engine's splash flashes and the game app closes.** The engine quits without a message when:

- it has no container with that number
- it can't read the launch file in `Download/GamePorter/` because it doesn't have **All files access**
- it hasn't finished its first-time setup

The game app spots this and shows a help screen with buttons to:
- give the engine file access
- change the container number (new containers are named like `Container-1`)
- open the engine

Changing the number there is saved in the game app straight away. Also change it in GamePorter so it sticks when you rebuild.

**The engine starts but can't find the game.** Check that the game sits inside Download (or, with Winlator Mali, anywhere in internal storage) and that the engine has *All files access*. For a game somewhere else, such as an SD card, add a drive for that folder in the container's settings, then type the matching Windows path (e.g. `G:\MyGame\game.exe`).

**DXVK glitches on MediaTek/Exynos/Tensor (black textures, missing models, crashes).** Switch the game to **Winlator Mali**. Cmod is built for Snapdragon GPUs, and Mali GPUs lack the BCn texture formats PC games use. In Winlator Mali's container settings, try DXVK 1.10.3 first. If a DirectX 9 game still misbehaves, try *WineD3D*.

**"Couldn't tell where that file is".** In the file picker, open the ☰ menu and browse from your phone's internal storage rather than *Recent* or a cloud app. You can also type the path.

**Install blocked.** For Play Protect, tap *More details → Install anyway*. On Android versions with developer verification, apps from unverified developers need the one-time "advanced flow" in Developer options.

**"Same ID but a different signature".** This happens after reinstalling GamePorter, because the key that signs game apps lives inside GamePorter. Uninstall the old game app, then rebuild it.

## How it works (for developers)

```
stub/      Template game app (plain Java, no AndroidX). Placeholder package
           com.gameporter.template and label "GamePorter Template".
           LaunchActivity reads assets/game.json, writes a Winlator-style .desktop
           shortcut to Download/GamePorter/ via MediaStore, and starts
           com.winlator.cmod.XServerDisplayActivity with container_id +
           shortcut_path (the same hand-off ES-DE/Pegasus use).
factory/   GamePorter itself. The stub's release APK is embedded as
           assets/template.apk at build time.
  AxmlPatcher   rewrites the binary AndroidManifest.xml string pool
                (package, label) and versionCode
  ApkFactory    swaps the icon layers (found by a PNG tEXt marker),
                adds assets/game.json, re-zips with 4-byte alignment
  SigningKey    per-install RSA key + hand-built self-signed X.509 cert
  ApkSigning    APK Signature Scheme v2 + v3 via Google's apksig
  Installer     PackageInstaller session install
  Engine        engine presets (Winlator Mali / Cmod), chip detection,
                latest release download from GitHub
```

Build locally with `./gradlew :factory:assembleRelease` (JDK 17 and the Android SDK are required).

## Credits

- **Winlator** by brunodev85
- **Winlator Cmod** by coffincolors and contributors
- **Winlator Mali** by GunaCharanTeja, built on Winlator Bionic

GamePorter doesn't include or modify any of these apps. It only installs their official releases and launches them.
