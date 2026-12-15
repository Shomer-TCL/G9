package life.furrer.nine.core.prefs

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import life.furrer.nine.core.Nine

/** The export/import UI flow around [Backup] — the SAF intents, the "this replaces everything"
 *  confirm dialog, and result handling/toasts — that [life.furrer.nine.core.settings.NineSettingsActivity]'s
 *  shared Backup section needs beyond the actual JSON read/write. Core owns the request codes. */
object BackupFlow {
    private const val REQUEST_EXPORT = 9001
    private const val REQUEST_IMPORT = 9002

    fun export(activity: Activity) {
        val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "${Nine.app.id}-settings-$timestamp.json")
        }
        openPicker(activity, intent, REQUEST_EXPORT, "export")
    }

    /** Opens the file picker for an import; the caller asks first (Settings' "Import settings"
     *  row confirms on its sheet), since the file replaces every current setting. */
    fun chooseImportFile(activity: Activity) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            // Not restricted to "application/json" — many file managers report JSON files under a
            // different MIME type, and Backup validates the content itself once a file is picked.
            type = "*/*"
        }
        openPicker(activity, intent, REQUEST_IMPORT, "import")
    }

    private fun openPicker(activity: Activity, intent: Intent, request: Int, action: String) {
        launchSettingsPicker(action, report = { message ->
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }) {
            activity.startActivityForResult(intent, request)
        }
    }

    /** @return true if [requestCode] was one of ours (handled either way), so the caller knows
     *  whether to fall through to its own onActivityResult handling. [onImported] runs only after
     *  a successful import, to refresh whatever's currently on screen. */
    fun handleActivityResult(
        activity: Activity,
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
        onImported: () -> Unit,
    ): Boolean {
        val importing = when (requestCode) {
            REQUEST_IMPORT -> true
            REQUEST_EXPORT -> false
            else -> return false
        }
        val uri = data?.data
        val message = settingsBackupResultMessage(importing, resultCode == Activity.RESULT_OK, uri != null) {
            if (importing) {
                val success = Backup.importFrom(activity, requireNotNull(uri))
                if (success) onImported()
                success
            } else {
                Backup.exportTo(activity, requireNotNull(uri))
            }
        }
        if (message != null) Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
        return true
    }
}

/** Only anticipated picker availability/admission errors belong to this UI feedback path. */
internal fun launchSettingsPicker(action: String, report: (String) -> Unit, launch: () -> Unit) {
    try {
        launch()
    } catch (_: ActivityNotFoundException) {
        report("No file picker is available to $action settings")
    } catch (_: SecurityException) {
        report("Android refused to open the file picker to $action settings")
    }
}


/** A canceled picker has no outcome. A failed import does not prove the file format was invalid. */
internal fun settingsBackupResultMessage(
    importing: Boolean,
    accepted: Boolean,
    hasFile: Boolean,
    transfer: () -> Boolean,
): String? {
    if (!accepted) return null
    if (!hasFile) return if (importing) "Android returned no settings backup to import"
    else "Android returned no file for exporting settings"
    val success = transfer()
    return when {
        importing && success -> "Settings imported"
        importing -> "Couldn’t read or import the settings backup"
        success -> "Settings exported"
        else -> "Export failed"
    }
}
