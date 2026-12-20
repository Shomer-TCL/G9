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

## Build

Requirements: JDK 17+, Android SDK (compileSdk 36).

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. The optional
GitHub Actions **Android checks** workflow runs the same checks on manual
dispatch; it has read-only repository access and does not sign or publish releases.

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
