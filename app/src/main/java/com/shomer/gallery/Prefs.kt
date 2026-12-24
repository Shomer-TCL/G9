package com.shomer.gallery

import android.content.Context
import dev.g9.kit.GalleryGroup
import life.furrer.nine.core.prefs.NinePrefs

/** G9's own settings, in the same prefs file as core's so Settings' Backup exports them together. */
object Prefs {
    private const val KEY_AUTOPLAY = "autoplay_videos"

    /** On by default: opening a video is asking to watch it. */
    fun autoplay(context: Context): Boolean = NinePrefs.of(context).getBoolean(KEY_AUTOPLAY, true)

    fun setAutoplay(context: Context, value: Boolean) {
        NinePrefs.of(context).edit().putBoolean(KEY_AUTOPLAY, value).apply()
    }

    private const val KEY_SLIDESHOW = "slideshow_seconds"
    val SLIDESHOW_CHOICES = listOf(3, 5, 10)

    /** Seconds each photo stays up in a slideshow. */
    fun slideshowSeconds(context: Context): Int =
        NinePrefs.of(context).getInt(KEY_SLIDESHOW, 5).takeIf { it in SLIDESHOW_CHOICES } ?: 5

    fun setSlideshowSeconds(context: Context, value: Int) {
        NinePrefs.of(context).edit().putInt(KEY_SLIDESHOW, value).apply()
    }

    private const val KEY_GROUP = "group_by"

    /** How the cards are put in sections, everywhere in the gallery. */
    fun group(context: Context): GalleryGroup = GalleryGroup.from(NinePrefs.of(context).getString(KEY_GROUP, null))

    fun setGroup(context: Context, value: GalleryGroup) {
        NinePrefs.of(context).edit().putString(KEY_GROUP, value.id).apply()
    }
}
