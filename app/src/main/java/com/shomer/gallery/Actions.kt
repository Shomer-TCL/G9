package com.shomer.gallery

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log

/** What G9 does to photos and videos besides showing them. On Android 11+ deleting and changing
 *  go through Android's own confirmation every time (MediaStore's trash, delete and write
 *  requests). Android 10 has none of those: there G9 asks its own "sure?" first. */
object Actions {
    const val REQUEST_TRASH = 501
    const val REQUEST_RESTORE = 502
    const val REQUEST_DELETE = 503
    const val REQUEST_WRITE = 504

    /** Android 10 keeps no trash: there G9 deletes for good, after its own confirm. */
    val HAS_TRASH get() = dev.g9.kit.GalleryStore.HAS_TRASH

    /** Gets the user's yes to change [uris] (Android 11+: Android's own "allow G9 to modify"
     *  prompt), then runs [onYes]. On Android 10 G9 already holds write access and runs it at
     *  once. The activity passes its results on through [onWriteResult]. If Android recreates
     *  the activity while the prompt is up, the change is dropped and has to be chosen again. */
    fun requestWrite(activity: Activity, approval: WriteApproval, uris: List<Uri>, onYes: () -> Unit): Boolean {
        if (activity.isDestroyed || activity.isFinishing) return false
        if (!HAS_TRASH) {
            onYes()
            return true
        }
        if (!approval.begin(onYes)) return false
        return launch(activity, REQUEST_WRITE) {
            MediaStore.createWriteRequest(activity.contentResolver, uris).intentSender
        }.also { if (!it) approval.complete(false) }
    }

    /** @return true if [requestCode] was a write request (whatever the answer). */
    fun onWriteResult(activity: Activity, approval: WriteApproval, requestCode: Int, resultCode: Int): Boolean {
        if (requestCode != REQUEST_WRITE) return false
        approval.complete(resultCode == Activity.RESULT_OK && !activity.isDestroyed && !activity.isFinishing)
        return true
    }

    /** Opens the share sheet with the existing URI read grants; does not imply delivery. */
    internal fun share(activity: Activity, uris: List<Uri>, mimeTypes: List<String>): ShareLaunch {
        if (uris.isEmpty()) return ShareLaunch.NO_HANDLER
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
        return launch(activity, if (trash) REQUEST_TRASH else REQUEST_RESTORE) {
            MediaStore.createTrashRequest(activity.contentResolver, uris, trash).intentSender
        }
    }

    /** Asks Android to delete [uris] for good — offered only in the trash. */
    fun requestDelete(activity: Activity, uris: List<Uri>): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return launch(activity, REQUEST_DELETE) {
            MediaStore.createDeleteRequest(activity.contentResolver, uris).intentSender
        }
    }

    private fun launch(activity: Activity, requestCode: Int, sender: () -> IntentSender): Boolean = try {
        activity.startIntentSenderForResult(sender(), requestCode, null, 0, 0, 0)
        true
    } catch (e: Exception) {
        Log.w("G9", "media request $requestCode", e)
        false
    }
}
