"""A few drawn photos and one clip on the emulator, for the theme pictures."""
import pathlib, subprocess
from PIL import Image, ImageDraw
here = pathlib.Path("/tmp/theme-fixtures"); here.mkdir(exist_ok=True)
def adb(*a): subprocess.run(["adb", *a], check=True, timeout=240)
for folder, name, count in (("DCIM/Camera", "IMG_", 9), ("Pictures/Screenshots", "Screenshot_", 4), ("Download", "DL_", 3)):
    adb("shell", f"mkdir -p /sdcard/{folder}")
    for i in range(count):
        im = Image.new("RGB", (1200, 900), ((60 + i * 47) % 220, (90 + i * 83) % 220, (120 + i * 29) % 220))
        d = ImageDraw.Draw(im)
        d.rectangle((0, 0, 400, 300), fill=(230, 40, 40)); d.ellipse((700, 400, 1100, 800), fill=(240, 220, 40))
        f = here / f"{name}{i:03d}.jpg"; im.save(f, quality=80); adb("push", str(f), f"/sdcard/{folder}/")
clip = here / "VID_1.mp4"
subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", "testsrc=size=320x240:rate=15:duration=68", "-pix_fmt", "yuv420p", str(clip)], check=True)
adb("shell", "mkdir -p /sdcard/Movies"); adb("push", str(clip), "/sdcard/Movies/")
adb("shell", "content call --uri content://media --method scan_volume --arg external_primary")
