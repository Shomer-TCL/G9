package com.shomer.gallery

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.shomer.gallery.dpad.OkHold
import com.shomer.gallery.dpad.isOk
import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryStore
import life.furrer.nine.core.ui.HintBar
import life.furrer.nine.core.ui.MenuItem
import life.furrer.nine.core.ui.MenuSheet
import life.furrer.nine.core.ui.NineActivity
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.TextRole
import life.furrer.nine.core.ui.applyRole
import life.furrer.nine.core.ui.dp
import kotlin.math.roundToInt

/** Crops, turns and flips one photo, then saves it as a copy beside it or over it.
 *
 *  Opened for cropping the box is there at once. The arrows move it, OK switches them to its size
 *  and back, and the number keys do the rest (see [G9Application]'s shortcuts page). With no box
 *  the arrows turn and flip. The menu (left soft key) has everything too. Back leaves, asking
 *  first when something changed. The screen shows a smaller copy; saving does the same steps
 *  again on the photo itself. */
class EditActivity : NineActivity() {
    private val writeApproval = WriteApproval()

    private enum class Step { RIGHT, LEFT, FLIP_H, FLIP_V }

    private lateinit var item: GalleryItem
    private lateinit var canvas: EditCanvas
    private lateinit var hintBar: HintBar
    private lateinit var menuSheet: MenuSheet
    private lateinit var status: TextView

    private var preview: Bitmap? = null
    private val steps = mutableListOf<Step>()
    /** The crop as parts of the turned picture (0..1), or null for all of it. */
    private var crop: CropBox? = null
    private var shape = CropShape.FREE
    /** Whether the box was changed since it came up: leaving an untouched one loses nothing. */
    private var cropTouched = false
    private var sizing = false
    private var busy = false
    private val okHold = OkHold()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        item = itemFrom(intent)
        canvas = EditCanvas(this)
        hintBar = HintBar(this)
        menuSheet = MenuSheet(this)
        status = TextView(this).apply {
            textSize = 14f
            includeFontPadding = false
            gravity = Gravity.CENTER
            setTextColor(Palette.GRAY_DIM)
            text = "Loading…"
        }
        val stage = FrameLayout(this).apply {
            addView(canvas, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@EditActivity).apply {
                text = "Edit photo"
                applyRole(TextRole.TITLE)
                setPadding(dp(10), dp(7), dp(10), dp(5))
            })
            addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(hintBar)
        }
        setContentView(
            FrameLayout(this).apply {
                setBackgroundColor(Palette.BLACK)
                addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(menuSheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            },
        )
        loadPreview { if (intent.getBooleanExtra(X_CROP, false)) startCrop(CropShape.FREE) }
    }

    /** Reads the photo afresh, with no changes on it. */
    private fun loadPreview(then: () -> Unit = {}) {
        preview = null
        status.visibility = View.VISIBLE
        status.text = "Loading…"
        updateHint()
        val uri = GalleryStore.contentUri(item)
        Thread {
            val bitmap = MediaOps.decodeFull(applicationContext, uri, PREVIEW_SIDE, maxPixels = PREVIEW_PIXELS)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (bitmap == null) {
                    status.text = "This photo can't be opened for editing"
                } else {
                    preview = bitmap
                    status.visibility = View.GONE
                    then()
                }
                canvas.invalidate()
                updateHint()
            }
        }.start()
    }

    private val changed get() = steps.isNotEmpty() || (crop != null && cropTouched)
    private val canSave get() = steps.isNotEmpty() || crop != null

    private fun updateHint() {
        val cancel = if (canSave) "Cancel" else "Back"
        val box = crop
        when {
            busy -> {
                hintBar.setText("Saving…")
                hintBar.setSoftKeys("", "", "")
            }
            preview == null -> {
                hintBar.setText("")
                hintBar.setSoftKeys("", "", "Back")
            }
            box != null -> {
                val size = "${(box.width * 100).roundToInt()}×${(box.height * 100).roundToInt()}%"
                hintBar.setText(if (sizing) "Arrows: size · 5 ${shape.label} · $size" else "Arrows: move · 5 ${shape.label} · # save")
                hintBar.setSoftKeys("Menu", if (sizing) "Move" else "Size", cancel)
            }
            else -> {
                hintBar.setText(if (canSave) "# save a copy · ◂▸ turn · ▴▾ flip" else "◂▸ turn · ▴▾ flip")
                hintBar.setSoftKeys("Menu", "Crop", cancel)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode) && event.repeatCount == 0) okHold.cancel()
        // After a held OK opened the menu, its further repeats must not choose a row there.
        if (isOk(keyCode) && okHold.swallows(event)) return true
        if (editorMenuKeyDown(keyCode == KeyEvent.KEYCODE_BACK, event.repeatCount, event.isCanceled) {
                menuSheet.handleKeyDown(keyCode, event)
            }) return true
        if (busy) return true
        if (preview == null) {
            if (keyCode != KeyEvent.KEYCODE_BACK) return super.onKeyDown(keyCode, event)
            finish()
            return true
        }
        if (isOk(keyCode)) {
            // OK acts on release (onKeyUp); holding it opens the menu.
            if (okHold.down(event)) openMenu()
            return true
        }
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_MENU -> if (first) openMenu()
            KeyEvent.KEYCODE_DPAD_LEFT -> if (crop != null) nudge(-1, 0) else if (first) addStep(Step.LEFT)
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (crop != null) nudge(1, 0) else if (first) addStep(Step.RIGHT)
            KeyEvent.KEYCODE_DPAD_UP -> if (crop != null) nudge(0, -1) else if (first) addStep(Step.FLIP_V)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (crop != null) nudge(0, 1) else if (first) addStep(Step.FLIP_V)
            KeyEvent.KEYCODE_2 -> resize(0, 1)
            KeyEvent.KEYCODE_8 -> resize(0, -1)
            KeyEvent.KEYCODE_6 -> resize(1, 0)
            KeyEvent.KEYCODE_4 -> resize(-1, 0)
            KeyEvent.KEYCODE_3 -> resize(1, 1)
            KeyEvent.KEYCODE_1 -> resize(-1, -1)
            KeyEvent.KEYCODE_5 -> if (first) setShape(if (crop == null) CropShape.SQUARE else shape.next())
            KeyEvent.KEYCODE_7 -> if (first) addStep(Step.LEFT)
            KeyEvent.KEYCODE_9 -> if (first) addStep(Step.RIGHT)
            KeyEvent.KEYCODE_STAR -> if (first) addStep(Step.FLIP_H)
            KeyEvent.KEYCODE_0 -> if (first) { if (crop == null) startCrop(CropShape.FREE) else removeCrop() }
            KeyEvent.KEYCODE_POUND -> if (first) saveCopy()
            KeyEvent.KEYCODE_BACK -> leave()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (okHold.up(event) && !menuSheet.isShowing && !busy && preview != null) {
            if (crop == null) startCrop(CropShape.FREE) else toggleSizing()
        }
        return true
    }

    private fun toggleSizing() {
        sizing = !sizing
        hintBar.hush()
        updateHint()
        canvas.invalidate()
    }

    /** Moves the crop box, or in size mode grows or shrinks it. */
    private fun nudge(dx: Int, dy: Int) {
        if (sizing) resize(dx, dy) else change { it.moved(dx * NUDGE, dy * NUDGE) }
    }

    /** The size keys work whichever mode is on; with no box yet they bring one up. */
    private fun resize(dx: Int, dy: Int) {
        if (crop == null) {
            startCrop(CropShape.FREE)
            return
        }
        val bitmap = preview ?: return
        change { it.sized(dx * NUDGE, dy * NUDGE, shape.inParts(bitmap.width, bitmap.height), MIN_CROP) }
    }

    private fun change(edit: (CropBox) -> CropBox) {
        val box = crop ?: return
        crop = edit(box)
        cropTouched = true
        hintBar.hush()
        canvas.invalidate()
        updateHint()
    }

    private fun openMenu() {
        val rows = mutableListOf<MenuItem>()
        if (canSave) {
            rows += MenuItem("Save as a copy", key = "#") { saveCopy() }
            rows += MenuItem("Replace the original…") {
                menuSheet.confirm("Replace the original photo? This can't be undone.", "Replace") { save(over = true) }
            }
        }
        if (crop == null) {
            rows += MenuItem("Crop", key = "0") { startCrop(CropShape.FREE) }
            rows += MenuItem("Crop square", key = "5") { startCrop(CropShape.SQUARE) }
        } else {
            rows += MenuItem(if (sizing) "Move the box" else "Size the box", key = "OK") { toggleSizing() }
            rows += MenuItem("Shape: ${shape.label}…", key = "5") {
                menuSheet.show(CropShape.entries.map { choice -> MenuItem(choice.label) { setShape(choice) } }, "Shape of the box")
            }
            rows += MenuItem("Remove the crop", key = "0") { removeCrop() }
        }
        rows += MenuItem("Rotate right", key = "9") { addStep(Step.RIGHT) }
        rows += MenuItem("Rotate left", key = "7") { addStep(Step.LEFT) }
        rows += MenuItem("Flip side to side", key = "*") { addStep(Step.FLIP_H) }
        rows += MenuItem("Flip upside down") { addStep(Step.FLIP_V) }
        if (canSave) {
            rows += MenuItem("Undo all changes") {
                steps.clear()
                crop = null
                loadPreview()
            }
        }
        rows += MenuItem("Shortcuts") { openShortcuts() }
        rows += MenuItem(if (changed) "Leave without saving…" else "Close") { leave() }
        menuSheet.show(rows)
    }

    private fun startCrop(shape: CropShape) {
        crop = CropBox.START
        cropTouched = false
        sizing = false
        setShape(shape)
    }

    private fun removeCrop() {
        crop = null
        canvas.invalidate()
        updateHint()
    }

    /** Holds the box to [next], bringing one up first if there is none. */
    private fun setShape(next: CropShape) {
        val bitmap = preview ?: return
        if (crop == null) {
            startCrop(next)
            return
        }
        shape = next
        next.inParts(bitmap.width, bitmap.height)?.let { parts ->
            crop = crop?.shaped(parts)
            cropTouched = true
        }
        hintBar.hush()
        canvas.invalidate()
        updateHint()
    }

    private fun addStep(step: Step) {
        val bitmap = preview ?: return
        val turned = apply(bitmap, step) ?: run {
            hintBar.say("Not enough memory for that; nothing changed")
            return
        }
        if (turned !== bitmap) bitmap.recycle()
        preview = turned
        steps += step
        crop = crop?.let { moveBox(it, step) }
        if (step == Step.RIGHT || step == Step.LEFT) shape = shape.turned()
        hintBar.hush()
        canvas.invalidate()
        updateHint()
    }

    private fun leave() {
        if (!changed) {
            finish()
            return
        }
        menuSheet.confirm("Leave without saving?", "Leave", "Stay") { finish() }
    }

    private fun saveCopy() {
        if (canSave) save(over = false) else hintBar.say("Nothing changed yet: crop, turn or flip first")
    }

    private fun save(over: Boolean) {
        val box = crop
        val stepsNow = steps.toList()
        val shownPreview = preview
        val go = {
            busy = true
            hintBar.hush()
            updateHint()
            val app = applicationContext
            var said = ""
            var savedId = item.id
            inBackground({
                val uri = GalleryStore.contentUri(item)
                // The photo at its full size; a copy may be smaller when the memory is short.
                var full = MediaOps.decodeFull(app, uri, requireUnsampled = true, maxPixels = MediaOps.EDIT_PIXELS)
                    ?.let { render(it, stepsNow, box) }
                var smaller = false
                if (full == null && !over) {
                    smaller = true
                    full = MediaOps.decodeFull(app, uri, COPY_SIDE, maxPixels = COPY_PIXELS)?.let { render(it, stepsNow, box) }
                }
                val done = editorSaveSource(overwrite = over, rendered = full) { shownPreview?.let { cropOf(it, box) } }
                try {
                    if (done == null) {
                        if (over) "couldn't prepare the photo at full size; save as a copy instead" else "not enough memory to save"
                    } else if (over) {
                        said = "Replaced the original"
                        MediaOps.saveOver(app, item, done)
                    } else {
                        val saved = MediaOps.saveCopy(app, item, done)
                        said = "Saved a copy in ${saved.folder.trimEnd('/')}: ${saved.name}" + if (smaller) " (smaller than the original)" else ""
                        savedId = saved.id
                        saved.error
                    }
                } finally {
                    if (done !== shownPreview) done?.recycle()
                }
            }) { answer ->
                busy = false
                updateHint()
                if (answer == null) {
                    setResult(RESULT_OK, Intent().putExtra(RESULT_SAID, said).putExtra(RESULT_ID, savedId))
                    finish()
                } else {
                    hintBar.say("Not saved: $answer")
                }
            }
        }
        if (!over) {
            go()
        } else if (!Actions.requestWrite(
                this, writeApproval, listOf(GalleryStore.contentUri(item)),
                onNo = { hintBar.say("Not saved: you didn't allow the change") }, onYes = go,
            )
        ) {
            hintBar.say("Not saved: Android refused the request")
        }
    }

    override fun onPause() {
        okHold.cancel()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            okHold.cancel()
        }
    }

    override fun onDestroy() {
        writeApproval.destroy()
        super.onDestroy()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        Actions.onWriteResult(this, writeApproval, requestCode, resultCode)
    }

    /** The same steps on the bigger picture; null when memory runs out. */
    private fun render(start: Bitmap, steps: List<Step>, box: CropBox?): Bitmap? {
        var current = start
        var result: Bitmap? = null
        try {
            for (step in steps) {
                val next = apply(current, step) ?: return null
                if (next !== current) current.recycle()
                current = next
            }
            result = cropOf(current, box)
            return result
        } catch (_: OutOfMemoryError) {
            return null
        } finally {
            if (current !== result) current.recycle()
        }
    }

    private fun cropOf(b: Bitmap, box: CropBox?): Bitmap? {
        box ?: return b
        return try {
            val x = (box.left * b.width).toInt().coerceIn(0, b.width - 1)
            val y = (box.top * b.height).toInt().coerceIn(0, b.height - 1)
            val w = (box.width * b.width).toInt().coerceIn(1, b.width - x)
            val h = (box.height * b.height).toInt().coerceIn(1, b.height - y)
            Bitmap.createBitmap(b, x, y, w, h)
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    private fun apply(b: Bitmap, step: Step): Bitmap? = try {
        val m = Matrix()
        when (step) {
            Step.RIGHT -> m.postRotate(90f)
            Step.LEFT -> m.postRotate(-90f)
            Step.FLIP_H -> m.postScale(-1f, 1f)
            Step.FLIP_V -> m.postScale(1f, -1f)
        }
        Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true)
    } catch (e: OutOfMemoryError) {
        null
    }

    /** Where the crop box lands after the picture under it is turned or flipped. */
    private fun moveBox(r: CropBox, step: Step): CropBox = when (step) {
        Step.RIGHT -> CropBox(1f - r.bottom, r.left, 1f - r.top, r.right)
        Step.LEFT -> CropBox(r.top, 1f - r.right, r.bottom, 1f - r.left)
        Step.FLIP_H -> CropBox(1f - r.right, r.top, 1f - r.left, r.bottom)
        Step.FLIP_V -> CropBox(r.left, 1f - r.bottom, r.right, 1f - r.top)
    }

    /** Draws the picture fitted to the screen, and the crop box over it. */
    private inner class EditCanvas(context: Context) : View(context) {
        private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val shade = Paint().apply { color = 0x99000000.toInt() }
        private val dest = RectF()
        private val r = RectF()
        private val edge = Paint().apply {
            style = Paint.Style.STROKE
        }
        private val handle = Paint(Paint.ANTI_ALIAS_FLAG)

        override fun onDraw(c: Canvas) {
            val bitmap = preview ?: return
            val inset = dp(8)
            val scale = minOf((width - inset) / bitmap.width.toFloat(), (height - inset) / bitmap.height.toFloat())
            val w = bitmap.width * scale
            val h = bitmap.height * scale
            val left = (width - w) / 2
            val top = (height - h) / 2
            dest.set(left, top, left + w, top + h)
            c.drawBitmap(bitmap, null, dest, picturePaint)
            val box = crop ?: return
            r.set(left + box.left * w, top + box.top * h, left + box.right * w, top + box.bottom * h)
            c.drawRect(dest.left, dest.top, dest.right, r.top, shade)
            c.drawRect(dest.left, r.bottom, dest.right, dest.bottom, shade)
            c.drawRect(dest.left, r.top, r.left, r.bottom, shade)
            c.drawRect(r.right, r.top, dest.right, r.bottom, shade)
            // A dark line under the blue one, so the box shows on any picture.
            edge.color = 0xFF000000.toInt()
            edge.strokeWidth = dp(6).toFloat()
            c.drawRect(r, edge)
            edge.color = Palette.ACCENT
            edge.strokeWidth = dp(3).toFloat()
            c.drawRect(r, edge)
            val knob = dp(6).toFloat()
            if (sizing) {
                // The corner (or, with a fixed shape, corners) the arrows pull on.
                handle.color = Palette.ACCENT
                c.drawCircle(r.right, r.bottom, knob, handle)
                if (shape.ratio != null) c.drawCircle(r.left, r.top, knob, handle)
            } else {
                // A cross in the middle: the arrows move the whole box.
                handle.color = 0xFFFFFFFF.toInt()
                handle.strokeWidth = dp(2).toFloat()
                c.drawLine(r.centerX() - knob, r.centerY(), r.centerX() + knob, r.centerY(), handle)
                c.drawLine(r.centerX(), r.centerY() - knob, r.centerX(), r.centerY() + knob, handle)
            }
        }
    }

    companion object {
        const val RESULT_SAID = "said"
        /** The saved photo: the new copy, or the original when that was replaced. */
        const val RESULT_ID = "saved_id"
        // the screen is 240x320: a preview of about 800 px is plenty, and light on a 1 GB phone
        private const val PREVIEW_SIDE = 800
        private const val PREVIEW_PIXELS = 1_000_000L
        private const val COPY_SIDE = 2048
        private const val COPY_PIXELS = 2048L * 2048L
        private const val NUDGE = 0.04f
        private const val MIN_CROP = 0.08f

        private const val X_ID = "id"
        private const val X_CROP = "crop"
        private const val X_MIME = "mime"
        private const val X_NAME = "name"
        private const val X_PATH = "path"
        private const val X_BUCKET = "bucket"
        private const val X_FOLDER = "folder"

        fun intentFor(context: Context, item: GalleryItem, crop: Boolean): Intent =
            Intent(context, EditActivity::class.java)
                .putExtra(X_ID, item.id)
                .putExtra(X_CROP, crop)
                .putExtra(X_MIME, item.mimeType)
                .putExtra(X_NAME, item.displayName)
                .putExtra(X_PATH, item.path)
                .putExtra(X_BUCKET, item.bucketId)
                .putExtra(X_FOLDER, item.folder)

        private fun itemFrom(intent: Intent) = GalleryItem(
            id = intent.getLongExtra(X_ID, -1),
            isVideo = false,
            addedAtMs = 0,
            durationMs = 0,
            sizeBytes = 0,
            width = 0,
            height = 0,
            bucketId = intent.getLongExtra(X_BUCKET, 0),
            folder = intent.getStringExtra(X_FOLDER).orEmpty(),
            path = intent.getStringExtra(X_PATH),
            mimeType = intent.getStringExtra(X_MIME) ?: "image/jpeg",
            displayName = intent.getStringExtra(X_NAME).orEmpty(),
        )
    }
}
