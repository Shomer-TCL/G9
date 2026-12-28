package life.furrer.nine.core.ui

import android.app.Activity
import life.furrer.nine.core.Nine
import life.furrer.nine.core.R
import life.furrer.nine.core.NineApp
import life.furrer.nine.core.NineSurface
import life.furrer.nine.core.prefs.NinePrefs
import life.furrer.nine.core.prefs.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ThemingTest {

    private val context = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Nine.init(NineApp(id = "theming-test", name = "Test", tagline = "", surfaces = listOf(NineSurface("", "", "", emptyList())), settingsActivity = Any::class.java))
    }

    @Test
    fun `applyConfiguredTheme applies proportional theme by default and reports it`() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        assertFalse(activity.applyConfiguredTheme())
    }

    @Test
    fun `applyConfiguredTheme reports true once monospace is explicitly turned on`() {
        NinePrefs.setUseMonospaceFont(context, true)
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        assertTrue(activity.applyConfiguredTheme())
    }

    @Test
    fun `recreateIfFontChanged is a no-op when the setting matches what was applied`() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        assertFalse(activity.recreateIfFontChanged(appliedMonospaceFont = false))
    }

    @Test
    fun `recreateIfFontChanged reports true when the setting no longer matches`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        NinePrefs.setUseMonospaceFont(context, true)
        assertTrue(activity.recreateIfFontChanged(appliedMonospaceFont = false))
    }

    @Test
    fun `dialogThemeResId follows the selected look and font independently`() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        // Follow system is the normal default, so the test must not assume
        // the emulator or Robolectric has an implicit dark system theme.
        NinePrefs.setLook(context, Look.DARK)
        NinePrefs.setUseMonospaceFont(context, true)
        assertEquals(R.style.Theme_Nine_Dialog_Monospace, activity.dialogThemeResId())
        NinePrefs.setUseMonospaceFont(context, false)
        assertEquals(R.style.Theme_Nine_Dialog, activity.dialogThemeResId())

        NinePrefs.setLook(context, Look.LIGHT)
        assertEquals(R.style.Theme_Nine_Dialog_Light, activity.dialogThemeResId())
        NinePrefs.setUseMonospaceFont(context, true)
        assertEquals(R.style.Theme_Nine_Dialog_Light_Monospace, activity.dialogThemeResId())
    }
}
