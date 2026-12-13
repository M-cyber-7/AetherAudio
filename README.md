# Aether Audio

**Remove the music from videos**, with AI models that run on your own computer. One `AetherAudio.jar` works on
**Windows, macOS and Linux**.

![The Separate tab](docs/screenshots/separate1.png)

## Why this project exists

The main goal of Aether Audio is to **remove music from videos** - not the other way round. It is not meant as a tool
for taking the music out of things to keep it.

You will see that the app can still save the music as its own file, and the interface does not block it. That is on
purpose, because of **Flip** in the Editor: it lets one person do the AI work once and others benefit from it.

1. I run the AI on my computer and get the music from a video as a separate file.
2. In the **Editor**, I **Flip** that file (turn the sound upside down).
3. I send the flipped file to a friend who has the same video.
4. My friend adds it over their video in the Editor. The music and the flipped music cancel each other out.

My friend gets the video without the music and **does not need to run the AI** on the same video again - no models, no
powerful computer and no waiting for separation. (They still need the app with Python and FFmpeg for the Editor.)

This works well only when both people have the very same video file, and the flipped file is sent as WAV or FLAC.

## What it does

| Tab | What you can do |
|---|---|
| **Separate** | Drop songs, videos or whole folders, pick a model and the stems you want, and press Start. Save each stem as its own file, as one mix, or both (WAV, FLAC or MP3). For videos you can also get the video back with only the stems you choose (e.g. without music). |
| **Editor** | Replace or keep a video's sound, add audio tracks with their own volume and start time, or combine audio files. **Flip** turns a sound upside down so it cancels the same sound: send a friend a flipped music file and their copy of the video loses its music. |
| **Player** | Plays music and video (playlist, shuffle, repeat, full screen, keyboard shortcuts). A small player in the sidebar keeps playing while you use other tabs. |
| **Models** | Add models by drag and drop, see which stems each one gives, remove the ones you do not need, and find more on Hugging Face. |
| **Download** | Paste a video or playlist link (anything [yt-dlp](https://github.com/yt-dlp/yt-dlp) supports), save the audio or video, and separate it straight away. Optional routes through a proxy or a [cobalt](https://github.com/imputnet/cobalt) server you choose. |
| **Microphone** | See your microphone's level; set sensitivity, noise gate and noise cancellation; hear yourself or send the result to another program. |
| **Voice changer** | Talk as a child, a deep voice, a robot, an alien and more, live. |
| **Sound output** | Ten-band equalizer, balance and mono for the app's player, or for all the computer's sound through a virtual audio cable. |
| **Appearance** | Light or dark mode, six colour themes, the decoration style, animations and the interface size. |
| **Settings** | Python and FFmpeg (with automatic install), folders, output format, start with the computer and what the close button does. |
| **Guide** | Explains everything inside the app, including the setup steps for your system. |

Six colour themes, each with a light and a dark mode, a clockwork look with gears (animations can be switched off), and sizes that adapt to 1080p, 2K and 4K screens.

| Editor with Flip | Models |
|---|---|
| ![The Editor tab](docs/screenshots/editor.png) | ![The Models tab](docs/screenshots/models.png) |
| **Download, then separate** | **Appearance** |
| ![The Download tab](docs/screenshots/download.png) | ![The Appearance tab](docs/screenshots/appearance.png) |
| **Microphone** | **Voice changer** |
| ![The Microphone tab](docs/screenshots/microphone.png) | ![The Voice changer tab](docs/screenshots/voice.png) |
| **Sound output, light mode** | **The Ember theme** |
| ![The Sound output tab in light mode](docs/screenshots/output-light.png) | ![The Separate tab in the Ember theme](docs/screenshots/theme-ember.png) |

### Keeps working in the background

In **Settings**, set the close button to **Hides to tray**. Closing the window then takes it off the taskbar while
separating, downloading, playing and the live sound carry on. An icon by the clock brings the window back, and its
menu can switch the microphone or the sound output off, or quit. Starting the app again also brings it back. On
desktops without a system tray (some Linux ones) the window is minimized instead.

Your files stay on your computer. The microphone is only opened when you press its Start button, and nothing is recorded. The Download tab uses the internet to fetch the link you give it. The first use of an
MDX-Net (`.onnx`) or VR (`.pth`) model also downloads a small list of model settings from GitHub.

## Getting started

### 1. Java (to open the app)

Install **Java 11 or newer**, for example [Temurin](https://adoptium.net). Java 22 or newer is recommended on Windows:
the app then uses the full File Explorer window to choose files and folders.

### 2. Start the app

Get the files from the [Releases page](https://github.com/M-cyber-7/AetherAudio/releases) (or build them - see
below), then:

| System | How |
|---|---|
| Windows | Double-click **`Aether Audio.exe`** (or `Run Aether Audio.bat` next to the jar, or the jar itself). |
| macOS / Linux | Run `sh run.sh` next to the jar, or `java -jar AetherAudio.jar`. On macOS, if a double-click is blocked, right-click the jar and choose Open. |

### 3. The AI engine (once per computer)

The models are PyTorch programs, which Java cannot run, so the app uses **Python 3.10+** and **FFmpeg** for the heavy
work.

**The quick way:** open **Settings** and press **Install automatically**. The app looks for what is missing, shows you
the list and installs it after you agree (with winget on Windows, Homebrew on macOS, apt / dnf / pacman on Linux, and
pip for the AI packages).

**By hand:** the **Guide** tab shows these steps for your system, with ready-to-copy commands; in short:

```sh
# 1. a private Python environment (the app finds it by itself)
python3 -m venv ~/aether-venv                      # Windows:  py -3 -m venv "$HOME\aether-venv"

# 2. the AI packages (the first command is large, 1-3 GB)
~/aether-venv/bin/python -m pip install torch torchaudio
~/aether-venv/bin/python -m pip install numpy soundfile pyyaml audioread demucs yt-dlp "audio-separator[cpu]"
#    Windows:  & "$HOME\aether-venv\Scripts\python.exe" -m pip install ...
#    NVIDIA graphics card: see the Guide tab for the GPU versions (much faster).

# 3. FFmpeg
#    Windows: winget install Gyan.FFmpeg    macOS: brew install ffmpeg    Debian/Ubuntu: sudo apt install ffmpeg
```

Then open **Settings** in the app and press **Check again**: every line should be green.

### 4. Models

Models are **not included** - they are large and each has its own licence. Open the **Models** tab: it links to good
models on Hugging Face (RoFormer models for vocals / instrumental / karaoke, and a large collection that includes the
Demucs models `htdemucs` and `htdemucs_6s` for drums, bass, piano and guitar). Download the files a model needs and drop
them onto the tab.

**Only use models from authors you trust:** some model files (for example Demucs `.th`) can run code on your computer
when they are loaded.

## Building from source

You need a **JDK 11 or newer** (a JDK 22+ also builds the Windows File Explorer picker; older JDKs skip it and the app
falls back to Java's own windows).

```sh
build.bat          # Windows: the jar and its starters
build-exe.bat      # Windows: the same, plus "Aether Audio.exe" (also needs gcc and windres from MinGW / LLVM-MinGW)
sh build.sh        # macOS / Linux
```

Everything built goes to `release/<version>/`, which is not part of the repository. The version is `App.VERSION`.

The jar has [FlatLaf](https://www.formdev.com/flatlaf/) (in `lib/`) bundled inside. There are no
other Java dependencies and no build tool to install.

## How the code is organised

```
src/main/java/aether/        the window (Java 11, Swing)
src/main/java22/aether/      WinPicker - Windows' file/folder window, needs Java 22+ (loaded only when available)
src/main/resources/engine/   aether_engine.py - the Python side: separation, editor, downloads, file info
src/launcher/                the starters: run.sh, Run Aether Audio.bat and the .exe starter (launcher.c)
src/tools/                   build helper that writes the .exe icon
lib/                         FlatLaf, the look-and-feel library (Apache 2.0)
build.bat, build-exe.bat, build.sh   build scripts
```

The window and the engine talk through a simple protocol: the app writes a request to a JSON file and starts
`python aether_engine.py <command> <request.json> <cancel-flag>`; the engine prints one JSON event per line (progress,
results, errors). Creating the cancel-flag file stops a job. The engine script is copied out of the jar into the data
folder each time it changes.

| File | Role |
|---|---|
| `Main`, `App` | Start-up, the main window, sidebar menu, toasts, and the shared state (setup report, models, log). |
| `SeparatePage`, `EditorPage`, `PlayerPage`, `ModelsPage`, `DownloadPage`, `SettingsPage`, `GuidePage` | One class per tab. |
| `MiniPlayer` | The small player in the sidebar and the picture's flight between it and the Player tab. |
| `Playback` | Media playback: FFmpeg decodes, raw sound goes to the sound card, frames are timed by the sound. |
| `LiveAudio`, `Dsp` | Live sound: the devices and the running streams; noise cancellation, voice effects and the equalizer. |
| `LivePage`, `MicPage`, `VoicePage`, `OutputPage` | The three live sound tabs and what they share. |
| `Backdrop` | The soft colour and particles behind the pages. |
| `Engine` | Finds Python, runs the engine, turns its output into events. |
| `Installer` | "Install automatically": finds what is missing, plans the commands and runs them. |
| `Settings`, `Dirs` | Saved settings (`settings.properties`) and where files are kept. |
| `Model`, `Json` | A model as the engine describes it; a small JSON reader/writer. |
| `Pickers`, `WinPicker` | Choosing files and folders in each system's own window. |
| `DropSupport` | Drag and drop of files from Windows, macOS and Linux file managers. |
| `Dialogs` | The app's own pop-up windows (playlist choice, third-party warning, ...). |
| `Theme`, `Widgets`, `Responsive` | Colour themes, fonts, rounded controls, and the one/two-column page layout. |
| `AppearancePage`, `ModeToggle` | The Appearance tab and the light / dark switch. |
| `Tray` | The system tray icon the app lives in while its window is hidden. |
| `Wave` | Spreads a new theme, mode or size over the open window from where you clicked. |
| `Decor`, `Gears` | The decoration styles (steampunk, waves, cyberpunk, space, minimal). |
| `Splash`, `Teardown` | The opening page and the closing animation. |
| `AutoStart` | "Start with the computer" on Windows, macOS and Linux. |
| `Fx`, `Fancy`, `Logo` | Animations, page banners and the logo - all drawn in code. |
| `Scaling` | Interface size on 2K/4K screens, changed live on Windows. |

### Data folders

* Settings, log and a copy of the engine: `~/.aether-audio` (or an `aether-data` folder next to the jar - portable mode).
* Models, results and downloads: `~/AetherAudio/...` by default, changeable in Settings. A `models` folder next to the
  jar is used for models if it exists.
* For testing, `-Daether.home=<dir>` puts everything in `<dir>`.
## Models
https://www.mediafire.com/file/0inxicgxfyncpx6/models.zip/file
### Contributing

Issues and pull requests are welcome. Please keep the app a single jar without extra Java dependencies, keep it working
on all three systems, and describe what you tested.

## Good to know

* Separation quality depends on the model; no model is perfect, and some leave traces of other instruments.
* **Flip** only cancels well when both people have the very same video file, and only removes what the model recognised
  as music. Send flipped files as WAV or FLAC files, not through apps that convert them.
* Only download and process content you have the right to use. Using a third-party download server means trusting
  that server; the app asks before you do.

## Licence

Aether Audio is free software under the **GNU General Public License v3.0** - see [LICENSE](LICENSE). You may use,
study, change and share it; versions you share must stay under the same licence.

Copyright (C) 2026 M-cyber-7. Third-party software is listed in [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
