# Third-party software

## Included in AetherAudio.jar

**FlatLaf** 3.5.4 - Copyright FormDev Software GmbH - Apache License 2.0
<https://github.com/JFormDesigner/FlatLaf> - the full licence text is inside the jar as `META-INF/FlatLaf-LICENSE`
(and inside `lib/flatlaf-3.5.4.jar`).

## Installed separately by the user (not distributed with this project)

The Python engine uses these when they are installed. Each keeps its own licence.

| Software | Used for | Licence |
|---|---|---|
| [Python](https://www.python.org) | runs the engine | PSF License |
| [PyTorch](https://pytorch.org) | runs the AI models | BSD-style |
| [Demucs](https://github.com/facebookresearch/demucs) | Demucs models | MIT |
| [audio-separator](https://github.com/nomadkaraoke/python-audio-separator) | MDX / Roformer models | MIT |
| [NumPy](https://numpy.org), [soundfile](https://github.com/bastibe/python-soundfile), [PyYAML](https://pyyaml.org) | audio data, config files | BSD / MIT |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | the Download tab | Unlicense |
| [FFmpeg](https://ffmpeg.org) | reading and writing audio and video | LGPL / GPL |

AI models are not part of this project. Every model has its own licence and terms; check them on the page you
download the model from.
