#!/usr/bin/env python3
"""Render an independent FFmpeg reference or check an APK's control-project export."""
import argparse
import array
import json
import math
from pathlib import Path
import subprocess

ASSETS = Path(__file__).resolve().parents[1] / "app/src/main/assets/control-project"
PLACEMENT = {
    "full": (1.0, 0.0, 0.0),
    "top_left": (0.36, -0.59, 0.57),
    "top_right": (0.36, 0.59, 0.57),
    "bottom_right": (0.36, 0.59, -0.57),
}


def render_reference(project, output):
    width, height = 960, 540
    duration = project["durationMs"] / 1000
    command = ["ffmpeg", "-v", "error", "-y", "-filter_complex_threads", "1", "-f", "lavfi", "-i",
               f"color=black:s={width}x{height}:r={project['fps']}:d={duration}"]
    previous_video = "[0:v]"
    audio = []
    filters = []
    input_id = 0
    tracks = sorted(project["tracks"], key=lambda track: {"video": 0, "graphic": 1, "audio": 2}[track["kind"]])
    for track in tracks:
        for clip in track["clips"]:
            input_id += 1
            kind = track["kind"]
            start, length, entrance, exit_length = (
                clip.get(key, 0) / 1000 for key in ("start", "duration", "fadeIn", "fadeOut")
            )
            if kind == "graphic":
                command += ["-loop", "1", "-framerate", str(project["fps"])]
            command += ["-i", str(ASSETS / clip["file"])]
            if kind == "audio":
                chain = [f"atrim=duration={length}", "asetpts=PTS-STARTPTS"]
                if entrance:
                    chain.append(f"afade=t=in:d={entrance}")
                if exit_length:
                    chain.append(f"afade=t=out:st={length-exit_length}:d={exit_length}")
                chain.append(f"adelay={clip['start']}:all=1")
                audio.append(f"[a{input_id}]")
                filters.append(f"[{input_id}:a]" + ",".join(chain) + audio[-1])
                continue
            scale, anchor_x, anchor_y = PLACEMENT[track.get("placement", "full")]
            w, h = round(width * scale / 2) * 2, round(height * scale / 2) * 2
            x = round(width * (1 + anchor_x) / 2 - w / 2)
            y = round(height * (1 - anchor_y) / 2 - h / 2)
            chain = [f"trim=duration={length}", "setpts=PTS-STARTPTS", f"scale={w}:{h}", "format=yuva420p"]
            if entrance:
                chain.append(f"fade=t=in:d={entrance}:alpha=1")
            if exit_length:
                chain.append(f"fade=t=out:st={length-exit_length}:d={exit_length}:alpha=1")
            chain.append(f"setpts=PTS+{start}/TB")
            filters.append(f"[{input_id}:v]" + ",".join(chain) + f"[clip{input_id}]")
            filters.append(f"{previous_video}[clip{input_id}]overlay=x={x}:y={y}:"
                           f"eof_action=pass:repeatlast=0:enable='gte(t,{start})*lt(t,{start+length})'[video{input_id}]")
            previous_video = f"[video{input_id}]"
    filters.append("".join(audio) + f"amix=inputs={len(audio)}:normalize=0:dropout_transition=0,"
                   f"apad=whole_dur={duration}[audio]")
    command += ["-filter_complex", ";".join(filters), "-map", previous_video, "-map", "[audio]", "-t", str(duration),
                "-c:v", "libx264", "-threads", "2", "-preset", "fast", "-crf", "19", "-pix_fmt", "yuv420p",
                "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart", str(output)]
    subprocess.run(command, check=True)


def frame(path, second, width, height):
    data = subprocess.check_output(
        ["ffmpeg", "-v", "error", "-ss", str(second), "-i", str(path), "-frames:v", "1",
         "-threads", "1", "-f", "rawvideo", "-pix_fmt", "rgb24", "-"]
    )
    assert len(data) == width * height * 3, f"Missing frame at {second}s"
    return data


def pixel(data, width, height, x, y):
    start = (int(y * height) * width + int(x * width)) * 3
    return data[start:start+3]


def audio_window(path, start, span):
    data = subprocess.check_output(
        ["ffmpeg", "-v", "error", "-ss", str(start), "-i", str(path), "-t", str(span),
         "-vn", "-ac", "1", "-ar", "48000", "-f", "f32le", "-"]
    )
    samples = array.array("f")
    samples.frombytes(data)
    assert len(samples) >= round(span * 48000) - 128, f"Missing audio at {start}s"
    return samples


def rms(samples):
    return math.sqrt(sum(sample * sample for sample in samples) / len(samples))


def check(path, duration):
    metadata = json.loads(subprocess.check_output(
        ["ffprobe", "-v", "error", "-show_streams", "-show_format", "-of", "json", str(path)]
    ))
    video, = [stream for stream in metadata["streams"] if stream["codec_type"] == "video"]
    audio, = [stream for stream in metadata["streams"] if stream["codec_type"] == "audio"]
    assert video["codec_name"] == "h264" and audio["codec_name"] == "aac"
    assert video["width"] * 9 == video["height"] * 16
    assert abs(float(metadata["format"]["duration"]) - duration) <= .1
    w, h = video["width"], video["height"]
    composite = frame(path, 4.3, w, h)
    base = pixel(composite, w, h, .13, .63)
    upper_left = pixel(composite, w, h, .10, .13)
    upper_right = pixel(composite, w, h, .86, .13)
    lower_right = pixel(composite, w, h, .86, .80)
    assert base[2] > base[0] + 30, f"V1: {list(base)}"
    assert upper_left[1] > upper_left[0] + 35, f"V2: {list(upper_left)}"
    assert upper_right[0] > upper_right[1] + 35, f"V3: {list(upper_right)}"
    assert lower_right[2] > lower_right[1] + 30 and lower_right[0] > lower_right[1] + 15, f"V4: {list(lower_right)}"

    title = pixel(frame(path, 1.5, w, h), w, h, .042, .875)
    assert title[1] > 120 and title[2] > 150, f"First title accent: {list(title)}"
    second_title = pixel(frame(path, 8.8, w, h), w, h, .042, .875)
    assert second_title[1] > 120 and second_title[2] > 150, f"Second title accent: {list(second_title)}"
    assert max(frame(path, 5.5, w, h)) <= 6, "5–6s must render black"
    assert rms(audio_window(path, 5.20, .5)) < .003, "5–6s must be silent"

    early = pixel(frame(path, .2, w, h), w, h, .13, .63)
    settled = pixel(frame(path, .9, w, h), w, h, .13, .63)
    resumed = pixel(frame(path, 6.9, w, h), w, h, .13, .63)
    tail = pixel(frame(path, 11.8, w, h), w, h, .13, .63)
    assert 5 < early[2] < settled[2] / 2, "Missing video fade-in"
    assert resumed[2] > 65 and tail[2] < resumed[2] / 2, "Missing resumption or video fade-out"
    assert rms(audio_window(path, .15, .10)) < rms(audio_window(path, .86, .10)) / 2, "Missing audio fade-in"
    assert rms(audio_window(path, 11.8, .1)) < rms(audio_window(path, 11.13, .1)) / 2, "Missing audio fade-out"
    mixed = audio_window(path, 4.2, .2)
    for frequency in (220, 330, 440, 550):
        phase = [2 * math.pi * frequency * index / 48000 for index in range(len(mixed))]
        amplitude = 2 * math.hypot(sum(n*math.sin(p) for n, p in zip(mixed, phase)),
                                   sum(n*math.cos(p) for n, p in zip(mixed, phase))) / len(mixed)
        assert amplitude > 0.015, f"Missing {frequency} Hz audio layer: {amplitude:.3f}"
    print(f"PASS {w}×{h} H.264/AAC · {duration:g}s · four video colors, two fades, title, black/silent gap, four audio tones")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mp4", type=Path)
    parser.add_argument("--render-reference", action="store_true")
    args = parser.parse_args()
    project = json.loads((ASSETS / "project.json").read_text(encoding="utf-8"))
    if args.render_reference:
        render_reference(project, args.mp4)
    check(args.mp4, project["durationMs"] / 1000)


if __name__ == "__main__":
    main()
