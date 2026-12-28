# Shomer Gallery

The photo and video gallery of the Shomer ROM for the TCL Flip 2 (4058G,
Android 11, 240x320 screen, D-pad and soft keys, no touch screen).

Package name: `com.shomer.gallery`

It is a modified version of [G9](https://github.com/NineTailsFlip/g9) by
NineTailsFlip, which uses the look and keys of Timo Furrer's
[Nine suite](https://git.sr.ht/~timofurrer/nine).

**Appearance.** G9 uses Shomer's Modern 1 slate/blue palette in both dark and light looks, rounded
cards with a strong keypad focus outline, and the standard proportional Android font by default.
The optional monospace and Follow system / Shomer Light / Shomer Dark choices remain in Settings;
saved explicit font choices stay intact. Photos and videos retain a black viewing stage.

## What it does

- Home shows up to the newest 5,000 photos and videos Android lets it see as cards,
  three across, under headings. Group them by type (pictures, videos, screenshots, other
  folders), day, week, month, or not at all; the choice is kept. Videos show their length.
- Folders, most recently added-to first, and the trash.
- Full screen: photos zoom and pan; videos play, pause and seek; GIFs and
  animated WebP play; details (name, date, size, folder, path); slideshow.
- Select several, a whole section or everything, to share, copy, move, trash or delete
  them. The question before trashing says how many.
- Crop with a box moved and sized by the keys, turn and flip; save as a copy or, after a
  question, over the original. Also
  rename, copy to / move to a folder, set as wallpaper (opens the phone's Settings, for the lock or the outer screen).
- Android 11 and later: items go to Android's trash and can be restored.
  Android 10 has no trash, so delete is for good after a confirm.
- Opens photos and videos other apps hand over, lets other apps pick one or several
  (`GET_CONTENT`, `PICK`), and registers as the phone's gallery.
- A light and a dark look; it follows the phone's setting unless one is picked in Settings.
- No Internet permission and no update checker.

## Keys

| Key | What it does |
|---|---|
| Left / right soft key | Menu / Back; what they do is written at the foot of every screen |
| Cards | OK open · hold OK or # select · 1 3 section · 7 9 page · * grouping · 8 crop · 5 share · 0 trash · 2 folders · 4 tick the section · 6 tick all |
| Full screen | 1 2 3 zoom out, fit, in · D-pad next or pan · 4 6 previous, next · 7 9 turn · 8 crop · 5 share · 0 trash · # details · * slideshow |
| Crop and edit | D-pad move or size the box · OK switch between the two · 1 3 smaller, bigger · 2 8 taller, shorter · 4 6 narrower, wider · 5 shape · 7 9 turn · * flip · 0 crop on or off · # save a copy · Back cancel |

The same list is in the app: Menu, Shortcuts.

## ROM prerequisites

Gallery is a regular app (`com.shomer.gallery`, Android 10 or later). It does not
need a platform signature, `privapp-permissions` XML, Shomer service, or vendor API.
On Android 11 grant the usual storage/media permission and keep MediaStore and the
system trash confirmation available. On Android 13 and later, grant Photos and
Videos as appropriate; Android may allow access only to selected items.
The launcher is `com.shomer.gallery.BrowseActivity`. Android's regular gallery and
`content://` intent resolution is enough for integration.

## Build

Requirements: JDK 17+, Android SDK (compileSdk 36).

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`.

[Emulator E2E](https://github.com/Shomer-TCL/G9/actions/workflows/android-e2e.yml)
runs manually or when its workflow file changes on main. It builds a debug APK, indexes a generated PNG, opens and decodes it using keypad input, then cancels Android’s trash confirmation and verifies the file remains.
`scripts/flip2-e2e.py` then goes through the cards, zoom, crop, selecting, sharing, trash and picking
by keys on a 240x320 screen with some 300 photos and videos the app does not own, and keeps screenshots.
The workflow needs no release key, does not publish an APK, and does not replace
physical Flip 2 testing.

Signing and release publishing are manual.

`:app:assembleRelease` writes `app/build/outputs/apk/release/app-release.apk`.
R8 minification and resource shrinking are both disabled. The build uses the
key in `app/keystore.properties` when present and otherwise uses a debug key
for local testing only. Before distributing a release, use the intended
release key and verify the APK with `apksigner verify --print-certs`, checking
the signing certificate against the previous release. Test opening shared
photos and videos on a device, including files whose access has been revoked.

## Project structure

| Path | What's there |
|---|---|
| `app/` | The gallery (`com.shomer.gallery`) |
| `nine-core/core/` | The Nine suite's UI core (`life.furrer.nine.core`), copied from [nine-core](https://github.com/NineTailsFlip/nine-core) with Shomer changes (light look, soft keys, menu without numbers) |
| `nine-core/kit/` | The MediaStore gallery kit (`dev.g9.kit`) from nine-core, with Android 10 storage support added |

## Credits

- [G9](https://github.com/NineTailsFlip/g9) and [nine-core](https://github.com/NineTailsFlip/nine-core), NineTailsFlip (Mark Zelinski)
- [Nine suite](https://git.sr.ht/~timofurrer/nine), Timo Furrer (`nine-core/core/`)

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). `nine-core/core/` comes from the
Nine suite, which is GPL-3.0. See also [NOTICE](NOTICE).
