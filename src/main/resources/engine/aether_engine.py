#!/usr/bin/env python3
"""Aether Audio engine - the AI part of the app.

The Java window starts this script and talks to it with JSON lines:

    python aether_engine.py check                  -> one JSON object describing the setup
    python aether_engine.py scan <models_dir>      -> JSON list of models
    python aether_engine.py probe <file> [...]     -> one JSON line per file (duration, video?)
    python aether_engine.py separate <req.json> <cancel-flag>   -> events on stdout
    python aether_engine.py download <req.json> <cancel-flag>   -> events on stdout
    python aether_engine.py edit <req.json> <cancel-flag>       -> events on stdout (video/audio editor)
    python aether_engine.py playlist <req.json> <cancel-flag>   -> events on stdout (list a playlist's videos)

Everything printed on stdout is protocol. Library chatter is redirected to stderr.
"""
from __future__ import annotations

import gc
import json
import logging
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time
import traceback
import types
import uuid
from pathlib import Path

# ---- keep stdout clean for the protocol ------------------------------------------------
PROTO = sys.stdout
try:
    PROTO.reconfigure(encoding="utf-8", line_buffering=True)
    sys.stderr.reconfigure(encoding="utf-8", errors="replace")
except Exception:
    pass
sys.stdout = sys.stderr
_emit_lock = threading.Lock()


def emit(**event) -> None:
    with _emit_lock:
        PROTO.write(json.dumps(event, ensure_ascii=False) + "\n")
        PROTO.flush()


class Cancelled(Exception):
    pass


SAMPLE_RATE = 44100
NO_WINDOW = getattr(subprocess, "CREATE_NO_WINDOW", 0)
MODEL_EXTS = {".th", ".ckpt", ".pth", ".onnx"}
VIDEO_EXTS = {".mp4", ".mkv", ".avi", ".mov", ".webm", ".flv", ".wmv", ".m4v", ".ts", ".mts"}

EXTRA_BIN_DIRS = ["/opt/homebrew/bin", "/usr/local/bin", "/usr/bin", "/snap/bin"]


# ======================================================================================
#  ffmpeg helpers
# ======================================================================================
def find_ffmpeg():
    exe = shutil.which("ffmpeg")
    if exe:
        return exe
    name = "ffmpeg.exe" if os.name == "nt" else "ffmpeg"
    for d in EXTRA_BIN_DIRS:
        p = os.path.join(d, name)
        if os.path.exists(p):
            return p
    return None


def run_ffmpeg(args, cancel=None, on_time=None):
    exe = find_ffmpeg()
    if not exe:
        raise RuntimeError("FFmpeg was not found. Install it (see the Guide tab) and restart the app.")
    report = ["-progress", "pipe:1", "-nostats"] if on_time else []
    proc = subprocess.Popen([exe, "-hide_banner", "-loglevel", "error", "-y", *report, *args],
                            stdin=subprocess.DEVNULL, stdout=subprocess.PIPE if on_time else subprocess.DEVNULL,
                            stderr=subprocess.PIPE, creationflags=NO_WINDOW)
    if on_time:
        def follow():
            for line in proc.stdout:
                if line.startswith(b"out_time_us="):
                    try:
                        on_time(int(line.split(b"=", 1)[1]) / 1e6)
                    except ValueError:
                        pass
        threading.Thread(target=follow, daemon=True).start()
    err = []
    t = threading.Thread(target=lambda: err.append(proc.stderr.read()), daemon=True)
    t.start()
    while proc.poll() is None:
        if cancel is not None and cancel.is_set():
            proc.kill()
            proc.wait()
            raise Cancelled()
        try:
            proc.wait(timeout=0.2)
        except subprocess.TimeoutExpired:
            pass
    t.join(timeout=2)
    if proc.returncode != 0:
        msg = b"".join(err).decode("utf-8", "replace").strip()
        raise RuntimeError("FFmpeg failed: " + (msg[-500:] or "unknown error"))


def probe_file(path):
    info = {"path": path, "duration": None, "video": Path(path).suffix.lower() in VIDEO_EXTS, "audio": None,
            "mono": False}
    exe = find_ffmpeg()
    if not exe:
        return info
    try:
        out = subprocess.run([exe, "-hide_banner", "-i", path], stdin=subprocess.DEVNULL, stdout=subprocess.PIPE,
                             stderr=subprocess.PIPE, creationflags=NO_WINDOW, timeout=30).stderr.decode("utf-8", "replace")
        m = re.search(r"Duration:\s*(\d+):(\d+):(\d+(?:\.\d+)?)", out)
        if m:
            info["duration"] = int(m[1]) * 3600 + int(m[2]) * 60 + float(m[3])
        if re.search(r"Stream #.*Video:", out) and not re.search(r"Video: (mjpeg|png)", out):
            info["video"] = True
        if "Stream #" in out:
            info["audio"] = bool(re.search(r"Stream #.*Audio:", out))
            first = re.search(r"Stream #.*Audio:.*", out)
            info["mono"] = bool(first and re.search(r"Hz, (mono|1 channels)", first[0]))
    except Exception:
        pass
    return info


def safe_name(name):
    name = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name).strip(" .")
    return name or "untitled"


# ======================================================================================
#  model discovery
# ======================================================================================
def load_yaml(path):
    if not path or not Path(path).exists():
        return {}
    import yaml
    raw = Path(path).read_text(encoding="utf-8", errors="ignore")
    try:
        data = yaml.load(raw, Loader=yaml.FullLoader)
        return data if isinstance(data, dict) else {}
    except Exception:
        pass
    try:
        data = yaml.safe_load(re.sub(r"!!python/\w+", "", raw))
        return data if isinstance(data, dict) else {}
    except Exception:
        return {}


def pretty(name):
    words = re.split(r"[_\-\s]+", name)
    return " ".join(w if w.isupper() else w.capitalize() for w in words if w)


def is_bag(path):
    d = load_yaml(path)
    m = d.get("models")
    return isinstance(m, list) and bool(m) and all(isinstance(x, str) for x in m)


def find_config(weight):
    parent, stem = weight.parent, weight.stem
    for ext in (".yaml", ".yml", ".json"):
        c = parent / (stem + ext)
        if c.exists():
            return c
    if stem.startswith("model_"):
        for ext in (".yaml", ".yml"):
            c = parent / ("config_" + stem[6:] + ext)
            if c.exists():
                return c
    words = [w for w in re.split(r"[_\-]", stem.lower()) if len(w) > 2 and w not in ("model", "ckpt", "onnx", "pth")]
    cands = [c for c in list(parent.glob("*.yaml")) + list(parent.glob("*.yml")) if not is_bag(c)]
    best, score = None, 0
    for c in cands:
        s = sum(1 for w in words if w in c.stem.lower())
        if s > score:
            best, score = c, s
    if best is not None:
        return best
    modelish = [c for c in cands if {"model", "training"} & set(load_yaml(c))]
    return modelish[0] if len(modelish) == 1 else None


def stems_from_config(cfg):
    training = cfg.get("training") if isinstance(cfg.get("training"), dict) else {}
    target = training.get("target_instrument")
    if isinstance(target, str) and target:
        t = target.lower()
        return [t, "instrumental" if t == "vocals" else "no_" + t]
    inst = training.get("instruments")
    if isinstance(inst, list) and inst:
        return [str(s).lower() for s in inst]
    for key in ("sources", "stems", "targets", "output_stems"):
        if isinstance(cfg.get(key), list) and cfg[key]:
            return [str(s).lower() for s in cfg[key]]
    return ["vocals", "instrumental"]


def scan_models(models_dir):
    root = Path(models_dir)
    if not root.is_dir():
        return []
    files = []
    base = len(root.parts)
    for p in root.rglob("*"):
        if len(p.parts) - base > 3:
            continue
        if p.is_file() and p.suffix.lower() in MODEL_EXTS | {".yaml", ".yml"}:
            files.append(p)
    ths = [p for p in files if p.suffix.lower() == ".th"]
    out, used = [], set()

    def mk(**kw):
        d = dict(bag=[], bagWeights=None, segment=None, config=None, warning="", sizeMb=0.0)
        d.update(kw)
        return d

    for y in [p for p in files if p.suffix.lower() in (".yaml", ".yml")]:
        data = load_yaml(y)
        sigs = data.get("models")
        if not (isinstance(sigs, list) and sigs and all(isinstance(s, str) for s in sigs)):
            continue
        parts = []
        for sig in sigs:
            m = [t for t in ths if t.parent == y.parent and (t.stem == sig or t.stem.startswith(sig + "-"))]
            if m:
                parts.append(m[0])
        six = "6s" in y.stem.lower() or "6stem" in y.stem.lower()
        stems = ["drums", "bass", "other", "vocals"] + (["guitar", "piano"] if six else [])
        if len(parts) != len(sigs):
            out.append(mk(id=y.stem, name=pretty(y.stem), path=str(y), kind="demucs", stems=stems, label="Demucs",
                          config=str(y), warning="!The weight (.th) file for this Demucs model is missing"))
            continue
        used.update(parts)
        out.append(mk(id=y.stem, name=pretty(y.stem), path=str(parts[0]), kind="demucs", stems=stems, label="Demucs",
                      sizeMb=sum(p.stat().st_size for p in parts) / 1048576, config=str(y),
                      bag=[str(p) for p in parts], bagWeights=data.get("weights"), segment=data.get("segment")))
    for t in ths:
        if t in used:
            continue
        six = "6s" in t.stem.lower()
        out.append(mk(id=t.stem, name=pretty(t.stem), path=str(t), kind="demucs",
                      stems=["drums", "bass", "other", "vocals"] + (["guitar", "piano"] if six else []),
                      label="Demucs", sizeMb=t.stat().st_size / 1048576, bag=[str(t)],
                      warning="Stem list is assumed (no .yaml found)"))
    for w in files:
        ext = w.suffix.lower()
        if ext == ".ckpt":
            cfg_path = find_config(w)
            cfg = load_yaml(cfg_path)
            model = cfg.get("model") if isinstance(cfg.get("model"), dict) else {}
            roformer = "roformer" in w.stem.lower() or any(k in model for k in ("freqs_per_bands", "num_bands", "dim_freqs_in"))
            out.append(mk(id=w.stem, name=pretty(w.stem), path=str(w), kind="mdxc",
                          stems=stems_from_config(cfg) if cfg else ["vocals", "instrumental"],
                          label="Roformer" if roformer else "MDX23C", sizeMb=w.stat().st_size / 1048576,
                          config=str(cfg_path) if cfg_path else None,
                          warning="" if cfg_path else "!Needs a matching .yaml config file next to it"))
        elif ext == ".onnx":
            out.append(mk(id=w.stem, name=pretty(w.stem), path=str(w), kind="mdx", stems=["vocals", "instrumental"],
                          label="MDX-Net", sizeMb=w.stat().st_size / 1048576))
        elif ext == ".pth":
            out.append(mk(id=w.stem, name=pretty(w.stem), path=str(w), kind="vr", stems=["vocals", "instrumental"],
                          label="VR", sizeMb=w.stat().st_size / 1048576))
    for d in out:                       # every file that belongs to the model (used by "Remove" in the app)
        fl = [x for x in (d.get("bag") or [])]
        if d.get("config"):
            fl.append(d["config"])
        if d["path"] not in fl:
            fl.append(d["path"])
        d["files"] = [x for x in dict.fromkeys(fl) if os.path.exists(x)]
    out.sort(key=lambda m: (m["warning"].startswith("!"), m["name"].lower()))
    return out


# ======================================================================================
#  audio helpers
# ======================================================================================
def mix_stems(arrays):
    import numpy as np
    n = max(a.shape[0] for a in arrays)
    out = np.zeros((n, arrays[0].shape[1]), dtype=np.float32)
    for a in arrays:
        out[: a.shape[0]] += a
    return out


def write_audio(path, audio, fmt):
    import numpy as np
    import soundfile as sf
    fmt = fmt.lower()
    path = path.parent / (path.name + "." + fmt)          # never replace a dot inside the title
    path.parent.mkdir(parents=True, exist_ok=True)
    audio = np.asarray(audio, dtype=np.float32)
    peak = float(np.max(np.abs(audio))) if audio.size else 0.0
    if peak > 1.0:
        audio = audio * (0.99 / peak)
    if fmt in ("wav", "flac"):
        sf.write(str(path), audio, SAMPLE_RATE, subtype="PCM_24")
    elif fmt == "mp3":
        tmp = path.parent / (path.name + ".tmp.wav")
        sf.write(str(tmp), audio, SAMPLE_RATE, subtype="PCM_24")
        try:
            run_ffmpeg(["-i", str(tmp), "-c:a", "libmp3lame", "-b:a", "320k", str(path)])
        finally:
            tmp.unlink(missing_ok=True)
    else:
        raise ValueError("Unknown format " + fmt)
    return path


def replace_video_audio(video, audio, out_dir, base, cancel):
    ext = video.suffix.lower()
    if ext in (".webm", ".flv", ".wmv", ".ts", ".mts"):
        ext = ".mkv"
    out = out_dir / (safe_name(base) + " (new audio)" + ext)
    args = ["-i", str(video), "-i", str(audio), "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy",
            "-c:a", "aac", "-b:a", "320k", "-shortest"]
    if ext in (".mp4", ".m4v", ".mov"):
        args += ["-movflags", "+faststart"]
    run_ffmpeg(args + [str(out)], cancel)
    return out


# ======================================================================================
#  separation
# ======================================================================================
QUALITY = {
    "fast": {"windows": 2, "shifts": 0, "overlap": 0.25, "half": True},
    "balanced": {"windows": 3, "shifts": 1, "overlap": 0.25, "half": True},
    "best": {"windows": 6, "shifts": 2, "overlap": 0.50, "half": False},
}


# "Overlap": how much neighbouring pieces of the song overlap. "auto" leaves it to the quality setting.
# Demucs and MDX take it as a share of a piece; MDX23C / RoFormer take the number of overlapping windows; VR has none.
OVERLAP = {"low": (0.10, 2), "medium": (0.25, 4), "high": (0.50, 6), "max": (0.75, 8)}


def settings_for(quality, overlap):
    q = dict(QUALITY.get(quality, QUALITY["balanced"]))
    if overlap in OVERLAP:
        q["overlap"], q["windows"] = OVERLAP[overlap]
        q["mdxOverlap"] = q["overlap"]
    return q


# Smart VRAM management works in levels: 0 = plenty of graphics memory, 1 = normal, 2 = low, 3 = very low.
def memory_level(device):
    if device != "cuda":
        return 1
    try:
        import torch
        free = torch.cuda.mem_get_info()[0] / 1024 ** 3
    except Exception:  # noqa: BLE001
        return 1
    return 0 if free >= 8 else 1 if free >= 4 else 2 if free >= 2.5 else 3


def out_of_memory(exc):
    text = (str(exc) or exc.__class__.__name__).lower()
    return "out of memory" in text or "outofmemory" in text or "failed to allocate memory" in text


def resolve_device(pref):
    import torch
    if pref in ("auto", "cuda") and torch.cuda.is_available():
        return "cuda"
    if pref in ("auto", "mps") and getattr(torch.backends, "mps", None) and torch.backends.mps.is_available():
        return "mps"
    return "cpu"


def free_memory():
    gc.collect()
    try:
        import torch
        if torch.cuda.is_available():
            torch.cuda.empty_cache()
    except Exception:
        pass


class DemucsRunner:
    def __init__(self, model, device, quality, level=1):
        import torch
        from demucs.apply import BagOfModels
        from demucs.states import load_model
        self.torch, self.device, self.quality = torch, torch.device(device), quality
        self.level = level
        parts = [load_model(p) for p in model["bag"]]
        if len(parts) == 1 and not model.get("bagWeights") and not model.get("segment"):
            self.model = parts[0]
        else:
            self.model = BagOfModels(parts, model.get("bagWeights"), model.get("segment"))
        self.n_models = len(parts)
        self.model.eval()
        self.sources = list(self.model.sources)

    def separate(self, wav, work, progress, cancel):
        import numpy as np
        import soundfile as sf
        import demucs.apply as dapply
        torch = self.torch
        data, _ = sf.read(str(wav), dtype="float32", always_2d=True)
        if data.shape[1] == 1:
            data = np.repeat(data, 2, axis=1)
        mix = torch.from_numpy(np.ascontiguousarray(data.T))
        ref = mix.mean(0)
        mean, std = ref.mean(), ref.std().clamp_min(1e-8)
        mix = (mix - mean) / std
        shifts = self.quality["shifts"]
        total = self.n_models * max(shifts, 1)
        state = {"pass": 0}

        def shim(iterable, **_kw):
            idx = state["pass"]
            state["pass"] += 1
            items = list(iterable)
            n = max(len(items), 1)

            def gen():
                for i, item in enumerate(items):
                    if cancel.is_set():
                        raise Cancelled()
                    progress(min((idx + i / n) / total, 0.99), "Separating stems")
                    yield item
            return gen()

        options = {}
        # smaller pieces save memory; Hybrid Transformer models always work on their trained length, so not for those
        parts = getattr(self.model, "models", [self.model])
        if self.level >= 2 and not any(type(p).__name__ == "HTDemucs" for p in parts):
            options["segment"] = 8 if self.level == 2 else 4
        original = dapply.tqdm
        dapply.tqdm = types.SimpleNamespace(tqdm=shim)
        try:
            with torch.no_grad():
                out = dapply.apply_model(self.model, mix[None], shifts=shifts, split=True,
                                         overlap=self.quality["overlap"], progress=True,
                                         device=self.device, num_workers=0, **options)[0]
        finally:
            dapply.tqdm = original
        out = out * std + mean
        res = {name: out[i].cpu().numpy().T.copy() for i, name in enumerate(self.sources)}
        del out, mix
        return res

    def close(self):
        del self.model


class UvrRunner:
    """Roformer / MDX23C (.ckpt + .yaml), MDX-Net (.onnx) and VR (.pth) through audio-separator."""

    def __init__(self, model, device, quality, temp_dir, level=1):
        import torch
        from audio_separator.separator import Separator
        self.torch, self.model = torch, model
        # half precision needs far less graphics memory, so low memory turns it on for any quality
        self.use_half = (bool(quality.get("half")) or level >= 2) and device == "cuda" and model["kind"] == "mdxc"
        sep = Separator(log_level=logging.WARNING, model_file_dir=str(Path(model["path"]).parent),
                        output_dir=str(temp_dir), output_format="WAV", normalization_threshold=0.99,
                        sample_rate=SAMPLE_RATE, use_soundfile=True)
        if device == "cpu":
            sep.torch_device = torch.device("cpu")
            sep.onnx_execution_provider = ["CPUExecutionProvider"]
        self.sep = sep
        kind = model["kind"]
        if kind == "mdxc":
            if not model.get("config"):
                raise RuntimeError("This model needs a matching .yaml config file in the same folder.")
            from audio_separator.separator.architectures.mdxc_separator import MDXCSeparator as Cls
            data = sep.load_model_data_from_yaml(model["config"])
            arch = dict(sep.arch_specific_params["MDXC"])
            arch.update({"overlap": quality["windows"], "batch_size": 1, "process_all_stems": True})
            if level >= 3:
                arch.update({"segment_size": 128, "override_model_segment_size": True})
        elif kind == "mdx":
            from audio_separator.separator.architectures.mdx_separator import MDXSeparator as Cls
            data = sep.load_model_data_using_hash(model["path"])
            arch = dict(sep.arch_specific_params["MDX"])
            arch["batch_size"] = 4 if level == 0 else 1          # several pieces at once when there is room
            if "mdxOverlap" in quality:
                arch["overlap"] = quality["mdxOverlap"]
        else:
            from audio_separator.separator.architectures.vr_separator import VRSeparator as Cls
            data = sep.load_model_data_using_hash(model["path"])
            arch = dict(sep.arch_specific_params["VR"])
            arch["batch_size"] = 4 if level == 0 else 1
        common = {
            "logger": sep.logger, "log_level": logging.WARNING, "torch_device": sep.torch_device,
            "torch_device_cpu": sep.torch_device_cpu, "torch_device_mps": sep.torch_device_mps,
            "onnx_execution_provider": sep.onnx_execution_provider, "model_name": Path(model["path"]).stem,
            "model_path": model["path"], "model_data": data, "output_format": "WAV", "output_bitrate": None,
            "output_dir": str(temp_dir), "normalization_threshold": 0.99, "amplification_threshold": 0.0,
            "output_single_stem": None, "invert_using_spec": False, "sample_rate": SAMPLE_RATE,
            "use_soundfile": True, "use_autocast": False, "use_native_fp16": False, "use_torch_compile": False,
        }
        try:
            self.inst = Cls(common_config=common, arch_config=arch)
        except SystemExit as e:
            raise RuntimeError("The model file could not be loaded (corrupt or incompatible).") from e
        self.module = sys.modules[Cls.__module__]

    def separate(self, wav, work, progress, cancel):
        import numpy as np
        captured = {}
        name_re = re.compile(r"\(([^)]+)\)")

        def grab(stem_path, stem_source):
            m = name_re.search(Path(str(stem_path)).name)
            name = (m.group(1) if m else Path(str(stem_path)).stem).strip().lower().replace(" ", "_")
            arr = np.asarray(stem_source, dtype=np.float32)
            if arr.ndim == 1:
                arr = np.stack([arr, arr], axis=1)
            captured[name] = arr

        class ProgressIter:
            def __init__(self, iterable, *_a, **_k):
                self.items = list(iterable)

            def __iter__(self):
                n = max(len(self.items), 1)
                for i, item in enumerate(self.items):
                    if cancel.is_set():
                        raise Cancelled()
                    progress(i / n, "Separating stems")
                    yield item
                progress(1.0, "Separating stems")

        inst = self.inst
        inst.output_dir = str(work)
        inst.write_audio = grab
        original = getattr(self.module, "tqdm", None)
        self.module.tqdm = ProgressIter
        try:
            if self.use_half:
                with self.torch.autocast(device_type="cuda", dtype=self.torch.float16):
                    inst.separate(str(wav))
            else:
                inst.separate(str(wav))
        except SystemExit as e:
            raise RuntimeError("Separation aborted by the model backend.") from e
        finally:
            if original is not None:
                self.module.tqdm = original
            try:
                inst.clear_gpu_cache()
            except Exception:
                pass
        return self._label(captured)

    def _label(self, produced):
        wanted = list(self.model["stems"])
        out, left = {}, []
        for name, arr in produced.items():
            if name in wanted and name not in out:
                out[name] = arr
            else:
                left.append((name, arr))
        free = [s for s in wanted if s not in out]
        if left and len(left) == len(free):
            for (_, arr), label in zip(left, free):
                out[label] = arr
        else:
            for name, arr in left:
                out[name] = arr
        return out

    def close(self):
        del self.inst
        del self.sep


class Engine:
    def __init__(self, cancel):
        self.cancel = cancel
        self.runner = None
        self.key = None

    def drop_runner(self):
        if self.runner is not None:
            try:
                self.runner.close()
            except Exception:
                pass
        self.runner = None
        self.key = None
        free_memory()

    def get_runner(self, job, device, level=1):
        overlap = job.get("overlap", "auto")
        key = (job["model"]["path"], job["model"]["kind"], device, job["quality"], overlap, level)
        if self.runner is None or self.key != key:
            self.drop_runner()
            q = settings_for(job["quality"], overlap)
            if job["model"]["kind"] == "demucs":
                self.runner = DemucsRunner(job["model"], device, q, level)
            else:
                self.runner = UvrRunner(job["model"], device, q, Path(job["tempDir"]), level)
            self.key = key
        return self.runner

    def separate(self, job, mix_wav, work, prog):
        """Runs the model. With Smart VRAM management a graphics card that runs out of memory is not the end: it is
        tried again with smaller and smaller pieces, and at last on the processor."""
        device = resolve_device(job["device"])
        smart = bool(job.get("smartVram", True))
        level = memory_level(device) if smart else 1
        if smart and self.key and self.key[0] == job["model"]["path"] and self.key[2] == device:
            level = self.key[5]                  # the model is loaded already: its own memory is not "used up"
        while True:
            try:
                prog(0.06, "Loading model on " + device.upper())
                runner = self.get_runner(job, device, level)
                if self.cancel.is_set():
                    raise Cancelled()
                return runner.separate(mix_wav, work, lambda f, s: prog(0.08 + 0.80 * f, s), self.cancel)
            except Cancelled:
                raise
            except BaseException as exc:  # noqa: BLE001
                if not (smart and device != "cpu" and out_of_memory(exc)):
                    raise
                sys.stderr.write(traceback.format_exc())
            self.drop_runner()
            if level < 3:
                level = max(2, level + 1)
                prog(0.06, "Low graphics memory - trying again with smaller pieces")
            else:
                device = "cpu"
                prog(0.06, "Not enough graphics memory - using the processor instead")

    def run(self, jobs):
        try:
            for i, job in enumerate(jobs):
                if self.cancel.is_set():
                    emit(event="job_cancelled", index=i)
                    continue
                emit(event="job_start", index=i)
                try:
                    emit(event="job_done", index=i, outputs=self.run_job(i, job))
                except Cancelled:
                    emit(event="job_cancelled", index=i)
                except BaseException as exc:  # noqa: BLE001
                    sys.stderr.write(traceback.format_exc())
                    text = str(exc) or exc.__class__.__name__
                    if out_of_memory(exc):
                        text = ("The GPU ran out of memory. Close other GPU programs, set Quality to Fast, "
                                "or switch the device to CPU in Settings.")
                    emit(event="job_error", index=i, message=text)
                    self.drop_runner()
                finally:
                    free_memory()
        finally:
            self.drop_runner()
            emit(event="all_done")

    def run_job(self, index, job):
        def prog(frac, stage):
            emit(event="progress", index=index, fraction=max(0.0, min(frac, 1.0)), stage=stage)

        src = Path(job["input"])
        if not src.exists():
            raise FileNotFoundError("Input file not found: " + str(src))
        model = job["model"]
        if model.get("warning", "").startswith("!"):
            raise RuntimeError(model["warning"].lstrip("!"))
        work = Path(job["tempDir"]) / ("job_" + uuid.uuid4().hex[:8])
        work.mkdir(parents=True, exist_ok=True)
        try:
            prog(0.01, "Reading audio")
            mix_wav = work / "mix.wav"
            sample = float(job.get("sample", 0))          # a test: only this many seconds of the file
            cut = []
            if sample > 0:
                duration = probe_file(str(src))["duration"]
                # from a third of the way in, where a song is usually singing, not still starting
                start = max(0.0, min(duration * 0.3, duration - sample)) if duration else 0.0
                cut = ["-ss", "%.3f" % start, "-t", "%.3f" % sample]
            run_ffmpeg(cut + ["-i", str(src), "-vn", "-ac", "2", "-ar", str(SAMPLE_RATE), "-c:a", "pcm_f32le",
                              str(mix_wav)], self.cancel)
            stems = self.separate(job, mix_wav, work, prog)
            if not stems:
                raise RuntimeError("The model produced no output.")
            original = None
            if sample > 0:
                import soundfile as sf
                original = sf.read(str(mix_wav), dtype="float32", always_2d=True)[0]
            mix_wav.unlink(missing_ok=True)
            prog(0.90, "Writing files")
            return self.write_outputs(job, src, stems, work, prog, original)
        finally:
            shutil.rmtree(work, ignore_errors=True)

    def write_outputs(self, job, src, stems, work, prog, original=None):
        base = safe_name(src.stem)
        if original is not None:          # a test is kept apart, and named after its model so they can be compared
            base = safe_name("%s [test %ds, %s]" % (base[:80], int(float(job["sample"])), job["model"].get("name", "")))
        folder = Path(job["outDir"]) / base
        folder.mkdir(parents=True, exist_ok=True)

        def pick(names):
            return [s for s in names if s in stems] or list(stems)

        def mixed(names):
            return mix_stems([stems[s] for s in names]) if len(names) > 1 else stems[names[0]]

        def tag_of(names):
            return "+".join(names) if len(names) <= 3 else str(len(names)) + " stems"

        is_video = src.suffix.lower() in VIDEO_EXTS
        want_video = bool(job.get("writeVideo")) and is_video and original is None
        want_audio = bool(job.get("writeAudio", True)) or not want_video
        fmt, mode = job["format"], job["mode"]
        outputs = []
        if original is not None:
            want_audio = True
            outputs.append({"label": "original", "path": str(write_audio(folder / (base + " (original)"), original, fmt))})
        if want_audio:                                    # stems saved as plain audio files
            selected = pick(job["stems"])
            if mode in ("separate", "both"):
                for s in selected:
                    outputs.append({"label": s, "path": str(write_audio(folder / (base + " (" + s + ")"), stems[s], fmt))})
            if mode in ("combined", "both"):
                tag = tag_of(selected)
                p = write_audio(folder / (base + " [mix " + tag + "]"), mixed(selected), fmt)
                outputs.append({"label": "mix (" + tag + ")", "path": str(p)})
        if want_video:                                    # its own choice of stems goes into the video
            prog(0.95, "Putting the new audio into the video")
            names = pick(job.get("videoStems") or job["stems"])
            tmp = write_audio(work / "newaudio", mixed(names), "wav")
            v = replace_video_audio(src, tmp, folder, base, self.cancel)
            outputs.insert(0, {"label": "video (" + tag_of(names) + ")", "path": str(v)})
        prog(1.0, "Done")
        return outputs


# ======================================================================================
#  video / audio editor (FFmpeg only - no AI packages needed)
# ======================================================================================
def unique_path(folder, base, ext):
    """Never overwrite an existing file (that could even be one of the inputs)."""
    p = folder / (base + ext)
    n = 2
    while p.exists():
        p = folder / ("%s %d%s" % (base, n, ext))
        n += 1
    return p


def audio_codec(fmt):
    if fmt == "mp3":
        return ["-c:a", "libmp3lame", "-b:a", "320k"]
    if fmt == "flac":
        return ["-c:a", "flac", "-sample_fmt", "s32"]          # 24 bit
    return ["-c:a", "pcm_s24le"]


# ------------------------------------------------------------------ cancelling a sound with a flipped copy of it
# A flipped (phase inverted) copy removes a sound only when it sits on exactly the same sample at exactly the same
# loudness. So when the video's own sound is mixed with a flipped track, the track is first looked up inside it.
MATCH_SECONDS = 20 * 60          # how much of a long video is searched


def is_cancel_track(track):
    return bool(track.get("flip")) or "flipped" in Path(track["path"]).stem.lower()


def to_stereo(mono):
    # FFmpeg's own mono->stereo conversion lowers the level by 3 dB, so copy the channel instead
    return "aresample=44100,%saformat=sample_fmts=fltp:channel_layouts=stereo" % ("pan=stereo|c0=c0|c1=c0," if mono else "")


def scaled(factor):
    return "pan=stereo|c0=%.7f*c0|c1=%.7f*c1" % (factor, factor)


_latency_option = None


def limiter():
    """Catches peaks above the ceiling without changing the loudness (level=false)."""
    global _latency_option
    if _latency_option is None:                  # FFmpeg 5.1+: without it the limiter delays the sound by 5 ms
        try:
            text = subprocess.run([find_ffmpeg(), "-hide_banner", "-h", "filter=alimiter"], stdin=subprocess.DEVNULL,
                                  stdout=subprocess.PIPE, stderr=subprocess.DEVNULL, creationflags=NO_WINDOW,
                                  timeout=30).stdout.decode("utf-8", "replace")
            _latency_option = bool(re.search(r"^\s*latency\s", text, re.M))
        except Exception:  # noqa: BLE001
            _latency_option = False
    return "alimiter=limit=0.98:level=false" + (":latency=1" if _latency_option else "")


def decode_for_matching(path, mono, folder, cancel):
    import numpy as np
    raw = folder / (uuid.uuid4().hex + ".f32")
    run_ffmpeg(["-i", str(path), "-map", "0:a:0", "-vn", "-af", to_stereo(mono) + ",pan=mono|c0=0.5*c0+0.5*c1",
                "-t", str(MATCH_SECONDS), "-f", "f32le", str(raw)], cancel)
    data = np.fromfile(raw, dtype=np.float32)
    raw.unlink(missing_ok=True)
    return data


def line_up(video, track, expected):
    """Finds the track inside the video's sound: (lag, gain) with video[n + lag] ~ gain * track[n], or None."""
    import numpy as np
    rate = 44100
    seconds = len(track) // rate
    if seconds < 1 or len(video) < rate:
        return None
    # search with the loudest 30 seconds of the track
    blocks = track[: seconds * rate].reshape(seconds, rate)
    energy = np.einsum("ij,ij->i", blocks, blocks).astype(np.float64)
    span = min(30, seconds)
    first = int(np.argmax(np.convolve(energy, np.ones(span), "valid")))
    at, size = first * rate, span * rate
    piece = track[at: at + size]
    if float(energy[first: first + span].sum()) < 1e-6:
        return None

    pad = size // 2
    wide = np.concatenate([np.zeros(pad, np.float32), video, np.zeros(max(pad, size - len(video)), np.float32)])
    n = 1 << max(22, (2 * size).bit_length())
    hop = n - size + 1
    kernel = np.conj(np.fft.rfft(piece, n))
    total = len(wide) - size + 1
    match = np.empty(total, np.float32)
    for start in range(0, total, hop):
        block = np.fft.irfft(np.fft.rfft(wide[start: start + n], n) * kernel, n)
        count = min(hop, total - start)
        match[start: start + count] = np.abs(block[:count])
    near = np.flatnonzero(match >= match.max() * 0.999)          # repeated music: take the one nearest "Starts at"
    best = int(near[np.argmin(np.abs(near - (expected + at + pad)))])
    lag = best - pad - at

    # the loudness is the best fit over everything the two share, and it has to agree from part to part
    lo, hi = max(0, -lag), min(len(track), len(video) - lag)
    if hi - lo < rate:
        return None
    step = max(rate, (hi - lo) // 20)
    parts = []
    for a in range(lo, hi, step):
        s = track[a: min(a + step, hi)].astype(np.float64)
        v = video[a + lag: min(a + step, hi) + lag].astype(np.float64)
        parts.append((float(np.dot(v, s)), float(np.dot(s, s))))
    power = sum(p for _, p in parts)
    if power <= 0:
        return None
    gain = sum(c for c, _ in parts) / power
    loud = [c / p for c, p in parts if p > 0.05 * power / len(parts)]
    agree = sum(1 for g in loud if abs(g - gain) <= 0.3 * abs(gain)) / max(1, len(loud))
    if not 0.3 <= abs(gain) <= 3.0 or agree < 0.6:
        return None
    return lag, gain


def sound_options(req, length):
    """The Editor's "Sound options", as FFmpeg filters applied to the finished mix."""
    filters = []
    if req.get("denoise"):
        filters.append("afftdn=nr=20:nf=-30:tn=1")                  # follows the noise floor by itself
    if req.get("loudness"):
        filters.append("loudnorm=I=-16:TP=-1.5:LRA=11,aresample=44100")
    fade = float(req.get("fadeIn", 0))
    if fade > 0:
        filters.append("afade=t=in:d=%.2f" % fade)
    fade = float(req.get("fadeOut", 0))
    if fade > 0 and length:
        filters.append("afade=t=out:st=%.3f:d=%.2f" % (max(0.0, length - fade), fade))
    if req.get("mono"):
        filters.append("pan=mono|c0=0.5*c0+0.5*c1")                 # one channel: the same in both ears
    return filters


def do_edit(req, cancel):
    def prog(frac, stage):
        emit(event="ed_progress", fraction=max(0.0, min(frac, 1.0)), stage=stage)

    made, notes = [], []
    try:
        video = Path(req["video"]) if req.get("video") else None
        tracks = req.get("tracks") or []
        for p in ([video] if video else []) + [Path(t["path"]) for t in tracks]:
            if not p.exists():
                raise RuntimeError("File not found: " + str(p))

        vinfo = probe_file(str(video)) if video else None
        keep = bool(video and req.get("keepOriginal") and vinfo.get("audio") is not False)
        # only flipped tracks and nothing else: this file is meant for cancelling, so it must stay untouched
        flip_only = bool(tracks) and not keep and all(t.get("flip") for t in tracks)
        cancelling = keep and any(is_cancel_track(t) for t in tracks)

        inputs, chains = [], []               # chains: (input number, filters)
        if video:
            inputs += ["-i", str(video)]
            if keep:
                chains.append((0, to_stereo(vinfo.get("mono")) + ",volume=%.3f" % (float(req.get("originalVolume", 100)) / 100.0)))
        offset = 1 if video else 0
        lengths = []
        with tempfile.TemporaryDirectory(prefix="aether_edit_", dir=req.get("tempDir") or None) as work:
            original = None
            for i, t in enumerate(tracks):
                inputs += ["-i", t["path"]]
                name = Path(t["path"]).name
                start = max(0.0, float(t.get("start", 0)))
                volume = float(t.get("volume", 100)) / 100.0
                info = probe_file(t["path"])
                fit = None
                if cancelling and is_cancel_track(t):
                    prog(0.01, "Lining up " + name + " with the video's sound")
                    try:
                        import numpy  # noqa: F401
                    except ImportError:
                        notes.append(name + " was added exactly as it is: lining it up automatically needs the AI "
                                     "packages (see the Guide tab). It only cancels if it came from this same video file.")
                    else:
                        if original is None:
                            original = decode_for_matching(video, vinfo.get("mono"), Path(work), cancel)
                        fit = line_up(original, decode_for_matching(t["path"], info.get("mono"), Path(work), cancel),
                                      round(start * 44100))
                        if not fit:
                            notes.append(name + " was not found inside the video's sound, so nothing is cancelled by it; "
                                         "it was just added. Is it from the same video?")
                if fit:
                    lag, gain = fit
                    chain = to_stereo(info.get("mono")) + "," + scaled(-gain * volume)
                    if lag > 0:
                        chain += ",adelay=%dS:all=1" % lag
                    elif lag < 0:
                        chain += ",atrim=start_sample=%d,asetpts=PTS-STARTPTS" % -lag
                    notes.append("Found %s in the video's sound (starts at %.2f s, level %d%%) and cancelled it."
                                 % (name, lag / 44100.0, round(abs(gain) * 100)))
                else:
                    chain = to_stereo(info.get("mono")) + ",volume=%.3f" % volume
                    if t.get("flip"):
                        chain += "," + scaled(-1.0)
                    if start > 0:
                        chain += ",adelay=%d:all=1" % round(start * 1000)
                chains.append((offset + i, chain))
                d = info.get("duration")
                if d:
                    lengths.append(d + start)

        length = vinfo.get("duration") if video else (max(lengths) if lengths else None)

        graph = None
        if chains:
            parts = ["[%d:a:0]%s[s%d]" % (n, chain, k) for k, (n, chain) in enumerate(chains)]
            tail = "".join("[s%d]" % k for k in range(len(chains)))
            if len(chains) > 1:
                tail += "amix=inputs=%d:duration=longest:dropout_transition=0:normalize=0," % len(chains)
            # no limiter when cancelling: it would change levels that have to match exactly
            exact = flip_only or (cancelling and all(is_cancel_track(t) for t in tracks))
            options = sound_options(req, length)
            if flip_only and options:                     # any change would stop it cancelling
                notes.append("Sound options were left out: a flipped file has to stay exactly as it is.")
                options = []
            parts.append(tail + ",".join(["anull" if exact else limiter()] + options) + "[mix]")
            graph = ";".join(parts)

        folder = Path(req["outDir"])
        folder.mkdir(parents=True, exist_ok=True)
        stem = Path(tracks[0]["path"]).stem if tracks else ""
        if flip_only:
            base = safe_name(req.get("name") or re.sub(r" \(flipped\)( \d+)?$", "", stem))
        else:
            base = safe_name(req.get("name") or (video.stem if video else stem))
        want_video = bool(req.get("writeVideo")) and video is not None
        want_audio = bool(req.get("writeAudio")) or not want_video
        if want_audio and not graph:
            raise RuntimeError("There is no audio to save - add a track or keep the original audio.")
        steps = int(want_video) + int(want_audio)
        done_steps = 0

        def follow(stage):
            def on_time(sec):
                if length:
                    prog((done_steps + min(sec / length, 1.0)) / steps, stage)
            return on_time

        if want_video:
            ext = video.suffix.lower()
            if ext in (".webm", ".flv", ".wmv", ".ts", ".mts"):
                ext = ".mkv"
            out = unique_path(folder, safe_name(req.get("name") or video.stem) + " (edited)", ext)
            args = list(inputs)
            if graph:
                # pad with silence so a short track does not cut the picture; -t stops at the video length
                args += ["-filter_complex", graph + ";[mix]apad[out]", "-map", "0:v:0", "-map", "[out]",
                         "-c:v", "copy", "-c:a", "aac", "-b:a", "320k"]
                args += ["-t", "%.3f" % length] if length else ["-shortest"]
            else:
                args += ["-map", "0:v:0", "-c:v", "copy", "-an"]
            if ext in (".mp4", ".m4v", ".mov"):
                args += ["-movflags", "+faststart"]
            prog(0.01, "Writing the video")
            made.append(out)
            run_ffmpeg(args + [str(out)], cancel, follow("Writing the video"))
            done_steps += 1
        if want_audio:
            fmt = req.get("format", "wav")
            if flip_only and fmt == "mp3":
                fmt = "flac"
                notes.append("Saved as FLAC instead of MP3: MP3 changes the sound, and then it cancels badly.")
            out_a = unique_path(folder, base + (" (flipped)" if flip_only else " (mix)"), "." + fmt)
            if video and length and not flip_only:      # same length as the video, so it lines up with it
                args = list(inputs) + ["-filter_complex", graph + ";[mix]apad[out]", "-map", "[out]", "-vn"]
                args += audio_codec(fmt) + ["-t", "%.3f" % length]
            else:
                args = list(inputs) + ["-filter_complex", graph, "-map", "[mix]", "-vn"] + audio_codec(fmt)
            prog(done_steps / steps + 0.01, "Writing the audio")
            made.append(out_a)
            run_ffmpeg(args + [str(out_a)], cancel, follow("Writing the audio"))
            if flip_only:
                notes.append("Send the flipped file to your friend as it is. In their Editor: choose the same video, "
                             "add this file, keep the video's sound, and export.")

        outputs = [{"label": "video" if p.suffix.lower() in VIDEO_EXTS else "flipped" if flip_only else "audio mix",
                    "path": str(p)} for p in made]
        prog(1.0, "Done")
        emit(event="ed_done", outputs=outputs, notes=notes)
    except Cancelled:
        for p in made:                        # half-written files are useless
            p.unlink(missing_ok=True)
        emit(event="ed_cancelled")
    except Exception as exc:  # noqa: BLE001
        sys.stderr.write(traceback.format_exc())
        for p in made:
            p.unlink(missing_ok=True)
        emit(event="ed_error", message=str(exc) or exc.__class__.__name__)


# ======================================================================================
#  download
# ======================================================================================
# Three routes:  "direct"  yt-dlp on this computer's connection
#                "proxy"   yt-dlp through a proxy the user typed in
#                "cobalt"  a cobalt server (https://github.com/imputnet/cobalt) the user chose does the fetching
MEDIA_OUT = {"audio": {".wav", ".mp3", ".ogg", ".opus", ".m4a", ".flac"}, "video": {".mp4", ".webm", ".mkv", ".mov"}}
AGENT = "AetherAudio/1.0"


def clean_error(exc):
    return re.sub(r"\x1b\[[0-9;]*m", "", str(exc)).replace("ERROR: ", "").strip()


def ydl_common(req):
    opts = {"quiet": True, "no_warnings": True, "noprogress": True, "retries": 3}
    if req.get("route") == "proxy":
        opts["proxy"] = req.get("server", "")
    return opts


def looks_blocked(message):
    m = message.lower()
    return any(s in m for s in ("not a bot", "429", "too many requests", "sign in to confirm", "rate-limit",
                                "rate limit", "http error 403"))


def fail(message):
    emit(event="dl_error", message=message, blocked=looks_blocked(message))


def do_playlist(req, cancel):
    """Lists the videos behind a link without downloading anything."""
    try:
        import yt_dlp
    except ImportError:
        emit(event="pl_error", message="Reading a playlist needs yt-dlp. Open Settings > Check setup for the install command.")
        return
    opts = ydl_common(req)
    opts.update({"extract_flat": "in_playlist", "skip_download": True, "playlistend": 500, "ignoreerrors": False})
    try:
        with yt_dlp.YoutubeDL(opts) as ydl:
            info = ydl.extract_info(req["url"], download=False)
    except Exception as exc:  # noqa: BLE001
        emit(event="pl_error", message=clean_error(exc) or "The playlist could not be read.")
        return
    if cancel.is_set():
        return
    entries = (info or {}).get("entries")
    items = []
    for e in entries or []:
        if not e:
            continue
        url = e.get("url") or e.get("webpage_url") or ""
        title = e.get("title") or url
        if not re.match(r"(?i)^https?://", url) or title in ("[Private video]", "[Deleted video]"):
            continue
        items.append({"url": url, "title": title, "duration": e.get("duration")})
    emit(event="pl_items", title=(info or {}).get("title") or "Playlist", playlist=entries is not None, items=items)


def do_download(req, cancel):
    out_dir = Path(req["outDir"])
    out_dir.mkdir(parents=True, exist_ok=True)
    emit(event="dl_progress", fraction=0.02, stage="Connecting")
    try:
        if req.get("route") == "cobalt":
            path = download_cobalt(req, out_dir, cancel)
        else:
            path = download_ytdlp(req, out_dir, cancel)
    except Cancelled:
        emit(event="dl_cancelled")
        return
    except Exception as exc:  # noqa: BLE001
        if cancel.is_set():
            emit(event="dl_cancelled")
            return
        sys.stderr.write(traceback.format_exc())
        fail(clean_error(exc) or "Download failed.")
        return
    emit(event="dl_progress", fraction=1.0, stage="Done")
    emit(event="dl_done", path=str(path))


def download_ytdlp(req, out_dir, cancel):
    try:
        import yt_dlp
    except ImportError:
        raise RuntimeError("yt-dlp is not installed. Open Settings > Check setup for the install command.")
    final = {"path": None}

    def hook(d):
        if cancel.is_set():
            raise Cancelled()
        if d.get("status") == "downloading":
            total = d.get("total_bytes") or d.get("total_bytes_estimate") or 0
            frac = (d.get("downloaded_bytes") or 0) / total if total else 0.0
            speed = d.get("speed")
            extra = " - %.1f MB/s" % (speed / 1048576) if speed else ""
            emit(event="dl_progress", fraction=min(frac * 0.9, 0.9), stage="Downloading %d%%%s" % (frac * 100, extra))
        elif d.get("status") == "finished":
            emit(event="dl_progress", fraction=0.92, stage="Converting")

    # playlist items get their id in the name, so two videos with the same title do not collide
    name = "%(title).140B [%(id)s].%(ext)s" if req.get("inPlaylist") else "%(title).150B.%(ext)s"
    opts = ydl_common(req)
    opts.update({"outtmpl": str(out_dir / name), "noplaylist": True, "windowsfilenames": True,
                 "progress_hooks": [hook], "post_hooks": [lambda p: final.__setitem__("path", p)]})
    ff = find_ffmpeg()
    if ff:
        opts["ffmpeg_location"] = os.path.dirname(ff)
    if req.get("video"):
        opts.update({"format": "bv*+ba/b", "merge_output_format": "mp4"})
    else:
        opts.update({"format": "bestaudio/best",
                     "postprocessors": [{"key": "FFmpegExtractAudio", "preferredcodec": "wav"}]})
    with yt_dlp.YoutubeDL(opts) as ydl:
        ydl.download([req["url"]])
    if not final["path"] or not os.path.exists(final["path"]):
        raise RuntimeError("The download finished but the file could not be located.")
    return final["path"]


COBALT_ERRORS = {
    "api.auth.key.missing": "This server needs an API key. Enter the key its owner gave you.",
    "api.auth.key.invalid": "The server did not accept the API key.",
    "api.auth.key.not_found": "The server did not accept the API key.",
    "api.auth.jwt.missing": "This server only works in its own web page (bot protection). Choose a server that allows apps.",
    "api.auth.turnstile.missing": "This server only works in its own web page (bot protection). Choose a server that allows apps.",
    "api.youtube.login": "YouTube is asking this server to sign in (it is blocked there). Try another server.",
    "api.link.invalid": "The server does not recognise this link.",
    "api.link.unsupported": "The server does not support this site.",
    "api.service.disabled": "The server has switched this site off.",
    "api.content.video.unavailable": "The video is not available.",
    "api.content.video.private": "The video is private.",
    "api.content.video.age": "The video is age restricted.",
    "api.content.video.region": "The video is not available in the server's country.",
    "api.rate_exceeded": "Too many requests to this server. Wait a little.",
}


def download_cobalt(req, out_dir, cancel):
    import urllib.error
    import urllib.request

    server = req.get("server", "").strip()
    if "://" not in server:
        server = "https://" + server
    if not re.match(r"(?i)^https?://[^/]+", server):
        raise RuntimeError("The server address must start with http:// or https://")
    video = bool(req.get("video"))
    # alwaysProxy: the file comes through the server, never straight from the video site to this computer
    body = {"url": req["url"], "downloadMode": "auto" if video else "audio", "audioFormat": "wav",
            "videoQuality": "1080", "youtubeVideoContainer": "mp4", "filenameStyle": "pretty",
            "alwaysProxy": True, "localProcessing": "disabled"}
    headers = {"Accept": "application/json", "Content-Type": "application/json", "User-Agent": AGENT}
    if req.get("key"):
        headers["Authorization"] = "Api-Key " + req["key"].strip()

    class NoRedirect(urllib.request.HTTPRedirectHandler):      # never carry the API key to another address
        def redirect_request(self, *_a, **_k):
            return None

    try:
        request = urllib.request.Request(server.rstrip("/") + "/", json.dumps(body).encode("utf-8"), headers)
        with urllib.request.build_opener(NoRedirect).open(request, timeout=60) as r:
            raw = r.read(1 << 20)
    except urllib.error.HTTPError as exc:
        raw = exc.read(1 << 20)                               # cobalt explains errors in the body
        if not raw.lstrip().startswith(b"{"):
            raise RuntimeError("The server answered with HTTP %d. Is this the API address of a cobalt server?" % exc.code)
    except urllib.error.URLError as exc:
        raise RuntimeError("Could not reach the server: %s" % exc.reason)
    try:
        answer = json.loads(raw.decode("utf-8"))
        status = answer.get("status")
    except Exception:
        raise RuntimeError("That address did not answer like a cobalt server. Use the server's API address, not its web page.")

    if status == "error":
        code = str((answer.get("error") or {}).get("code") or "unknown")
        known = COBALT_ERRORS.get(code.replace("error.", "", 1))
        raise RuntimeError(known or "The server could not download this (%s)." % code[:80])
    if status in ("tunnel", "redirect"):
        url, name = answer.get("url"), answer.get("filename")
    elif status == "picker":
        wanted = [i for i in answer.get("picker") or [] if i.get("type") == "video"] if video else []
        url = wanted[0].get("url") if wanted else (None if video else answer.get("audio"))
        name = None if video else answer.get("audioFilename")
    else:
        raise RuntimeError("The server sent an answer this app does not understand.")
    if not url or not re.match(r"(?i)^https?://", str(url)):
        raise RuntimeError("The server did not offer a file for this link.")

    # The name comes from a stranger: keep only a plain media file name.
    kind = "video" if video else "audio"
    name = safe_name(str(name or "download"))
    suffix = Path(name).suffix.lower()
    stem = Path(name).stem if suffix else name
    if suffix not in MEDIA_OUT[kind]:
        suffix = ".mp4" if video else ".wav"
    stem = stem.encode("utf-8")[:150].decode("utf-8", "ignore").strip(" .") or "download"
    target = unique_path(out_dir, stem, suffix)
    part = target.parent / (target.name + ".part")

    emit(event="dl_progress", fraction=0.05, stage="The server is preparing the file")
    try:
        with urllib.request.urlopen(urllib.request.Request(str(url), headers={"User-Agent": AGENT}), timeout=120) as r:
            if (r.headers.get_content_type() or "").startswith(("text/", "application/json")):
                raise RuntimeError("The server sent a web page or an error instead of a media file.")
            total = int(r.headers.get("Content-Length") or r.headers.get("Estimated-Content-Length") or 0)
            got, last = 0, 0.0
            with open(part, "wb") as out:
                while True:
                    if cancel.is_set():
                        raise Cancelled()
                    chunk = r.read(1 << 16)
                    if not chunk:
                        break
                    out.write(chunk)
                    got += len(chunk)
                    if time.monotonic() - last > 0.2:
                        last = time.monotonic()
                        frac = min(got / total, 1.0) if total else 0.5
                        emit(event="dl_progress", fraction=0.05 + 0.9 * frac, stage="Downloading %.1f MB" % (got / 1048576))
        if got == 0:
            raise RuntimeError("The server sent an empty file. It is probably blocked by the video site - try another server.")
        declared = int(r.headers.get("Content-Length") or 0)
        if declared and got < declared:
            raise RuntimeError("The download was cut off. Try again.")
        if find_ffmpeg() and probe_file(str(part)).get("audio") is None:
            raise RuntimeError("What the server sent is not a playable media file.")
        os.replace(part, target)
    finally:
        if part.exists():
            part.unlink()
    return target


# ======================================================================================
#  setup check
# ======================================================================================
def do_check():
    import importlib.util
    info = {"python": sys.version.split()[0], "executable": sys.executable, "platform": sys.platform,
            "torch": None, "cuda": False, "gpu": None, "mps": False, "torchError": None}
    for mod in ("numpy", "soundfile", "yaml", "demucs", "audio_separator", "yt_dlp"):
        info[mod] = importlib.util.find_spec(mod) is not None
    ff = find_ffmpeg()
    info["ffmpeg"] = ff
    # being installed is not enough: import them, so a missing dependency shows up here and not in the middle of a job
    for mod, target in (("demucs", "demucs.apply"), ("audio_separator", "audio_separator.separator")):
        if info[mod]:
            try:
                importlib.import_module(target)
            except (Exception, SystemExit) as exc:  # noqa: BLE001
                info[mod] = False
                info[mod + "_error"] = str(exc) or exc.__class__.__name__
    try:
        import torch
        info["torch"] = torch.__version__
        info["cuda"] = bool(torch.cuda.is_available())
        if info["cuda"]:
            info["gpu"] = torch.cuda.get_device_name(0)
        info["mps"] = bool(getattr(torch.backends, "mps", None) and torch.backends.mps.is_available())
    except Exception as exc:  # noqa: BLE001
        info["torchError"] = str(exc)
    PROTO.write(json.dumps(info) + "\n")
    PROTO.flush()


# ======================================================================================
def main():
    if len(sys.argv) < 2:
        print("usage: aether_engine.py check|scan|probe|separate|download|edit|playlist", file=sys.stderr)
        return 2
    cmd = sys.argv[1]
    if cmd == "check":
        do_check()
    elif cmd == "scan":
        PROTO.write(json.dumps(scan_models(sys.argv[2])) + "\n")
    elif cmd == "probe":
        for p in sys.argv[2:]:
            PROTO.write(json.dumps(probe_file(p)) + "\n")
        PROTO.flush()
    elif cmd in ("separate", "download", "edit", "playlist"):
        # argv: <cmd> <request.json> <cancel-flag-file>.  Cancelling = the window creates the flag file.
        # (Not stdin: a thread blocked on stdin can deadlock heavy imports such as torch on Windows.)
        request = json.loads(Path(sys.argv[2]).read_text(encoding="utf-8"))
        flag = sys.argv[3]
        cancel = threading.Event()

        def watch():
            while not cancel.is_set():
                if os.path.exists(flag):
                    cancel.set()
                time.sleep(0.25)

        threading.Thread(target=watch, daemon=True).start()
        if cmd == "separate":
            Engine(cancel).run(request["jobs"])
        elif cmd == "edit":
            do_edit(request, cancel)
        elif cmd == "playlist":
            do_playlist(request, cancel)
        else:
            do_download(request, cancel)
    else:
        print("unknown command " + cmd, file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
