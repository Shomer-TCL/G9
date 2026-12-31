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
    id = "g9", // names the settings backup; older backups must still load
    name = "Gallery",
    tagline = "Photos and videos on 9 keys",
    settingsActivity = SettingsActivity::class.java,
    websiteUrl = "https://github.com/Shomer-TCL/G9",
    sourceUrl = "https://github.com/Shomer-TCL/G9",
    trackerUrl = "https://github.com/Shomer-TCL/G9/issues",
    surfaces = listOf(
        NineSurface(
            id = "",
            name = "Gallery",
            introText = """
                Gallery opens with category cards. The arrows move between them and OK opens a category.
                Set four or nine cards per screen in Settings; four or fewer categories always use
                the large cards. The old All media view is available from Menu or Settings. Based on G9.

                The arrows move, OK opens, the left soft key is the menu and the right one goes
                back. The names above the soft keys say what they do on each screen. Everything
                is in the menu; the number keys are shortcuts to the same things.

                Cards are grouped by type (pictures, videos, screenshots and other folders), day,
                week or month, or not at all. Press * to change it; it is remembered.

                To choose several, hold OK or press #, then OK ticks or unticks a card. Share them,
                move them to the trash, or copy or move them to another folder.

                Cropping, turning and flipping make a new copy and leave the original alone,
                unless you choose to replace it.

                The trash keeps things for 30 days (Android 11 and up). You are always asked
                before something is trashed or deleted.

                Up to the newest 5,000 photos and videos show here. Folders shows each folder.
            """.trimIndent(),
            keyMap = listOf(
                KeyHelp("— Everywhere —", ""),
                KeyHelp("Left soft key", "Menu."),
                KeyHelp("Right soft key / Back", "Go back."),
                KeyHelp("— Folders —", ""),
                KeyHelp("Arrows", "Move between category cards."),
                KeyHelp("OK", "Open category."),
                KeyHelp("7 / 9", "Previous / next page."),
                KeyHelp("— Media cards —", ""),
                KeyHelp("Arrows", "Move."),
                KeyHelp("OK", "Open. Hold: select several."),
                KeyHelp("1 / 3", "Previous / next section."),
                KeyHelp("7 / 9", "Page up / down."),
                KeyHelp("*", "Group by type, day, week, month, none."),
                KeyHelp("#", "Select several."),
                KeyHelp("4", "Select this section."),
                KeyHelp("6", "Select all."),
                KeyHelp("5", "Share."),
                KeyHelp("0", "Move to trash."),
                KeyHelp("8", "Crop."),
                KeyHelp("2", "Folders and trash."),
                KeyHelp("— Selecting —", ""),
                KeyHelp("OK / #", "Tick or untick. Hold OK: menu."),
                KeyHelp("4 / 6", "Tick the section / all; again to untick."),
                KeyHelp("5 / 0", "Share / trash the ticked ones."),
                KeyHelp("Back", "Stop selecting."),
                KeyHelp("— Full screen —", ""),
                KeyHelp("Arrows", "Previous / next; zoomed in, move around."),
                KeyHelp("4 / 6", "Previous / next, also when zoomed in."),
                KeyHelp("OK", "Photo: menu. Video: play or pause."),
                KeyHelp("3 / 1", "Zoom in / out."),
                KeyHelp("2", "Fit the screen."),
                KeyHelp("7 / 9", "Turn left / right."),
                KeyHelp("8", "Crop."),
                KeyHelp("5", "Share."),
                KeyHelp("0", "Move to trash."),
                KeyHelp("#", "Details."),
                KeyHelp("*", "Slideshow; any key stops it."),
                KeyHelp("— Crop and edit —", ""),
                KeyHelp("Arrows", "Move or size the box. No box: turn, flip."),
                KeyHelp("OK", "Switch between move and size. Hold: menu."),
                KeyHelp("3 / 1", "Bigger / smaller box."),
                KeyHelp("6 / 4", "Wider / narrower."),
                KeyHelp("2 / 8", "Taller / shorter."),
                KeyHelp("5", "Shape: free, square, 4:3 and so on."),
                KeyHelp("7 / 9", "Turn left / right."),
                KeyHelp("*", "Flip."),
                KeyHelp("0", "Crop box on / off."),
                KeyHelp("#", "Save a copy."),
                KeyHelp("Back", "Cancel."),
            ),
        ),
    ),
)
