"""The gallery on a screen like the Flip 2's (240x320, keys only, Android 11), with some 300 photos
and videos put there by someone else, as the camera and other apps do. Every check runs even when
one before it failed; the screenshots are in smoke-out/."""
import hashlib
import importlib.util
import io
import os
import pathlib
import re
import subprocess
import sys
import time
import traceback

from PIL import Image, ImageChops, ImageDraw, ImageOps

spec = importlib.util.spec_from_file_location("base", pathlib.Path(__file__).with_name("android-e2e.py"))
base = importlib.util.module_from_spec(spec)
spec.loader.exec_module(base)
adb, until, ui, key, text = base.adb, base.until, base.ui, base.key, base.text

OUT = base.OUT
PACKAGE = base.PACKAGE
CAMERA = "/sdcard/DCIM/Camera"
SHOTS = "/sdcard/Pictures/Screenshots"
DOWNLOAD = "/sdcard/Download"
CHAT = "/sdcard/WhatsApp Images"
MOVIES = "/sdcard/Movies"
CARD = re.compile(r"^(.*), (photo|video [\d:]+)(?:, (.*?))??(?:, (ticked|not ticked))?$")
failures = []


# ── Reading the screen ──────────────────────────────────────────────────────────────────────

def shot(name):
    raw = subprocess.run(["adb", "exec-out", "screencap", "-p"], check=True, timeout=45, stdout=subprocess.PIPE).stdout
    (OUT / f"{name}.png").write_bytes(raw)
    return Image.open(io.BytesIO(raw)).convert("RGB")


def differ(a, b):
    """Share of the picture that differs, leaving out the clock and the lines at the foot."""
    box = (0, 30, 240, 240)
    d = ImageChops.difference(a.crop(box), b.crop(box)).convert("L").point(lambda v: 255 if v > 24 else 0)
    return d.histogram()[255] / (d.width * d.height)


def texts():
    return [text(n) for n in ui().iter("node") if text(n)]


def shows(part, seconds=20):
    seen = []

    def there():
        seen[:] = texts()
        return next((t for t in seen if part.lower() in t.lower()), None)
    try:
        return until(f"text {part!r}", there, seconds)
    except RuntimeError as e:
        raise RuntimeError(f"{e}; on screen: {seen}") from None


def card():
    """(name, kind, section, ticked) of the selected card."""
    def read():
        for n in ui().iter("node"):
            m = CARD.match(n.get("content-desc", ""))
            if m:
                return m.groups()
        return None
    return until("a selected card", read, 25)


def choose(label):
    """Opens the menu when none shows, walks to the row and presses OK."""
    def rows():
        for n in ui().iter("node"):
            kids = [c for c in n if c.tag == "node"]
            if kids and all(text(c) for c in kids) and any(c.get("selected") == "true" for c in kids):
                return kids
        return None
    if not rows():
        key("MENU")
    for _ in range(12):
        kids = until("a menu", rows, 15)
        labels = [text(c) for c in kids]
        at = next(i for i, c in enumerate(kids) if c.get("selected") == "true")
        fits = [i for i, l in enumerate(labels) if l == label] or [i for i, l in enumerate(labels) if l.startswith(label)]
        assert len(fits) < 2, f"{label!r} fits several rows: {labels}"
        want = fits[0] if fits else None
        if want == at:
            key("DPAD_CENTER")
            return
        if want is None:
            key(*["DPAD_DOWN"] * max(1, len(kids) - at))
        else:
            key(*["DPAD_DOWN" if want > at else "DPAD_UP"] * abs(want - at))
    raise RuntimeError(f"No menu row {label!r}; last seen {labels}")


# ── Files ───────────────────────────────────────────────────────────────────────────────────

def ls(folder, hidden=False):
    out = adb("shell", f"ls -1 {'-A' if hidden else ''} '{folder}' 2>/dev/null", check=False)
    return [l.strip() for l in out.splitlines() if l.strip()]


def trashed():
    return [f for d in (CAMERA, SHOTS, DOWNLOAD, CHAT, MOVIES) for f in ls(d, hidden=True) if f.startswith(".trashed-")]


def pull(path):
    raw = subprocess.run(["adb", "exec-out", f"cat '{path}'"], check=True, timeout=45, stdout=subprocess.PIPE).stdout
    return raw


def size_shown(raw):
    return ImageOps.exif_transpose(Image.open(io.BytesIO(raw))).size


def where(name):
    return next(f"{d}/{name}" for d in (CAMERA, SHOTS, DOWNLOAD, CHAT, MOVIES) if name in ls(d))


BATCHES = [  # days ago, folder, name, how many
    (45, CAMERA, "IMG_A", 80), (12, CAMERA, "IMG_B", 80), (3, CAMERA, "IMG_C", 60),
    (3, SHOTS, "Screenshot_", 30), (1, DOWNLOAD, "DL_", 25), (1, CHAT, "WA_", 12), (0, CAMERA, "IMG_D", 13),
]


def prepare_fixtures(local):
    """Generate the exact original media fixture bytes once, without any device."""
    n = 0
    for days, folder, name, count in BATCHES:
        here = local / name
        here.mkdir(parents=True, exist_ok=True)
        for i in range(count):
            n += 1
            im = Image.new("RGB", (1200, 900), ((n * 47) % 200, (n * 83) % 200, (n * 29) % 200))
            d = ImageDraw.Draw(im)
            d.rectangle((0, 0, 400, 300), fill=(230, 40, 40))
            d.rectangle((800, 600, 1200, 900), fill=(240, 220, 40))
            d.line((0, 900, 1200, 0), fill=(255, 255, 255), width=12)
            im.save(here / f"{name}{i:03d}.jpg", quality=80)
    for i in range(2):
        clip = local / f"VID_{i}.mp4"
        subprocess.run(["ffmpeg", "-v", "error", "-y", "-f", "lavfi", "-i", f"testsrc=size=320x240:rate=15:duration={8 + 60 * i}",
                        "-pix_fmt", "yuv420p", "-threads", "2", str(clip)], check=True, timeout=240)


def fixtures():
    # CI shards use the same SHA-verified fixture bytes. Each fresh emulator
    # still sets the original relative dates and checks its own MediaStore.
    prepared = os.environ.get("GALLERY_FIXTURES_DIR")
    local = pathlib.Path(prepared) if prepared else OUT.parent / "fixtures"
    if not prepared:
        prepare_fixtures(local)
    adb("root", check=False)
    time.sleep(3)
    adb("wait-for-device")
    adb("shell", "settings", "put", "global", "auto_time", "0")
    now = int(time.time())
    for days, folder, name, count in BATCHES:
        here = local / name
        files = [here / f"{name}{i:03d}.jpg" for i in range(count)]
        assert all(file.is_file() for file in files), f"Incomplete fixture: {name}"
        adb("shell", "date", f"@{now - days * 86400}")
        adb("shell", f"mkdir -p '{folder}'")
        subprocess.run(["adb", "push", *map(str, files), folder], check=True, timeout=240,
                       stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT)
        if days == 1 and folder == CHAT:
            adb("shell", "mkdir", "-p", MOVIES)
            for i in range(2):
                clip = local / f"VID_{i}.mp4"
                assert clip.is_file(), f"Missing fixture: {clip}"
                adb("push", str(clip), MOVIES)
        subprocess.run(["adb", "shell", "content", "call", "--uri", "content://media", "--method", "scan_volume",
                        "--arg", "external_primary"], check=True, timeout=240, stdout=subprocess.DEVNULL)
    adb("shell", "date", f"@{int(time.time())}")
    rows = []
    for _ in range(4):
        rows = adb("shell", "content", "query", "--uri", "content://media/external/file", "--projection", "owner_package_name:date_added",
                   "--where", "'media_type in (1,3)'").splitlines()
        print("indexed", len(rows), "first", rows[:2])
        if len(rows) >= 300:
            break
        time.sleep(5)
        base.settle_media()  # scans once more too
    else:
        raise RuntimeError(f"Only {len(rows)} items were indexed")
    if any(PACKAGE in r for r in rows):
        raise RuntimeError("The gallery owns some of the test files")


# ── Checks ──────────────────────────────────────────────────────────────────────────────────

def allow_direct(on):
    """The ROM lets the gallery change photos without Android's prompt; other phones don't."""
    for op in ("WRITE_MEDIA_IMAGES", "WRITE_MEDIA_VIDEO"):
        adb("shell", "appops", "set", PACKAGE, op, "allow" if on else "default")


def fresh(keep=False):
    """Stops the gallery; unless [keep], it also forgets its settings, so a grouping chosen in one
    check doesn't change the next."""
    adb("shell", "am", "force-stop", PACKAGE)
    if not keep:
        adb("shell", f"rm -f /data/data/{PACKAGE}/shared_prefs/*.xml")


def home(keep=False):
    key("WAKEUP")
    fresh(keep)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.BrowseActivity")
    if not keep:
        shows("Folders")
        choose("All media")
    return card()


def go_section(label):
    for _ in range(12):
        if card()[2] == label:
            return
        key("3")
    raise RuntimeError(f"No section {label}")


def check(f):
    print(f"── {f.__name__}: {f.__doc__}", flush=True)
    t = time.monotonic()
    try:
        adb("logcat", "-c", check=False)
        adb("logcat", "-b", "crash", "-c", check=False)
        f()
        base.check_crash(PACKAGE)
        print(f"   PASS ({time.monotonic() - t:.0f} s)", flush=True)
    except Exception as e:
        failures.append(f"{f.__name__}: {e}")
        traceback.print_exc()
        try:
            shot(f"FAILED-{f.__name__}")
            (OUT / f"FAILED-{f.__name__}.log").write_text(adb("logcat", "-d", check=False), encoding="utf-8")
            (OUT / f"FAILED-{f.__name__}.xml").write_text((OUT / "window.xml").read_text(encoding="utf-8"), encoding="utf-8")
            # Android's question stays up when the app is stopped and would cover the next check.
            deny = next((n for n in ui().iter("node") if text(n).upper() == "DENY"), None)
            if deny is not None:
                base.tap_node(deny)
        except Exception as e2:
            print("diagnostics failed:", e2)


def grid_and_groups():
    "cards in sections; every grouping; remembered after a restart; memory with 300 items"
    home()
    time.sleep(3)
    shot("grid-1-type")
    seen = texts()
    for wanted in ("Menu", "Open"):
        assert wanted in seen, (wanted, seen)
    first = card()
    assert first[2] == "Pictures", first
    key("DPAD_RIGHT")
    second = card()
    assert second[0] != first[0], (first, second)
    key("DPAD_DOWN", "DPAD_LEFT")
    assert card()[0] not in (first[0], second[0])
    sections = ["Pictures"]
    for i in range(6):
        key("3")
        s = card()[2]
        if s != sections[-1]:
            sections.append(s)
            time.sleep(1.5)
            shot(f"grid-2-section-{len(sections)}-{s.split()[0]}")
    assert sections[:3] == ["Pictures", "Videos", "Screenshots"] and len(sections) == 5, sections
    assert {"Download", "WhatsApp Images"} <= set(sections), sections
    names = {}
    for group in ("day", "week", "month"):
        home(keep=True)
        key("STAR")
        shows(f"Grouped by {group}")
        time.sleep(1.5)
        shot(f"grid-3-{group}")
        names[group] = [card()[2]]
        for _ in range(5):
            key("3")
            s = card()[2]
            if s != names[group][-1]:
                names[group].append(s)
        shot(f"grid-3-{group}-end")
    print("   sections:", names)
    assert names["day"][:2] == ["Today", "Yesterday"] and len(names["day"]) == 5, names
    assert len(names["week"]) >= 3 and len(names["month"]) >= 2, names
    # Month was the last one chosen: a fresh start still has it.
    assert home(keep=True)[2] == names["month"][0]
    key("STAR")
    shows("Not grouped")
    assert card()[2] is None, card()
    shot("grid-4-none")
    choose("Group by")
    time.sleep(1)
    shot("grid-5-group-menu")
    choose("Type")
    assert card()[2] == "Pictures"
    key(*["9"] * 25)
    key(*["7"] * 25)
    key(*["DPAD_DOWN"] * 25)
    time.sleep(2)
    shot("grid-6-scrolled")
    mem = adb("shell", "dumpsys", "meminfo", PACKAGE)
    total = int(re.search(r"TOTAL(?: PSS)?:?\s+(\d+)", mem).group(1))
    print("   memory after scrolling through 300 items:", total // 1024, "MB")
    print("  ", *[l.strip() for l in adb("shell", "dumpsys", "gfxinfo", PACKAGE).splitlines() if "Janky" in l or "90th" in l][:2])
    assert total < 160 * 1024, total


def modern_chrome(name, look, *, settings=False, artwork=False):
    """Check real pixels, not only preference values; a screenshot is also retained for review."""
    roles = {
        "light": ((226, 236, 247), (241, 247, 253), (169, 203, 241), (27, 87, 176), (207, 223, 240)),
        "dark": ((11, 14, 19), (22, 27, 34), (30, 42, 60), (61, 139, 255), (16, 20, 26)),
    }
    background, surface, focus, accent, footer = roles[look]
    last = {}

    def pixels(im, rgb, tolerance=4):
        return sum(1 for r, g, b in im.getdata() if max(abs(r-rgb[0]), abs(g-rgb[1]), abs(b-rgb[2])) <= tolerance)

    def ready():
        im = shot(name)
        assert im.size == (240, 320), im.size
        page = im.crop((0, 0, 240, 290))
        foot = im.crop((0, 260, 240, 320))
        last.update(background=pixels(page, background), footer=pixels(foot, footer))
        if settings:
            # Focus fill and blue ring must both be visible on the actual
            # card, plus at least one unselected card's own surface.
            last.update(surface=pixels(page, surface), focus=pixels(page, focus), accent=pixels(page, accent, 18))
        if artwork:
            # The generated fixture has a large red patch and yellow patch.
            # Seeing these pixels confirms decoded thumbnail art, not just a
            # placeholder or a text-only assertion after a fixed delay.
            stage = im.crop((8, 40, 232, 250))
            last["art"] = sum(1 for r, g, b in stage.getdata()
                              if r > 180 and g < 100 and b < 95)
        ok = last["background"] > 150 and last["footer"] > 100
        if settings:
            ok = ok and last["surface"] > 100 and last["focus"] > 100 and last["accent"] > 5
        if artwork:
            ok = ok and last["art"] > 50
        return im if ok else None

    try:
        until(f"real {look} Shomer chrome ({name})", ready, 20)
    except RuntimeError as e:
        raise RuntimeError(f"{e}; observed {last}") from None


def modern_theme_and_selection():
    "physical grid navigation, decoded art, real light/dark Settings cards, font and exact selected photo retention"
    first = home()
    key("DPAD_RIGHT", "DPAD_DOWN")
    selected = card()
    assert selected[0] != first[0], (first, selected)
    # Official Actions menu -> Settings (not a test-only launch or direct
    # SharedPreferences write). The first five rows are Gallery settings.
    choose("Settings")
    shows("Settings")
    key(*["DPAD_DOWN"] * 5)
    shows("Theme: Follow system")
    key("DPAD_RIGHT")
    shows("Theme: Shomer Light")
    modern_chrome("modern-settings-light", "light", settings=True)
    key("BACK")
    assert card() == selected, (selected, card())
    modern_chrome("modern-grid-light", "light", artwork=True)
    assert card() == selected, "thumbnail arrival moved the selection in Shomer Light"

    # Real D-pad selection remains correct after the artwork-only rebind.
    key("DPAD_RIGHT")
    neighbor = card()
    assert neighbor[0] != selected[0], (neighbor, selected)
    key("DPAD_LEFT")
    assert card() == selected, (selected, card())
    choose("Settings")
    shows("Settings")
    key(*["DPAD_DOWN"] * 5)
    key("DPAD_RIGHT")
    shows("Theme: Shomer Dark")
    modern_chrome("modern-settings-dark", "dark", settings=True)

    # Font change recreates Settings. The next physical Right must still act
    # on Font, rather than silently changing the first Group by row.
    key("DPAD_DOWN")
    shows("Font: proportional")
    key("DPAD_RIGHT")
    shows("Font: monospace")
    modern_chrome("modern-settings-mono", "dark", settings=True)
    key("DPAD_RIGHT")
    shows("Font: proportional")
    modern_chrome("modern-settings-proportional", "dark", settings=True)
    key("BACK")
    assert card() == selected, (selected, card())
    modern_chrome("modern-grid-dark", "dark", artwork=True)
    assert card() == selected, "thumbnail arrival moved the selection in Shomer Dark"

    # Dark and proportional persist after process restart, and the grid can
    # load a distant page's artwork without moving its newly selected card.
    home(keep=True)
    key("9", "9", "DPAD_RIGHT")
    distant = card()
    modern_chrome("modern-dark-later-page", "dark", artwork=True)
    assert card() == distant, "asynchronous thumbnail refresh moved the distant selection"


def help_page():
    "the Shortcuts page opens from the menu"
    home()
    key("MENU")
    time.sleep(1)
    shot("menu-1-card")
    choose("Shortcuts")
    shows("Shortcuts")
    shot("shortcuts-1")
    wanted = {"Group by type, day, week, month, none.", "Select several.", "Tick or untick. Hold OK: menu.", "Zoom in / out.",
              "Bigger / smaller box.", "Save a copy.", "Cancel."}
    for page in range(2, 50):
        wanted -= set(texts())
        if not wanted:
            break
        key("DPAD_DOWN")
        time.sleep(.5)
        if page in (5, 12):
            shot(f"shortcuts-{page}")
    assert not wanted, wanted


def viewer():
    "zoom, pan, fit, next and previous, details, turn"
    home()
    name = card()[0]
    key("DPAD_CENTER")
    shows("1 of ")
    time.sleep(2)
    whole = shot("viewer-1")
    key("3")
    time.sleep(1)
    near = shot("viewer-2-zoomed")
    key("3", "3")
    time.sleep(3)
    nearer = shot("viewer-3-closer")
    key("DPAD_RIGHT", "DPAD_DOWN")
    time.sleep(1)
    moved = shot("viewer-4-panned")
    key("2")
    time.sleep(1)
    again = shot("viewer-5-fit")
    print("   zoom", differ(whole, near), differ(near, nearer), "pan", differ(nearer, moved), "fit", differ(whole, again))
    assert differ(whole, near) > .02 and differ(nearer, moved) > .02 and differ(whole, again) < .02
    key("DPAD_RIGHT")
    shows("2 of ")
    key("4")
    shows("1 of ")
    key("POUND")
    shows(name)
    shot("viewer-6-details")
    key("POUND")
    path = where(name)
    assert size_shown(pull(path)) == (1200, 900)
    key("9")
    until("the photo turned in its file", lambda: size_shown(pull(path)) == (900, 1200), 20)
    time.sleep(2)
    turned = shot("viewer-7-turned")
    assert differ(whole, turned) > .02
    key("7")
    until("the photo turned back", lambda: size_shown(pull(path)) == (1200, 900), 20)
    key("MENU")
    time.sleep(1)
    shot("viewer-8-menu")
    key("BACK", "BACK")
    assert card()[0] == name


def crop_from(folder_section, tag):
    home()
    if folder_section != "Pictures":
        go_section(folder_section)
    name = card()[0]
    path = where(name)
    folder = path.rsplit("/", 1)[0]
    before = hashlib.sha256(pull(path)).hexdigest()
    had = set(ls(folder)) | set(ls("/sdcard/Pictures"))
    key("8")
    shows("Arrows: move")
    time.sleep(1)
    a = shot(f"crop-{tag}-1-box")
    key("1", "1", "1", "DPAD_RIGHT", "DPAD_RIGHT")
    time.sleep(1)
    b = shot(f"crop-{tag}-2-smaller-moved")
    key("DPAD_CENTER", "DPAD_LEFT", "DPAD_LEFT")
    shows("Arrows: size")
    c = shot(f"crop-{tag}-3-size-mode")
    print("   the box moved:", differ(a, b), differ(b, c))
    assert differ(a, b) > .01 and differ(b, c) > .003
    key("POUND")
    said = shows("Saved a copy")
    shot(f"crop-{tag}-4-saved")
    print("  ", said)
    new = (set(ls(folder)) | set(ls("/sdcard/Pictures"))) - had
    assert len(new) == 1, new
    copy = new.pop()
    size = size_shown(pull(f"{folder}/{copy}" if copy in ls(folder) else f"/sdcard/Pictures/{copy}"))
    print("  ", name, "->", copy, size)
    assert size[0] < 1200 and size[1] < 900, size
    assert hashlib.sha256(pull(path)).hexdigest() == before, "the original changed"
    until("the copy is selected", lambda: card()[0] == copy, 20)


def crop_on_the_rom():
    "crop with the keys and save a copy; the original stays the same"
    crop_from("Pictures", "rom")


def crop_download_plain():
    "the same for a downloaded photo on a phone where Android guards the files"
    allow_direct(False)
    try:
        crop_from("Download", "plain")
    finally:
        allow_direct(True)


def edit_and_replace():
    "turn and flip, square crop, replace the original after a question; leaving asks"
    home()
    go_section("Screenshots")
    name = card()[0]
    path = where(name)
    choose("Edit")
    shows("turn")
    time.sleep(1)
    a = shot("edit-1")
    key("9")
    time.sleep(1)
    b = shot("edit-2-turned")
    key("STAR")
    time.sleep(1)
    c = shot("edit-3-flipped")
    assert differ(a, b) > .02 and differ(b, c) > .02
    key("5")
    time.sleep(1)
    shot("edit-4-square")
    key("BACK")
    shows("Leave without saving?")
    shot("edit-5-leave-question")
    choose("Stay")
    key("MENU")
    time.sleep(1)
    shot("edit-6-menu")
    choose("Replace the original")
    shows("Replace the original photo?")
    choose("Replace")
    shows("Replaced the original")
    w, h = size_shown(pull(path))
    print("  ", name, "is now", w, h)
    assert w == h, (w, h)


def select_share():
    "tick several, share them to another app that can read them all"
    home()
    go_section("WhatsApp Images")
    key("POUND")
    shows("1 selected")
    key("DPAD_RIGHT", "DPAD_CENTER")
    shows("2 selected")
    assert card()[3] == "ticked"
    shot("select-1-two")
    key("4")
    shows("12 selected")
    shot("select-2-section")
    key("4")
    shows("Select")
    key("DPAD_CENTER", "DPAD_LEFT", "DPAD_CENTER", "DPAD_DOWN", "DPAD_CENTER")
    shows("3 selected")
    key("MENU")
    time.sleep(1)
    shot("select-3-menu")
    key("BACK")
    time.sleep(.5)
    key("5")
    until("the share list", lambda: "ChooserActivity" in adb("shell", "dumpsys activity activities | grep -i resumed"), 20)
    time.sleep(3)
    shot("select-4-share")

    def shared():
        # Android's own list: found by looking, scrolling it up while the row isn't in sight.
        line = said_by_probe("shared")
        if line:
            return line
        node = next((n for n in ui().iter("node") if text(n) == "Probe"), None)
        if node is None or int(re.findall(r"\d+", node.get("bounds"))[3]) > 318:
            adb("shell", "input", "swipe", "120", "290", "120", "130", "300")
        else:
            base.tap_node(node)
        time.sleep(1.5)
        return None
    line = until("the shared files arrive", shared, 60)
    assert "count 3 readable 3" in line, line
    key("BACK")


def said_by_probe(part):
    lines = [l for l in adb("logcat", "-d", "-s", "PROBE:I").splitlines() if part in l]
    if lines:
        print("  ", lines[-1].split("PROBE", 1)[1])
    return lines[-1] if lines else None


def select_trash_restore():
    "trash with a question showing the count, cancel, trash, restore, delete for good"
    n0 = len(trashed())
    home()
    go_section("Download")
    key("POUND", "DPAD_RIGHT", "DPAD_CENTER", "DPAD_RIGHT", "DPAD_CENTER")
    shows("3 selected")
    key("0")
    shows("Move these 3 photos to the trash?")
    shot("trash-1-question")
    choose("Cancel")
    time.sleep(2)
    assert len(trashed()) == n0
    shows("3 selected")
    key("0")
    shows("Move these 3 photos to the trash?")
    choose("Move to trash")
    shows("Moved 3 to the trash")
    shot("trash-2-done")
    assert len(trashed()) == n0 + 3, trashed()
    key("2")
    open_trash()
    shows("Trash")
    time.sleep(2)
    shot("trash-3-trash")
    choose("Restore")
    shows("Restored")
    until("one is back", lambda: len(trashed()) == n0 + 2, 15)
    key("6")
    shows("2 selected") if n0 == 0 else None
    key("0")
    shows("for good?")
    shot("trash-4-for-good")
    choose("Delete")
    shows("Deleted")
    until("gone for good", lambda: not trashed(), 15)


def open_trash():
    shows("Folders")
    time.sleep(1.5)
    shot("folders")
    # The trash is the last row, and the selection stops there.
    key(*["DPAD_DOWN"] * 12)
    key("DPAD_CENTER")


def answer_android(label):
    """Presses a button of Android's own question with the keys, as on the phone."""
    for _ in range(8):
        focused = next((text(n).upper() for n in ui().iter("node") if n.get("focused") == "true"), None)
        if focused == label:
            key("DPAD_CENTER")
            return
        key("DPAD_LEFT" if label == "DENY" else "DPAD_RIGHT")
        time.sleep(.5)
    raise RuntimeError(f"The keys can't reach {label}; focus on {focused!r}")


def trash_android_prompt():
    "where Android guards the files, its own question names the count and a no changes nothing"
    allow_direct(False)
    try:
        n0 = len(trashed())
        home()
        go_section("Download")
        key("POUND", "DPAD_RIGHT", "DPAD_CENTER")
        shows("2 selected")
        key("0")
        shows("trash?")
        time.sleep(1.5)
        shot("prompt-1")
        # Back doesn't close this window of Android's: it wants Deny or Allow.
        answer_android("DENY")
        shows("Nothing changed")
        assert len(trashed()) == n0
        key("0")
        shows("trash?")
        time.sleep(1.5)
        answer_android("ALLOW")
        shows("Moved 2 to the trash")
        assert len(trashed()) == n0 + 2
    finally:
        allow_direct(True)


def copy_and_move():
    "copy and move several to another folder"
    home()
    go_section("WhatsApp Images")
    key("POUND", "DPAD_RIGHT", "DPAD_CENTER")
    shows("2 selected")
    n = len(ls(CAMERA))
    m = len(ls(CHAT))
    choose("Copy 2 to…")
    shows("Copy 2 to which folder?")
    shot("copy-1-folders")
    choose("DCIM/Camera")
    shows("Copied 2")
    assert len(ls(CAMERA)) == n + 2 and len(ls(CHAT)) == m
    home()
    go_section("WhatsApp Images")
    key("POUND", "DPAD_RIGHT", "DPAD_CENTER")
    choose("Move 2 to…")
    shows("Move 2 to which folder?")
    choose("DCIM/Camera")
    said = shows("Moved 2")
    assert "trash" not in said, said
    shot("move-1-done")
    assert len(ls(CAMERA)) == n + 4 and len(ls(CHAT)) == m - 2


def select_all():
    "select all counts everything; Back stops selecting without leaving"
    home()
    key("6")
    got = shows("selected")
    count = int(got.split()[0])
    print("  ", got)
    assert count > 280, got
    shot("select-5-all")
    key("BACK")
    until("no more ticks", lambda: card()[3] is None, 15)


def video():
    "a video plays, pauses and says why it can't be cropped"
    home()
    go_section("Videos")
    assert card()[1].startswith("video"), card()
    key("DPAD_RIGHT")  # the longer one, which doesn't end during the check
    assert card()[1] == "video 1:08", card()
    key("DPAD_CENTER")
    time.sleep(4)
    # By its pictures: Android can't list a screen's texts while the time on it runs.
    a = shot("video-1")
    time.sleep(3)
    b = shot("video-1-later")
    print("   the picture runs:", differ(a, b))
    assert differ(a, b) > .001
    key("DPAD_CENTER")
    until("the video pauses", lambda: "Play" in texts(), 30)
    key("8")
    shows("Videos can't be")
    shot("video-2-no-crop")


def ask(what, uri=None):
    extra = ["--es", "uri", uri] if uri else []
    adb("shell", "am", "force-stop", "dev.shomer.probe")
    fresh()
    adb("logcat", "-c", check=False)
    adb("shell", "am", "start", "-W", "-n", "dev.shomer.probe/.Probe", "--es", "ask", what, *extra)
    line = until("the probe asked", lambda: said_by_probe("gallery answers"), 15)
    assert "true" in line, line


def picking():
    "another app picks one photo, several, or a video, and can read them"
    for what in ("get", "pick", "pick-typed"):
        ask(what)
        shows("Choose one")
        assert card()[1] == "photo"
        if what == "get":
            time.sleep(1.5)
            shot("pick-1-one")
        key("DPAD_RIGHT", "DPAD_CENTER")
        line = until("the photo arrives", lambda: said_by_probe("picked"), 20)
        assert "code -1 data true count 1 readable 1 types image/jpeg" in line, line
    ask("pick-video")
    shows("Choose one")
    assert card()[1].startswith("video"), card()
    key("DPAD_CENTER")
    line = until("the video arrives", lambda: said_by_probe("picked"), 20)
    assert "count 1 readable 1 types video/mp4" in line, line
    ask("get-many")
    shows("Select")
    key("DPAD_CENTER", "DPAD_RIGHT", "DPAD_CENTER", "DPAD_RIGHT", "DPAD_CENTER")
    shows("3 selected")
    shows("Done")
    shot("pick-2-several")
    key("SOFT_LEFT")
    line = until("the photos arrive", lambda: said_by_probe("picked"), 20)
    assert "code -1 data true count 3 readable 3" in line, line
    ask("get-any")
    shows("Choose one")
    key("BACK")
    line = until("cancelling says so", lambda: said_by_probe("picked"), 20)
    assert "code 0" in line, line


def viewing():
    "another app hands over a photo to view"
    row = adb("shell", "content", "query", "--uri", base.STORE, "--projection", "_id:_display_name").splitlines()
    ident = re.search(r"_id=(\d+)", next(r for r in row if "IMG_A" in r)).group(1)
    # Started by the shell, which may read it and so may pass that on.
    adb("shell", "am", "force-stop", PACKAGE)
    adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW", "-d", f"{base.STORE}/{ident}", "-t", "image/jpeg",
        "--grant-read-uri-permission", "-p", PACKAGE)
    until("the viewer", lambda: "Back" in texts(), 20)
    time.sleep(2)
    a = shot("view-1")
    key("3")
    time.sleep(1)
    assert differ(a, shot("view-2-zoomed")) > .02
    key("8")
    shows("opened from another app")


def folder_cards():
    """Default 9-density, true original sections, two-way keypad pages, folder/viewer return and saved all-media preference."""
    def selected():
        return next((n.get("content-desc") for n in ui().iter("node")
                     if n.get("selected") == "true" and n.get("content-desc","").startswith("Folder card:")), None)
    fresh()
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.BrowseActivity")
    first = until("default folder selection", selected, 30)
    assert "Pictures," in first and "3 columns, page 1 of 1" in first, first
    shot("folders-default-9")
    nodes = [n.get("content-desc","") for n in ui().iter("node") if n.get("content-desc","").startswith("Folder card:")]
    assert len(nodes) == 5 and all(any(name in n for n in nodes) for name in ("Pictures,","Videos,","Screenshots,","Download,","WhatsApp Images,")), nodes
    key("DPAD_RIGHT")
    video_card = until("Videos selected", lambda: selected() if "Videos," in (selected() or "") else None, 15)
    key("DPAD_CENTER")
    assert card()[1].startswith("video"), card()
    stack = adb("shell", "dumpsys", "activity", "activities")
    assert any("ResumedActivity" in line and ".CategoryActivity" in line for line in stack.splitlines()), stack
    chosen_video = card()
    key("DPAD_CENTER")
    until("actual video viewer", lambda: any("ResumedActivity" in line and ".ViewerActivity" in line
             for line in adb("shell","dumpsys","activity","activities").splitlines()), 15)
    shows(" / ")
    until("video Play/Pause control", lambda: any(t in ("Play", "Pause") for t in texts()), 15)
    key("BACK")
    assert card() == chosen_video, (card(), chosen_video)
    # The scoped viewer and root must each have just one stack entry.
    stack = adb("shell","dumpsys","activity","activities")
    assert len([line for line in stack.splitlines() if "Hist #" in line and ".BrowseActivity" in line]) == 1, stack
    key("BACK")
    until("return to exact category", lambda: selected() == video_card, 15)
    key("DPAD_DOWN")
    until("spatial down", lambda: selected() == nodes[4], 15)
    key("DPAD_UP")
    until("spatial up", lambda: selected() == video_card, 15)
    choose("Settings")
    shows("Gallery view: Folders")
    key("DPAD_DOWN","DPAD_DOWN")
    shows("Folder cards: 9 per screen")
    key("DPAD_LEFT")
    shows("Folder cards: 4 per screen")
    key("BACK")
    assert "2 columns, page 1 of 2" in until("four-card view", selected, 15)
    shot("folders-4-page1")
    key("9")
    assert "2 columns, page 2 of 2" in until("next page", selected, 15)
    shot("folders-4-page2")
    key("7")
    assert "page 1 of 2" in until("previous page", selected, 15)
    choose("All media")
    assert card()[1] == "photo"
    fresh(keep=True)
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.BrowseActivity")
    assert card()[1] == "photo"
    choose("Folder cards")
    assert "2 columns" in until("return to folders", selected, 15)
    # Use only this isolated emulator's synthetic fixtures to test real
    # category counts changing while the gallery is open.
    choose("Settings")
    key("DPAD_DOWN","DPAD_DOWN")
    key("DPAD_RIGHT")
    shows("Folder cards: 9 per screen")
    key("BACK")
    for i in range(5):
        dest = f"/sdcard/Pictures/G9CardFixture{i}"
        adb("shell", "mkdir", "-p", dest)
        adb("shell", "cp", CAMERA + "/IMG_A000.jpg", dest + "/synthetic.jpg")
        if i in (3, 4):
            adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
            expected = "page 1 of 1" if i == 3 else "page 1 of 2"
            until(f"added {i+1} categories", lambda: any(
                n.get("content-desc","").startswith("Folder card:") and expected in n.get("content-desc","")
                for n in ui().iter("node")) and len([n for n in ui().iter("node") if n.get("content-desc","").startswith("Folder card:")]) == 9, 45)
    shot("folders-ten-page1")
    key("9")
    assert "page 2 of 2" in until("tenth category selected", selected, 15)
    shot("folders-ten-page2")
    key("7")
    assert "page 1 of 2" in until("tenth category return", selected, 15)
    # Reduce to four original categories by removing only generated files.
    for i in range(5):
        adb("shell", "rm", "-f", f"/sdcard/Pictures/G9CardFixture{i}/synthetic.jpg")
    adb("shell", f"rm -f '{CHAT}'/WA_*.jpg")
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
    until("four categories automatically enlarge", lambda: "2 columns, page 1 of 1" in (selected() or ""), 45)
    shot("folders-adaptive-4")
    # API 30 has rotation settings, rather than the newer wm user-rotation command.
    # Run this after all primary 4/9 and paging assertions.
    before_rotation = selected()
    adb("shell", "settings", "put", "system", "accelerometer_rotation", "0")
    try:
        adb("shell", "settings", "put", "system", "user_rotation", "1")
        until("landscape recreation", lambda: ui().get("rotation") == "1", 20)
        until("category selection survives rotation", lambda: selected() == before_rotation, 20)
    finally:
        adb("shell", "settings", "put", "system", "user_rotation", "0")
    until("portrait recreation", lambda: ui().get("rotation") == "0", 20)
    until("category selection survives return to portrait", lambda: selected() == before_rotation, 20)

    # Separate test-only fixture media, never app-owned or personal files.
    for folder, pattern in ((CAMERA, "IMG_*.jpg"), (SHOTS, "Screenshot_*.jpg"), (DOWNLOAD, "DL_*.jpg")):
        adb("shell", f"rm -f '{folder}'/{pattern}")
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
    until("one category", lambda: "Videos, 2 items, 2 columns, page 1 of 1" in (selected() or "") and
          len([n for n in ui().iter("node") if n.get("content-desc","").startswith("Folder card:")]) == 1, 45)
    shot("folders-adaptive-1")
    adb("shell", f"rm -f '{MOVIES}'/VID_*.mp4")
    adb("shell", "content", "call", "--uri", "content://media", "--method", "scan_volume", "--arg", "external_primary")
    shows("No photos or videos here", seconds=45)
    assert selected() is None
    shot("folders-empty")



CHECKS = (folder_cards, grid_and_groups, modern_theme_and_selection, help_page, viewer, crop_on_the_rom,
          crop_download_plain, edit_and_replace, select_share, select_trash_restore, trash_android_prompt,
          copy_and_move, select_all, video, picking, viewing)


def main():
    OUT.mkdir(exist_ok=True)
    base.settle_media()
    adb("install", "-r", "app/build/outputs/apk/debug/app-debug.apk")
    adb("install", "-r", sys.argv[1])
    adb("shell", "pm", "grant", PACKAGE, "android.permission.READ_EXTERNAL_STORAGE")
    adb("shell", "rm", "-rf", "/sdcard/Pictures/ShomerE2E")
    adb("shell", "wm", "size", "240x320")
    adb("shell", "wm", "density", "120")
    fixtures()
    allow_direct(True)
    selected = sys.argv[2].split(",") if len(sys.argv) > 2 else [f.__name__ for f in CHECKS]
    assert selected and len(selected) == len(set(selected)) and set(selected) <= {f.__name__ for f in CHECKS}, selected
    for f in CHECKS:
        if f.__name__ in selected:
            check(f)
    if failures:
        print(f"\n{len(failures)} FAILED:", *failures, sep="\n  ")
        sys.exit(1)
    print("\nALL PASSED")


if __name__ == "__main__":
    if len(sys.argv) == 3 and sys.argv[1] == "--prepare-fixtures":
        prepare_fixtures(pathlib.Path(sys.argv[2]))
    else:
        main()
