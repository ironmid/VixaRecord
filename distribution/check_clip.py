"""Check a device recording with ffprobe. Example: check_clip.py demo.mp4 --fps 24 --audio 2"""
import argparse
import json
import subprocess
from fractions import Fraction

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("clip")
parser.add_argument("--fps", type=int, help="Check a constant video frame rate")
parser.add_argument("--audio", type=int, choices=[0, 1, 2], required=True)
args = parser.parse_args()


def check(ok, reason):
    if not ok:
        raise SystemExit(reason)


base = ["ffprobe", "-v", "error"]
streams = json.loads(subprocess.check_output(
    base + ["-show_streams", "-of", "json", args.clip]))["streams"]
video, = [s for s in streams if s["codec_type"] == "video"]
audio = [s for s in streams if s["codec_type"] == "audio"]
check(len(audio) == args.audio and all(s["codec_name"] == "aac" for s in audio),
      f"Expected {args.audio} AAC tracks, found {len(audio)} audio tracks")
duration = float(video["duration"])
check(duration > 0 and int(video["nb_frames"]) > 1, "No playable video")
for track in audio:
    difference = abs(float(track.get("start_time", 0)) + float(track["duration"]) - duration)
    check(difference < 0.25, f"Audio and video ends differ by {difference:.3f} seconds")
if args.fps:
    check(args.fps > 0, "Expected positive fps")
    expected = 1 / (Fraction(video["time_base"]) * args.fps)
    with subprocess.Popen(base + ["-select_streams", "v:0", "-show_entries", "packet=pts",
                                   "-of", "csv=p=0", args.clip], stdout=subprocess.PIPE, text=True) as proc:
        count = 0
        for count, row in enumerate(proc.stdout, 1):
            pts = int(row.strip().split(",")[0])
            if count == 1:
                first = pts
            check(abs(pts - first - (count - 1) * expected) <= 1, f"CFR drift at frame {count}")
        check(proc.wait() == 0 and count == int(video["nb_frames"]), "Incomplete video packet list")
print(f"{video['width']}x{video['height']} · {duration:.3f} s · {video['avg_frame_rate']} fps · {len(audio)} AAC")
