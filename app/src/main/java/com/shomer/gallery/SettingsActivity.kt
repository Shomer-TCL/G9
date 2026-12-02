package com.shomer.gallery

import life.furrer.nine.core.NineSurface
import life.furrer.nine.core.settings.NineSettingsActivity
import life.furrer.nine.core.settings.SettingsScreen

/** G9's Settings; Theme, Backup and About come from :core like in every Nine app. */
class SettingsActivity : NineSettingsActivity() {
    override fun buildAppSections(screen: SettingsScreen, surface: NineSurface) {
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
