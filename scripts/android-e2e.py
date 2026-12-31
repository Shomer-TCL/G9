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


def scan_fixture(uri, projection, needle):
    """A pushed file can be listed while Android still marks it as being written (is_pending=1),
    which no other app is shown (run 51522596532); a scan of the storage ends that."""
    def media():
        adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
        response = adb("shell", "content", "query", "--uri", uri, "--projection", projection + ":is_pending")
        return next((line for line in response.splitlines() if needle in line and "is_pending=0" in line), None)
    return until("synthetic item indexed by MediaStore and finished", media)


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


def media_trouble():
    """None when Android can write to the storage, scan both its media databases and list them."""
    try:
        said = adb("shell", "mkdir -p /sdcard/Download && touch /sdcard/Download/shomer-e2e.txt && rm /sdcard/Download/shomer-e2e.txt && echo wrote", check=False)
        if "wrote" not in said:
            return "storage: " + said.strip()[:200]
        for volume in ("internal", "external_primary"):
            said = adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", volume, check=False)
            if "Exception" in said or "Error" in said:
                return f"scan of {volume}: " + said.strip()[:200]
        for volume in ("internal", "external"):
            said = adb("shell", "content", "query", "--uri", f"content://media/{volume}/file", "--projection", "_id", check=False)
            if "Exception" in said or "Error" in said or not ("Row:" in said or "No result found" in said):
                return f"list of {volume}: " + said.strip()[:200]
    except subprocess.TimeoutExpired as e:
        return f"no answer in {e.timeout} s"
    return None


def settle_media():
    """On this emulator's first start two parts of Android's media provider sometimes create the
    same database at once; one crashes (MediaUpgradeReceiver, NullPointerException) and leaves it
    locked for as long as that process lives (run 51528577774). Retrying can't help then: the
    process has to start again, and if that isn't enough the phone does."""
    for attempt, cure in enumerate((None, "process", "process", "phone", "phone")):
        if cure == "process":
            adb("shell", "su 0 kill -9 $(pidof com.android.providers.media.module)", check=False)
            time.sleep(5)
        elif cure == "phone":
            adb("reboot")
            time.sleep(10)
            subprocess.run(["adb", "wait-for-device"], check=True, timeout=180)
            until("started again", lambda: adb("shell", "getprop", "sys.boot_completed", check=False).strip() == "1", 180)
            time.sleep(15)
        # Time for the storage to come back; a lock of this kind never passes by itself.
        deadline = time.monotonic() + (15 if cure is None else 60)
        while True:
            trouble = media_trouble()
            if trouble is None:
                print(f"media database: works (restarted: {cure or 'nothing'}, try {attempt + 1})", flush=True)
                return
            if time.monotonic() > deadline:
                break
            time.sleep(3)
        print(f"media database: trouble after restarting {cure or 'nothing'}: {trouble}", flush=True)
    raise RuntimeError(f"Android's media database never worked, so the gallery can't be checked: {trouble}")


def main():
    time.sleep(10)  # its first start is still busy just after boot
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
    row = scan_fixture(STORE, "_id:_display_name", IMAGE)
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
    key("DPAD_CENTER")  # default category -> old media grid
    until("category member ready", lambda: any(", photo" in n.get("content-desc", "") for n in ui().iter("node")))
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
