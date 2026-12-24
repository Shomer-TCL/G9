package com.shomer.gallery

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri

/** The gallery's cards for another app that asks for a photo or video (GET_CONTENT, PICK): a
 *  message to attach one to, a contact picture. */
class PickActivity : BrowseActivity()

/** What the other app asked for: which kinds, and one or several. */
class PickRequest(private val types: List<String>, val multiple: Boolean) {

    /** Whether a file of [mimeType] is one it takes. */
    fun accepts(mimeType: String): Boolean = types.isEmpty() || types.any { type ->
        type == "*/*" || type.equals(mimeType, ignoreCase = true) ||
            (type.endsWith("/*") && mimeType.startsWith(type.dropLast(1), ignoreCase = true))
    }

    companion object {
        /** [type] is the kind Android works out: PICK often names only the list to pick from. */
        fun from(intent: Intent, type: String?): PickRequest {
            val listed = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList().orEmpty()
            return of(listed.ifEmpty { listOfNotNull(type) }, intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        }

        /** "vnd.android.cursor.dir/image" is how PICK names a list of pictures. */
        internal fun of(types: List<String>, multiple: Boolean) = PickRequest(
            types.map {
                when (it.lowercase()) {
                    "vnd.android.cursor.dir/image" -> "image/*"
                    "vnd.android.cursor.dir/video" -> "video/*"
                    else -> it
                }
            },
            multiple,
        )
    }
}

/** The answer: the first as data, all of them as ClipData, readable by the app that asked. */
internal fun Activity.pickResult(uris: List<Uri>): Intent = Intent().apply {
    data = uris.first()
    clipData = ClipData.newUri(contentResolver, "Gallery", uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
