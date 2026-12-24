package com.shomer.gallery

import android.app.Activity
import life.furrer.nine.core.manual.ManualActivity

/** The page that lists every key; in the menu of every screen. */
fun Activity.openShortcuts() = startActivity(ManualActivity.intentFor(this, ManualActivity.PAGE_KEY_MAPPING))
