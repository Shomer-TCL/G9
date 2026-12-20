# Shomer Gallery

The photo and video gallery of the Shomer ROM for the TCL Flip 2 (4058G,
Android 11, 240x320 screen, D-pad and soft keys, no touch screen).

Package name: `com.shomer.gallery`

It is a modified version of [G9](https://github.com/NineTailsFlip/g9) by
NineTailsFlip, which uses the look and keys of Timo Furrer's
[Nine suite](https://git.sr.ht/~timofurrer/nine).

## What it does

- Home shows up to the newest 5,000 photos and videos Android lets G9 see,
  grouped by day. Each row shows a thumbnail, the time, the folder, size and
  dimensions. The list updates as media changes. Use Folders to browse a
  particular folder.
- Folders, most recently added-to first, and the trash.
- Full screen: photos zoom and pan; videos play, pause and seek; GIFs and
  animated WebP play; details (name, date, size, folder, path); slideshow.
- Mark items (or a whole day) to share, copy, move, trash or delete them.
- Rotate, edit (crop, make square, flip; save as a copy or over the original),
  rename, copy to / move to a folder, set as wallpaper (home, lock or both).
- Android 11 and later: items go to Android's trash and can be restored.
  Android 10 has no trash, so delete is for good after a confirm.
- Opens photos and videos other apps hand over, and registers as the phone's
  gallery.
- Light look by default (dark look in Settings).
- No Internet permission and no update checker.

## Keys

| Key | What it does |
|---|---|
| D-pad | Move in lists; in full screen, previous / next item, or pan when zoomed |
| OK | Open / choose |
| Left soft key (or Menu) | The menu for the current screen: every action is there |
| Right soft key (or Back) | Back |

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
