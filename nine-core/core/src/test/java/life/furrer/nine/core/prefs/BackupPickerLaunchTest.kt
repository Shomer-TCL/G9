package life.furrer.nine.core.prefs

import android.content.ActivityNotFoundException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BackupPickerLaunchTest {
    @Test fun availablePickerLaunchesOnceWithoutShowingAnError() {
        for (action in listOf("export", "import")) {
            val notices = mutableListOf<String>()
            var launches = 0
            launchSettingsPicker(action, { notices += it }) { launches++ }
            assertEquals(1, launches)
            assertTrue(notices.isEmpty())
        }
    }

    @Test fun missingOrDeniedPickerGivesTheAccurateActionMessageWithoutRetry() {
        for (action in listOf("export", "import")) {
            val notices = mutableListOf<String>()
            var launches = 0
            launchSettingsPicker(action, { notices += it }) {
                launches++
                throw ActivityNotFoundException("synthetic")
            }
            launchSettingsPicker(action, { notices += it }) {
                launches++
                throw SecurityException("synthetic")
            }
            assertEquals(2, launches)
            assertEquals(listOf("No file picker is available to $action settings",
                "Android refused to open the file picker to $action settings"), notices)
        }
    }
}
