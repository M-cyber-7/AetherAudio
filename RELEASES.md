# Releases

What changed in each version of Aether Audio. Downloads are on the
[Releases page](https://github.com/M-cyber-7/AetherAudio/releases).

## 1.0.0 - first public version

Aether Audio's main goal is to **remove music from videos**, using AI models that run on your own computer.

### What is in it

* **Remove music from a video** and get the video back with only the sounds you keep.
* **Share the result without sharing the work:** flip the extracted music in the Editor and send it to a friend who has
  the same video. Adding it to their video cancels the music, so they do not need to run the AI.
* **Editor** for replacing, mixing and flipping audio.
* **Player** with a mini player in the sidebar.
* **Models** tab to add and remove AI models.
* **Download** tab for video and playlist links.
* **Guide** tab with setup steps, light and dark theme, one jar for Windows, macOS and Linux.

### Download

| File | What it is |
|---|---|
| `AetherAudio.jar` | The app. This is all you need to open it. |
| `Run Aether Audio.bat` | Optional starter for Windows. Put it next to the jar. |
| `run.sh` | Optional starter for macOS and Linux. Put it next to the jar. |

### Before you start

* **Java 11 or newer** to open the app.
* **Python 3.10+** and **FFmpeg** for separating and editing. The Guide tab shows how to install them.
* **AI models are not included.** Add them in the Models tab.

### Known limits

* Tested on Windows 11. The app is written to run on macOS and Linux too, but has not been tried on real machines yet.
* Cancelling music with a flipped file works well only when both people have the very same video file.
* No model is perfect: some traces of music can remain.

<!--
For the next version, copy this block above the 1.0.0 section and fill it in.
Also change VERSION in src/main/java/aether/App.java and rebuild the jar.

## 1.1.0 - short title

### New
*
### Fixed
*
### Changed
*
-->
