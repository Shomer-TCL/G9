package com.shomer.gallery

import android.app.Activity
import android.app.AppOpsManager
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.MediaStore
import android.util.Log

/** What G9 does to photos and videos besides showing them. On Android 11+ deleting and changing
 *  go through Android's own confirmation (MediaStore's trash, delete and write requests), unless
 *  G9 may write every photo and video itself ([canWriteDirect]: the phone's build grants that):
 *  then it changes them at once and the result arrives just as the request's would. If Android
 *  still refuses, the request is used after all. Android 10 has none of those: there G9 asks its
 *  own "sure?" first. */
object Actions {
    const val REQUEST_TRASH = 501
    const val REQUEST_RESTORE = 502
    const val REQUEST_DELETE = 503
    const val REQUEST_WRITE = 504

    /** Android 10 keeps no trash: there G9 deletes for good, after its own confirm. */
    val HAS_TRASH get() = dev.g9.kit.GalleryStore.HAS_TRASH

    /** Gets the user's yes to change [uris] (Android 11+: Android's own "allow G9 to modify"
     *  prompt), then runs [onYes], or [onNo] when the user says no. On Android 10, or when [canWriteDirect], G9 already holds
     *  write access and runs it at once. The activity passes its results on through [onWriteResult]. If Android recreates
     *  the activity while the prompt is up, the change is dropped and has to be chosen again. */
    fun requestWrite(activity: Activity, approval: WriteApproval, uris: List<Uri>, onNo: () -> Unit, onYes: () -> Unit): Boolean {
        if (activity.isDestroyed || activity.isFinishing) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || canWriteDirect(activity)) {
            onYes()
            return true
        }
        if (!approval.begin(onNo, onYes)) return false
        return launch(activity, REQUEST_WRITE) {
            MediaStore.createWriteRequest(activity.contentResolver, uris).intentSender
        }.also { if (!it) approval.cancel() }
    }

    /** @return true if [requestCode] was a write request (whatever the answer). */
    fun onWriteResult(activity: Activity, approval: WriteApproval, requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != REQUEST_WRITE) return false
        if (activity.isDestroyed || activity.isFinishing) approval.cancel() else approval.complete(resultCode == Activity.RESULT_OK)
        return true
    }

    /** A longer list doesn't fit in what Android passes between apps. */
    const val MAX_SHARE = 500

    /** What to tell the user about a share that didn't open; null when it did. */
    internal fun shareProblem(result: ShareLaunch): String? = when (result) {
        ShareLaunch.OPENED -> null
        ShareLaunch.NO_HANDLER -> "No app on this phone can take this"
        ShareLaunch.DENIED -> "Android didn't allow sharing this"
        ShareLaunch.TOO_MANY -> "Share $MAX_SHARE or fewer at a time"
    }

    /** How many of the last [requestTrash] or [requestDelete] Android would not do at all, for
     *  the message on its RESULT_CANCELED; 0 when the user just said no. */
    var notDone = 0
        private set

    /** Opens the share sheet with the existing URI read grants; does not imply delivery. */
    internal fun share(activity: Activity, uris: List<Uri>, mimeTypes: List<String>): ShareLaunch {
        if (uris.isEmpty()) return ShareLaunch.NO_HANDLER
        if (uris.size > MAX_SHARE) return ShareLaunch.TOO_MANY
        val type = shareType(mimeTypes)
        val send = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        send.type = type
        // The read grant travels with the ClipData; the share sheet passes it on to the app chosen.
        send.clipData = ClipData.newRawUri("", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return launchShare(isNoHandler = { it is ActivityNotFoundException }) {
            activity.startActivity(Intent.createChooser(send, if (uris.size == 1) "Share" else "Share ${uris.size}"))
        }
    }

    /** Asks Android to move [uris] to the trash ([trash] true) or back out of it. The answer comes
     *  to the activity's onActivityResult with [REQUEST_TRASH] / [REQUEST_RESTORE]. */
    fun requestTrash(activity: Activity, uris: List<Uri>, trash: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val code = if (trash) REQUEST_TRASH else REQUEST_RESTORE
        if (canWriteDirect(activity)) {
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (trash) 1 else 0) }
            return direct(activity, code, uris, { uri -> activity.contentResolver.update(uri, values, null, null) > 0 }) { rest ->
                launch(activity, code) { MediaStore.createTrashRequest(activity.contentResolver, rest, trash).intentSender }
            }
        }
        return launch(activity, if (trash) REQUEST_TRASH else REQUEST_RESTORE) {
            MediaStore.createTrashRequest(activity.contentResolver, uris, trash).intentSender
        }
    }

    /** Asks Android to delete [uris] for good — offered only in the trash. */
    fun requestDelete(activity: Activity, uris: List<Uri>): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        if (canWriteDirect(activity)) {
            return direct(activity, REQUEST_DELETE, uris, { uri -> activity.contentResolver.delete(uri, null, null) > 0 }) { rest ->
                launch(activity, REQUEST_DELETE) { MediaStore.createDeleteRequest(activity.contentResolver, rest).intentSender }
            }
        }
        return launch(activity, REQUEST_DELETE) {
            MediaStore.createDeleteRequest(activity.contentResolver, uris).intentSender
        }
    }

    /** Whether G9 may change any photo and video without asking: it manages all files, or Android
     *  allows both of its "write media" app-ops (the phone's build grants them). Android 10 needs
     *  neither (no trash or requests there). */
    fun canWriteDirect(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val manager = try {
            Environment.isExternalStorageManager()
        } catch (e: Exception) {
            false
        }
        val ops = context.getSystemService(AppOpsManager::class.java)
        fun mode(op: String): Int = try {
            ops?.unsafeCheckOpNoThrow(op, Process.myUid(), context.packageName) ?: AppOpsManager.MODE_ERRORED
        } catch (e: Exception) {
            AppOpsManager.MODE_ERRORED
        }
        return directWriteAllowed(manager, mode(OP_WRITE_MEDIA_IMAGES), mode(OP_WRITE_MEDIA_VIDEO))
    }

    const val OP_WRITE_MEDIA_IMAGES = "android:write_media_images"
    const val OP_WRITE_MEDIA_VIDEO = "android:write_media_video"

    internal fun directWriteAllowed(manager: Boolean, imagesMode: Int, videoMode: Int): Boolean =
        manager || (imagesMode == AppOpsManager.MODE_ALLOWED && videoMode == AppOpsManager.MODE_ALLOWED)

    /** Runs [change] on each of [uris] away from the screen. When all went through, the activity
     *  gets [requestCode] with RESULT_OK in onActivityResult, as from Android's own request; the
     *  ones Android refused (SecurityException, or nothing changed) go to [fallback], whose
     *  request then brings the answer instead. */
    private fun direct(
        activity: Activity,
        requestCode: Int,
        uris: List<Uri>,
        change: (Uri) -> Boolean,
        fallback: (List<Uri>) -> Boolean,
    ): Boolean {
        notDone = 0
        val result = try {
            activity.createPendingResult(requestCode, Intent(), PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE)
        } catch (e: Exception) {
            Log.w("G9", "direct $requestCode", e)
            null
        } ?: return fallback(uris)
        Thread {
            val refused = refusedBy(uris) { uri ->
                try {
                    change(uri)
                } catch (e: Exception) {
                    Log.w("G9", "direct $requestCode refused", e)
                    false
                }
            }
            activity.runOnUiThread {
                if (refused.isEmpty()) {
                    try {
                        result.send(Activity.RESULT_OK)
                    } catch (e: PendingIntent.CanceledException) {
                        Log.w("G9", "direct $requestCode result", e)
                    }
                } else if (!activity.isDestroyed && !activity.isFinishing && fallback(refused)) {
                    result.cancel()
                } else {
                    // Neither way went through for these: the screen still reloads what did change.
                    notDone = refused.size
                    Log.w("G9", "direct $requestCode: ${refused.size} of ${uris.size} not done")
                    try {
                        result.send(Activity.RESULT_CANCELED)
                    } catch (e: PendingIntent.CanceledException) {
                        Log.w("G9", "direct $requestCode result", e)
                    }
                }
            }
        }.start()
        return true
    }

    /** The [uris] that [change] did not go through for, in order. */
    internal fun <T> refusedBy(uris: List<T>, change: (T) -> Boolean): List<T> = uris.filterNot(change)

    private fun launch(activity: Activity, requestCode: Int, sender: () -> IntentSender): Boolean = try {
        notDone = 0
        activity.startIntentSenderForResult(sender(), requestCode, null, 0, 0, 0)
        true
    } catch (e: Exception) {
        Log.w("G9", "media request $requestCode", e)
        false
    }
}
