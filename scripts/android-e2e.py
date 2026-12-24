import pathlib
import re
import subprocess
import time
import xml.etree.ElementTree as ET

OUT = pathlib.Path("smoke-out")
UI = "/sdcard/shomer-e2e-window.xml"


def adb(*args, check=True):
    return subprocess.run(["adb", *args], check=check, timeout=45,
                          stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True).stdout


def until(message, f, seconds=60):
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        result = f()
        if result:
            return result
        time.sleep(0.6)
    raise RuntimeError(f"Timed out: {message}")


def ui():
    adb("shell", "rm", "-f", UI)
    adb("shell", "uiautomator", "dump", UI, check=False)
    raw = adb("exec-out", "cat", UI, check=False)
    try:
        root = ET.fromstring(raw)
    except ET.ParseError:
        return ET.Element("hierarchy")
    (OUT / "window.xml").write_text(raw, encoding="utf-8")
    return root


def key(*keys):
    for k in keys:
        adb("shell", "input", "keyevent", "KEYCODE_" + k)


def text(node):
    return node.get("text", "")


def text_visible(label):
    return any(text(n) == label for n in ui().iter("node"))


def tap_node(n):
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", n.get("bounds", "")))
    if x1 >= x2 or y1 >= y2:
        raise RuntimeError(f"No touch bounds for {n.attrib}")
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))


def launch(activity):
    key("WAKEUP")
    adb("shell", "wm", "dismiss-keyguard")
    result = adb("shell", "am", "start", "-W", "-n", activity)
    if not re.search(r"(?m)^Status:\s+ok\s*$", result):
        raise RuntimeError(f"Activity did not start: {result}")


def scan_fixture(path, uri, projection, needle):
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", "file://" + path)
    def media():
        response = adb("shell", "content", "query", "--uri", uri, "--projection", projection)
        return next((line for line in response.splitlines() if needle in line), None)
    return until("synthetic item indexed by MediaStore", media)


def check_crash(package):
    result = adb("logcat", "-b", "crash", "-d")
    if re.search(r"Process:\s+" + re.escape(package) + r"(?:[^a-zA-Z0-9_.]|$)", result):
        raise RuntimeError(f"{package} crashed:\n{result}")


import struct
import tempfile
import zlib

PACKAGE = "com.shomer.gallery"
IMAGE = "shomer-e2e-bars.png"
STORE = "content://media/external/images/media"


def png():
    def chunk(kind, payload):
        body = kind + payload
        return struct.pack(">I", len(payload)) + body + struct.pack(">I", zlib.crc32(body))
    row = b"\0" + b"\x10\x20\xff" * 16 + b"\xff\x80\x00" * 16
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 32, 24, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(row * 24)) + chunk(b"IEND", b""))


def menu_labels(root):
    for node in root.iter():
        labels = [text(child) for child in node if child.tag == "node" and text(child)]
        if "Back to the list" in labels and "Settings" in labels:
            return labels
    return None


def choose(label, require_picture=False):
    key("MENU")
    labels = until("the complete viewer menu", lambda: menu_labels(ui()))
    if label not in labels or (require_picture and "Zoom in" not in labels):
        raise RuntimeError(f"Expected an opened, decoded photo and {label!r}; menu: {labels}")
    key(*(["DPAD_DOWN"] * labels.index(label)), "DPAD_CENTER")


def settle_media():
    """Waits until Android's media database works. On this emulator's first start its own upgrade
    and its first scan sometimes collide ("no such table: files", then "database is locked" for
    good, run 51521439862); restarting that process, as a reboot would, opens it afresh."""
    def works():
        out = ""
        for volume in ("internal", "external_primary"):
            out += adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", volume, check=False)
        for volume in ("internal", "external"):
            out += adb("shell", "content", "query", "--uri", f"content://media/{volume}/file", "--projection", "_id", check=False)
        trouble = "no such table: files" in adb("logcat", "-d", "-s", "SQLiteLog:E", check=False)
        locked = "database is locked" in adb("logcat", "-d", "-s", "SQLiteDatabase:E", "MediaProvider:W", check=False)
        ok = not (trouble or locked) and "Exception" not in out and "Error" not in out
        print("media database:", "works" if ok else f"trouble (missing table {trouble}, locked {locked}) {out[-300:]!r}", flush=True)
        return ok
    time.sleep(10)
    for _ in range(4):
        if works():
            return
        adb("shell", "su 0 pkill -f com.android.providers.media", check=False)
        adb("logcat", "-c", check=False)
        time.sleep(10)
    print("media database: still in trouble; going on, the checks will tell", flush=True)


def main():
    settle_media()
    adb("install", "app/build/outputs/apk/debug/app-debug.apk")
    adb("shell", "pm", "grant", PACKAGE, "android.permission.READ_EXTERNAL_STORAGE")
    # Viewer menus are keypad-only; use a tall screen so the entire menu is accessible.
    adb("shell", "wm", "size", "1080x1920")
    adb("shell", "wm", "density", "240")
    folder = "/sdcard/Pictures/ShomerE2E"
    phone = folder + "/" + IMAGE
    with tempfile.TemporaryDirectory() as directory:
        local = pathlib.Path(directory, IMAGE)
        local.write_bytes(png())
        adb("shell", "mkdir", "-p", folder)
        adb("push", str(local), phone)
    row = scan_fixture(phone, STORE, "_id:_display_name", IMAGE)
    ident = re.search(r"\b_id=(\d+)", row)
    if not ident:
        raise RuntimeError("The indexed fixture did not have an identifiable MediaStore row")
    uri = STORE + "/" + ident.group(1)

    adb("logcat", "-c")
    launch(PACKAGE + "/.BrowseActivity")
    try:
        until("Gallery home ready to open media", lambda: text_visible("Open"))
    except RuntimeError:
        print("all files Android lists:", adb("shell", "content", "query", "--uri", "content://media/external/file",
                                              "--projection", "_id:media_type:_data:is_pending", check=False)[-1500:])
        print("leave to read:", adb("shell", f"appops get {PACKAGE}; dumpsys package {PACKAGE} | grep -i storage", check=False)[-1500:])
        raise
    key("DPAD_CENTER")

    def viewing():
        dump = adb("shell", "dumpsys", "activity", "activities")
        return any("ResumedActivity" in line and PACKAGE + "/.ViewerActivity" in line
                   for line in dump.splitlines())
    until("gallery viewer launched", viewing)
    # Wait for decode before taking the menu snapshot (Zoom in exists only for a decoded image).
    time.sleep(1)
    choose("Details", require_picture=True)
    until("details identify the exact synthetic PNG",
          lambda: any(IMAGE in text(n) and "photo" in text(n) for n in ui().iter("node")))

    choose("Move to trash…")
    until("Android MediaProvider asks to move this item to trash",
          lambda: any(" to trash?" in text(n).lower() and "providers.media" in n.get("package", "")
                      for n in ui().iter("node")))
    # Cancel deliberately; verify the exact fixture and its viewer remain, not just any image.
    # The dialog shows in the window dump before it takes input focus, so a single early
    # BACK can be lost; press again until the viewer is back.
    for _ in range(4):
        time.sleep(1.5)
        key("BACK")
        try:
            until("returned to the same viewer after cancel", viewing, seconds=6)
            break
        except RuntimeError:
            pass
    else:
        deny = [n for n in ui().iter("node") if text(n).upper() == "DENY"
                and "providers.media" in n.get("package", "")]
        if deny:
            tap_node(deny[0])
    until("returned to the same viewer after cancel", viewing, seconds=20)
    remaining = adb("shell", "content", "query", "--uri", uri, "--projection", "_display_name")
    if IMAGE not in remaining or "regular file" not in adb("shell", "stat", "-c", "%F", phone):
        raise RuntimeError("Cancelling the system trash confirmation lost the fixture")
    check_crash(PACKAGE)
    print("PASS: indexed synthetic photo, decoded it via keypad, and cancelled Android trash approval.")


if __name__ == "__main__":
    OUT.mkdir(exist_ok=True)
    try:
        main()
    except Exception:
        try:
            (OUT / "logcat.txt").write_text(adb("logcat", "-d", check=False), encoding="utf-8")
        except (OSError, subprocess.TimeoutExpired):
            pass
        # Artifact storage can be full; also put a short summary in the job log.
        try:
            print("resumed:", [l.strip() for l in adb("shell", "dumpsys", "activity", "activities", check=False).splitlines()
                               if "ResumedActivity" in l][:3])
            for n in ui().iter("node"):
                if text(n) or n.get("content-desc"):
                    print("screen:", n.get("package"), n.get("resource-id", "").rsplit("/", 1)[-1],
                          repr(text(n)[:60]), repr(n.get("content-desc", "")[:40]))
            log = adb("logcat", "-d", "-v", "brief", "ActivityTaskManager:I", "AndroidRuntime:E", "*:S", check=False)
            print("\n".join(log.splitlines()[-40:]))
        except Exception as e:
            print("diagnostics failed:", e)
        raise
