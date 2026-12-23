package com.shomer.gallery

import android.app.Application
import life.furrer.nine.core.KeyHelp
import life.furrer.nine.core.Nine
import life.furrer.nine.core.NineApp
import life.furrer.nine.core.NineSurface

class G9Application : Application() {
    override fun onCreate() {
        super.onCreate()
        // TCL's soft-key strip (MenuBar) is kept out of every window: built for that phone only.
        TclMenuBar.install(this)
        Nine.init(g9App)
        // This copy leaves out nine-core's update module (it needs internet), so no setup
        // choices are adopted from it and updates are installed by hand.
    }
}

private val g9App = NineApp(
    id = "g9",
    name = "G9",
    tagline = "Gallery on 9 keys",
    settingsActivity = SettingsActivity::class.java,
    websiteUrl = "https://github.com/Shomer-TCL/G9",
    sourceUrl = "https://github.com/Shomer-TCL/G9",
    trackerUrl = "https://github.com/Shomer-TCL/G9/issues",
    surfaces = listOf(
        NineSurface(
            id = "",
            name = "G9",
            introText = """
                G9 ("Gallery on 9 keys") shows the photos and videos on a keypad phone with no
                touchscreen: one column on a light background (a dark look is in
                Settings), one menu, and a hint bar at the bottom. This
                build (Shomer build) runs on Android 10 and up and has no number-key shortcuts.

                Only three things need keys: the D-pad moves (Left and Right jump a whole
                day in a list), OK opens, and the right soft key (or Back) goes back. Everything else is in the menu under the left soft key:
                marking, share, trash or delete, folders, rotate, edit (crop and flip), set as
                wallpaper, rename, copy, move, slideshow, zoom and settings.

                Home shows up to the newest 5,000 photos and videos Android lets G9 see,
                grouped by day. Use Folders to browse a particular folder. In full screen,
                the D-pad steps to the previous or next item; zoomed in, it pans.
                OK plays or pauses a video and opens the menu on a photo.

                On Android 11 and up, Android asks before G9 changes or trashes a file, unless
                the phone lets G9 do that itself (then G9 asks only before deleting for good),
                and the trash keeps things for 30 days. Android 10 has no trash: "Delete"
                there removes the file for good after G9 asks.
            """.trimIndent(),
            keyMap = listOf(
                KeyHelp("— Everywhere —", ""),
                KeyHelp("Left soft key", "Open the menu: every action is there."),
                KeyHelp("Right soft key / Back", "Go back (close the menu first)."),
                KeyHelp("— List —", ""),
                KeyHelp("Up / Down", "Move the selection."),
                KeyHelp("OK", "Open full screen."),
                KeyHelp("Back", "Clear the marks; with none, go back."),
                KeyHelp("— Full screen —", ""),
                KeyHelp("D-pad", "Previous/next photo or video; zoomed in, pan."),
                KeyHelp("OK", "Video: pause/play. Photo: open the menu."),
                KeyHelp("Back", "Zoom out, or back to the list. Any key stops a slideshow."),
            ),
        ),
    ),
)
