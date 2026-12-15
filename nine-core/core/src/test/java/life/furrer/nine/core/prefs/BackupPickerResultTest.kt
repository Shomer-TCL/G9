package life.furrer.nine.core.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackupPickerResultTest {
    @Test fun canceledOrMissingFileNeverStartsATransfer() {
        var transfers = 0
        val transfer = { transfers++; true }
        assertNull(settingsBackupResultMessage(true, false, false, transfer))
        assertNull(settingsBackupResultMessage(false, false, true, transfer))
        assertEquals("Android returned no settings backup to import",
            settingsBackupResultMessage(true, true, false, transfer))
        assertEquals("Android returned no file for exporting settings",
            settingsBackupResultMessage(false, true, false, transfer))
        assertEquals(0, transfers)
    }

    @Test fun failureFeedbackDoesNotClaimTheBackupFormatWasInvalid() {
        assertEquals("Couldn’t read or import the settings backup",
            settingsBackupResultMessage(true, true, true) { false })
        assertEquals("Settings imported", settingsBackupResultMessage(true, true, true) { true })
        assertEquals("Export failed", settingsBackupResultMessage(false, true, true) { false })
        assertEquals("Settings exported", settingsBackupResultMessage(false, true, true) { true })
    }
}
