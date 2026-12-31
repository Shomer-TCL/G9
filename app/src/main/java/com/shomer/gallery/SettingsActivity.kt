package com.shomer.gallery

import dev.g9.kit.GalleryGroup
import life.furrer.nine.core.NineSurface
import life.furrer.nine.core.settings.NineSettingsActivity
import life.furrer.nine.core.settings.SettingsScreen

/** G9's Settings; Theme, Backup and About come from :core like in every Nine app. */
class SettingsActivity : NineSettingsActivity() {
    override fun buildAppSections(screen: SettingsScreen, surface: NineSurface) {
        screen.section("Photos and videos") {
            choice(
                label = "Group by",
                options = { GalleryGroup.entries },
                get = { Prefs.group(this@SettingsActivity) },
                set = { it?.let { g -> Prefs.setGroup(this@SettingsActivity, g) } },
                render = { it?.label.orEmpty() },
            )
        }
        screen.section("Gallery layout") {
            toggle(
                label = "Gallery view",
                get = { Prefs.folderCards(this@SettingsActivity) },
                set = { Prefs.setFolderCards(this@SettingsActivity, it) },
                on = "Folders",
                off = "All media",
            )
            choice(
                label = "Folder cards",
                options = { Prefs.FOLDER_DENSITIES },
                get = { Prefs.folderDensity(this@SettingsActivity) },
                set = { it?.let { n -> Prefs.setFolderDensity(this@SettingsActivity, n) } },
                render = { "$it per screen" },
            )
        }
        screen.section("Videos") {
            toggle(
                label = "Play on open",
                get = { Prefs.autoplay(this@SettingsActivity) },
                set = { Prefs.setAutoplay(this@SettingsActivity, it) },
                on = "on (OK pauses)",
                off = "off (OK plays)",
            )
        }
        screen.section("Slideshow") {
            choice(
                label = "Each photo for",
                options = { Prefs.SLIDESHOW_CHOICES },
                get = { Prefs.slideshowSeconds(this@SettingsActivity) },
                set = { it?.let { s -> Prefs.setSlideshowSeconds(this@SettingsActivity, s) } },
                render = { "$it seconds" },
            )
        }
    }
}
