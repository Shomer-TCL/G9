package com.shomer.gallery

import android.icu.text.BreakIterator

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.shomer.gallery.dpad.OkHold
import com.shomer.gallery.dpad.isOk
import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryStore
import life.furrer.nine.core.ui.MenuItem
import life.furrer.nine.core.ui.MenuSheet
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.SoftKeyBar
import life.furrer.nine.core.ui.dp

/** Shomer Settings and the action its Wallpapers page answers. */
private const val SETTINGS = "com.shomer.settings"
private const val SET_WALLPAPER = "com.shomer.settings.SET_WALLPAPER"

/** Runs [work] off the main thread, then [done] with its answer back on it. */
fun Activity.inBackground(work: () -> String?, done: (String?) -> Unit) {
    Thread {
        val answer = try {
            work()
        } catch (e: Exception) {
            MediaOps.reason(e)
        }
        runOnUiThread { if (!isDestroyed) done(answer) }
    }.start()
}

/** The menu rows that copy, move, rename, turn and hand over as wallpaper, shared by the list and the
 *  viewer. Each change that needs it gets the user's yes first (Android 11+); [say] puts the
 *  outcome in the hint bar and [changed] runs after anything that changed the files. */
class FileMenu(
    private val activity: Activity,
    private val writeApproval: WriteApproval,
    private val menuSheet: MenuSheet,
    private val renameBox: RenameBox,
    private val say: (String) -> Unit,
    private val currentIds: () -> List<Long>,
    private val changed: () -> Unit,
) {

    fun copyTo(items: List<GalleryItem>) = pickFolder(items, "Copy") { folder ->
        transfer(items, "copied", null) { MediaOps.copy(activity, it, folder) }
    }

    fun moveTo(items: List<GalleryItem>) = pickFolder(items, "Move") { folder ->
        transfer(items, "moved", items) { MediaOps.move(activity, it, folder) }
    }

    private fun transfer(
        items: List<GalleryItem>,
        successVerb: String,
        needsYes: List<GalleryItem>?,
        operation: (GalleryItem) -> String?,
    ) {
        val many = items.size > 1
        val okText = (if (many) "$successVerb ${items.size}" else successVerb).replaceFirstChar(Char::uppercase)
        run(okText, needsYes) {
            batchTransferFailure(items, successVerb, operation)
        }
    }

    fun rename(item: GalleryItem) {
        renameBox.open(MediaOps.baseName(item.displayName)) { name ->
            run("Renamed", listOf(item)) { MediaOps.rename(activity, item, name) }
        }
    }

    fun rotate(item: GalleryItem, clockwise: Boolean, after: () -> Unit = {}) =
        run(if (clockwise) "Turned right" else "Turned left", listOf(item), after) { MediaOps.rotate(activity, item, clockwise) }

    /** The phone's Settings holds the lock and outer screen pictures: it opens with this photo and
     *  asks which one it is for. */
    fun wallpaper(item: GalleryItem) {
        if (item.isVideo) return say("Only a photo can be the wallpaper")
        val intent = Intent(SET_WALLPAPER)
            .setPackage(SETTINGS)
            .setDataAndType(GalleryStore.contentUri(item), "image/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            say("Update the phone's Settings to set a wallpaper")
        } catch (e: SecurityException) {
            Log.w("G9", "wallpaper", e)
            say("Settings couldn't open this photo")
        }
    }

    private val folderRequests = FolderPickerRequests()

    fun cancelFolderRequest() = folderRequests.cancel()

    private fun canUseFolderPicker(): Boolean =
        !activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus() &&
            !menuSheet.isShowing && !renameBox.isOpen

    private fun pickFolder(items: List<GalleryItem>, verb: String, onPick: (String) -> Unit) {
        if (items.isEmpty() || !canUseFolderPicker()) return
        val ids = items.map { it.id }
        if (ids != currentIds()) return
        val request = folderRequests.begin(ids)
        val anyVideo = items.any { it.isVideo }
        Thread {
            val result = try {
                Result.success(MediaOps.folderChoices(activity, anyVideo).toList())
            } catch (e: Exception) {
                Result.failure(e)
            }
            activity.runOnUiThread {
                if (!folderRequests.accepts(request, currentIds(), canUseFolderPicker())) return@runOnUiThread
                val paths = result.getOrNull()
                if (paths.isNullOrEmpty()) {
                    folderRequests.cancel()
                    say(if (paths == null) "Couldn't load the folders" else "No folders found")
                    return@runOnUiThread
                }
                val count = if (items.size == 1) "" else " ${items.size}"
                menuSheet.show(
                    paths.map { path ->
                        MenuItem(path.trimEnd('/')) {
                            if (folderRequests.consume(request, currentIds(), canUseFolderPicker())) onPick(path)
                        }
                    },
                    "$verb$count to which folder?",
                )
            }
        }.start()
    }

    /** Gets the yes for [needsYes] (when not null), then does [work] in the background. */
    private fun run(
        okText: String,
        needsYes: List<GalleryItem>?,
        after: () -> Unit = {},
        work: () -> String?,
    ) {
        val go = {
            say("Working…")
            activity.inBackground(work) { answer ->
                say(answer ?: okText)
                changed()
                if (answer == null) after()
            }
        }
        if (needsYes == null) {
            go()
        } else if (!Actions.requestWrite(activity, writeApproval, needsYes.map(GalleryStore::contentUri), onNo = { say("Not changed: you didn't allow it") }, onYes = go)) {
            say("Android refused the request; nothing changed")
        }
    }
}

/** A one-line name box over the screen. Keys: type with the keypad, Back deletes a letter
 *  (and closes the box when it's empty), OK saves, the left soft key offers Save or Cancel and
 *  the right soft key cancels. */
class RenameBox(context: Context) : FrameLayout(context) {

    private var onSave: ((String) -> Unit)? = null
    private val savePress = OkHold()

    private val field = object : EditText(context) {
        override fun onKeyPreIme(keyCode: Int, event: KeyEvent): Boolean {
            // Before the keyboard can take Back to hide itself.
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    cancelKeyPress()
                    renameBackDown(
                        text.isNullOrEmpty(), event.repeatCount, event.isCanceled,
                        deletePrevious = { backspace() }, close = { close() },
                    )
                }
                return true
            }
            return super.onKeyPreIme(keyCode, event)
        }
    }.apply {
        setSingleLine()
        inputType = InputType.TYPE_CLASS_TEXT
        imeOptions = EditorInfo.IME_ACTION_DONE
        textSize = 16f
        setTextColor(Palette.WHITE)
        Palette.fieldBackground(this)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        setOnEditorActionListener { _, _, _ ->
            save()
            true
        }
    }

    val isOpen get() = visibility == View.VISIBLE

    init {
        visibility = View.GONE
        isClickable = true
        setBackgroundColor(Palette.BLACK)
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(16), dp(12), dp(12))
            addView(TextView(context).apply {
                text = "Rename"
                textSize = 20f
                includeFontPadding = false
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(Palette.WHITE)
                setPadding(0, 0, 0, dp(8))
            })
            addView(field, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(SoftKeyBar(context).apply { set("Menu", "Save", "Cancel") })
        }
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP))
    }

    fun open(start: String, onSave: (String) -> Unit) {
        this.onSave = onSave
        cancelKeyPress()
        field.setText(start)
        field.setSelection(start.length)
        visibility = View.VISIBLE
        field.requestFocus()
        field.post {
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, 0)
        }
    }

    fun cancelKeyPress() = savePress.cancel()

    fun close() {
        cancelKeyPress()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
        field.clearFocus()
        visibility = View.GONE
        onSave = null
    }

    private fun save() {
        val run = onSave
        val name = field.text.toString()
        close()
        run?.invoke(name)
    }

    private fun backspace() {
        val text = field.text
        if (text.isEmpty()) return
        val range = renameBackspaceRange(text.length, field.selectionStart, field.selectionEnd) { caret ->
            val characters = BreakIterator.getCharacterInstance().apply { setText(text.toString()) }
            if (characters.isBoundary(caret)) characters.preceding(caret) else BreakIterator.DONE
        } ?: return
        text.delete(range.start, range.end)
    }

    /** For the activity's dispatchKeyEvent, before super: OK and the menu key. Typing and Back
     *  go on to the box itself. @return true if handled. */
    fun intercept(event: KeyEvent, menuSheet: MenuSheet): Boolean {
        if (!isOpen) return false
        if (isOk(event.keyCode)) {
            // Saves on release, but only for a press made in the box: the UP left over from
            // choosing "Rename" on the menu (which acts on DOWN) must not save at once.
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) savePress.down(event)
            if (event.action == KeyEvent.ACTION_UP && savePress.up(event)) save()
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) cancelKeyPress()
        when (event.keyCode) {
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SOFT_LEFT -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    menuSheet.show(listOf(MenuItem("Save") { save() }, MenuItem("Cancel") { close() }))
                }
                return true
            }
            KeyEvent.KEYCODE_SOFT_RIGHT -> {
                if (event.action == KeyEvent.ACTION_DOWN) close()
                return true
            }
        }
        return false
    }
}
