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
import life.furrer.nine.core.ui.dp

/** Crops, turns and flips one photo, then saves it as a copy beside it or over it.
 *
 *  Every step is in the menu (left soft key, or OK). While a crop box is on, the D-pad moves the
 *  box, or changes its size in size mode (Right/Down bigger, Left/Up smaller). Back leaves, asking
 *  first when something changed. The screen shows a smaller copy; saving does the same steps
 *  again on the photo at up to [SAVE_SIDE] pixels a side (over it) or about [COPY_SIDE] (a copy). */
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
    private var crop: RectF? = null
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
        updateHint()
        val uri = GalleryStore.contentUri(item)
        Thread {
            val bitmap = MediaOps.decodeFull(applicationContext, uri, PREVIEW_SIDE, maxPixels = PREVIEW_PIXELS)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (bitmap == null) {
                    status.text = "Couldn't open this photo"
                } else {
                    preview = bitmap
                    status.visibility = View.GONE
                    canvas.invalidate()
                }
                updateHint()
            }
        }.start()
    }

    private val changed get() = steps.isNotEmpty() || crop != null

    private fun updateHint() {
        hintBar.setText(
            when {
                busy -> "saving…"
                crop != null && sizing -> "✥ size the box · menu ‹ soft key"
                crop != null -> "✥ move the box · menu ‹ soft key"
                else -> "menu ‹ soft key · back ›"
            },
        )
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode) && event.repeatCount == 0) okHold.cancel()
        // After a held OK opened the menu, its further repeats must not choose a row there.
        if (isOk(keyCode) && okHold.swallows(event)) return true
        if (editorMenuKeyDown(keyCode == KeyEvent.KEYCODE_BACK, event.repeatCount, event.isCanceled) {
                menuSheet.handleKeyDown(keyCode, event)
            }) return true
        if (busy) return true
        if (isOk(keyCode)) {
            // OK opens the menu on release (onKeyUp), or as soon as it is held.
            if (okHold.down(event)) openMenu()
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) openMenu()
            KeyEvent.KEYCODE_DPAD_LEFT -> nudge(-1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> nudge(1, 0)
            KeyEvent.KEYCODE_DPAD_UP -> nudge(0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> nudge(0, 1)
            KeyEvent.KEYCODE_BACK -> leave()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (okHold.up(event) && !menuSheet.isShowing && !busy) openMenu()
        return true
    }

    /** Moves the crop box, or in size mode grows or shrinks it from its far corner. */
    private fun nudge(dx: Int, dy: Int) {
        val box = crop ?: return
        if (sizing) {
            box.right = resizeCropEdge(box.left, box.right, dx * NUDGE, MIN_CROP)
            box.bottom = resizeCropEdge(box.top, box.bottom, dy * NUDGE, MIN_CROP)
        } else {
            val mx = (dx * NUDGE).coerceIn(-box.left, 1f - box.right)
            val my = (dy * NUDGE).coerceIn(-box.top, 1f - box.bottom)
            box.offset(mx, my)
        }
        canvas.invalidate()
    }

    private fun openMenu() {
        if (preview == null) {
            menuSheet.show(listOf(MenuItem("Close") { finish() }))
            return
        }
        val rows = mutableListOf<MenuItem>()
        if (crop == null) {
            rows += MenuItem("Crop") { startCrop(square = false) }
            rows += MenuItem("Crop square") { startCrop(square = true) }
        } else {
            rows += MenuItem(if (sizing) "Move the box" else "Size the box") {
                sizing = !sizing
                updateHint()
            }
            rows += MenuItem("Make it square") { makeSquare() }
            rows += MenuItem("Remove the crop") {
                crop = null
                canvas.invalidate()
                updateHint()
            }
        }
        rows += MenuItem("Rotate right") { addStep(Step.RIGHT) }
        rows += MenuItem("Rotate left") { addStep(Step.LEFT) }
        rows += MenuItem("Flip side to side") { addStep(Step.FLIP_H) }
        rows += MenuItem("Flip upside down") { addStep(Step.FLIP_V) }
        if (changed) {
            rows += MenuItem("Save as a copy") { save(over = false) }
            rows += MenuItem("Save over the original…") {
                menuSheet.confirm("Replace the original photo? This can't be undone.", "Replace") { save(over = true) }
            }
            rows += MenuItem("Undo all changes") {
                steps.clear()
                crop = null
                preview = null
                recreateSafely()
            }
        }
        rows += MenuItem(if (changed) "Leave without saving…" else "Close") { leave() }
        menuSheet.show(rows)
    }

    private fun recreateSafely() {
        status.visibility = View.VISIBLE
        status.text = "Loading…"
        val uri = GalleryStore.contentUri(item)
        Thread {
            val bitmap = MediaOps.decodeFull(applicationContext, uri, PREVIEW_SIDE, maxPixels = PREVIEW_PIXELS)
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                preview = bitmap
                status.visibility = if (bitmap == null) View.VISIBLE else View.GONE
                if (bitmap == null) status.text = "Couldn't open this photo"
                canvas.invalidate()
                updateHint()
            }
        }.start()
    }

    private fun startCrop(square: Boolean) {
        crop = RectF(0.1f, 0.1f, 0.9f, 0.9f)
        sizing = false
        if (square) makeSquare()
        canvas.invalidate()
        updateHint()
    }

    /** Makes the box square on the photo (not as parts), keeping its top-left corner. */
    private fun makeSquare() {
        val box = crop ?: return
        val bitmap = preview ?: return
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        var side = minOf(box.width() * w, box.height() * h)
        side = minOf(side, (1f - box.left) * w, (1f - box.top) * h)
        box.right = box.left + side / w
        box.bottom = box.top + side / h
        canvas.invalidate()
    }

    private fun addStep(step: Step) {
        val bitmap = preview ?: return
        val turned = apply(bitmap, step) ?: run {
            hintBar.setText("not enough memory for that")
            return
        }
        if (turned !== bitmap) bitmap.recycle()
        preview = turned
        steps += step
        crop = crop?.let { moveBox(it, step) }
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

    private fun save(over: Boolean) {
        val box = crop?.let { RectF(it) }
        val stepsNow = steps.toList()
        val shownPreview = preview
        val go = {
            busy = true
            updateHint()
            inBackground({
                // Save over keeps the photo's full size; a copy is made at about COPY_SIDE, which a 1 GB phone affords
                val full = MediaOps.decodeFull(
                    applicationContext, GalleryStore.contentUri(item), if (over) SAVE_SIDE else COPY_SIDE,
                    requireUnsampled = over, maxPixels = if (over) MediaOps.EDIT_PIXELS else COPY_PIXELS,
                )
                val done = editorSaveSource(overwrite = over, rendered = full?.let { render(it, stepsNow, box) }) {
                    shownPreview?.let { cropOf(it, box) }
                }
                try {
                    if (done == null) {
                        if (over) "couldn't prepare the original at full size; save as a copy" else "not enough memory to save"
                    } else if (over) {
                        MediaOps.saveOver(applicationContext, item, done)
                    } else {
                        MediaOps.saveCopy(applicationContext, item, done)
                    }
                } finally {
                    if (done !== shownPreview) done?.recycle()
                }
            }) { answer ->
                busy = false
                if (answer == null) {
                    setResult(RESULT_OK, Intent().putExtra(RESULT_SAID, if (over) "saved over the original" else "saved as a copy"))
                    finish()
                } else {
                    hintBar.setText(answer)
                }
            }
        }
        if (!over) {
            go()
        } else if (!Actions.requestWrite(this, writeApproval, listOf(GalleryStore.contentUri(item)), go)) {
            hintBar.setText("Android refused the request")
        }
    }

    @Deprecated("Deprecated in Java")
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
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        Actions.onWriteResult(this, writeApproval, requestCode, resultCode)
    }

    /** The same steps on the bigger picture; null when memory runs out. */
    private fun render(start: Bitmap, steps: List<Step>, box: RectF?): Bitmap? {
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

    private fun cropOf(b: Bitmap, box: RectF?): Bitmap? {
        box ?: return b
        return try {
            val x = (box.left * b.width).toInt().coerceIn(0, b.width - 1)
            val y = (box.top * b.height).toInt().coerceIn(0, b.height - 1)
            val w = (box.width() * b.width).toInt().coerceIn(1, b.width - x)
            val h = (box.height() * b.height).toInt().coerceIn(1, b.height - y)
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
    private fun moveBox(r: RectF, step: Step): RectF = when (step) {
        Step.RIGHT -> RectF(1f - r.bottom, r.left, 1f - r.top, r.right)
        Step.LEFT -> RectF(r.top, 1f - r.right, r.bottom, 1f - r.left)
        Step.FLIP_H -> RectF(1f - r.right, r.top, 1f - r.left, r.bottom)
        Step.FLIP_V -> RectF(r.left, 1f - r.bottom, r.right, 1f - r.top)
    }

    /** Draws the picture fitted to the screen, and the crop box over it. */
    private inner class EditCanvas(context: Context) : View(context) {
        private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val shade = Paint().apply { color = 0x99000000.toInt() }
        private val dest = RectF()
        private val r = RectF()
        private val edge = Paint().apply {
            style = Paint.Style.STROKE
            strokeWidth = dp(2).toFloat()
        }

        override fun onDraw(c: Canvas) {
            val bitmap = preview ?: return
            val scale = minOf(width / bitmap.width.toFloat(), height / bitmap.height.toFloat())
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
            edge.color = Palette.ACCENT
            c.drawRect(r, edge)
        }
    }

    companion object {
        const val RESULT_SAID = "said"
        // the screen is 240x320: a preview of about 800 px is plenty, and light on a 1 GB phone
        private const val PREVIEW_SIDE = 800
        private const val PREVIEW_PIXELS = 1_000_000L
        private const val SAVE_SIDE = 4096
        private const val COPY_SIDE = 2048
        private const val COPY_PIXELS = 2048L * 2048L
        private const val NUDGE = 0.04f
        private const val MIN_CROP = 0.08f

        private const val X_ID = "id"
        private const val X_MIME = "mime"
        private const val X_NAME = "name"
        private const val X_PATH = "path"
        private const val X_BUCKET = "bucket"
        private const val X_FOLDER = "folder"

        fun intentFor(context: Context, item: GalleryItem): Intent =
            Intent(context, EditActivity::class.java)
                .putExtra(X_ID, item.id)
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
