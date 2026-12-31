package com.shomer.gallery

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.AnimatedImageDrawable
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.OperationCanceledException
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import com.shomer.gallery.dpad.OkHold
import com.shomer.gallery.dpad.PressKey
import com.shomer.gallery.dpad.SlideshowExitPress
import com.shomer.gallery.dpad.isOk
import dev.g9.kit.Format
import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryRow
import dev.g9.kit.GalleryStore
import dev.g9.kit.ZoomImageView
import dev.g9.kit.buildGroupedRows
import dev.g9.kit.galleryMeta
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import life.furrer.nine.core.settings.openNineSettings
import life.furrer.nine.core.ui.Dimens
import life.furrer.nine.core.ui.HintBar
import life.furrer.nine.core.ui.MenuItem
import life.furrer.nine.core.ui.MenuSheet
import life.furrer.nine.core.ui.NineActivity
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.dp

private const val SEEK_MS = 10_000
private const val TICK_MS = 500L
private const val EXTERNAL_OPEN_ERROR = "Can't open this file. Try opening it again from the original app."

/** One photo or video full screen on black.
 *
 *  Opened from the grid, it walks the same cards in the same order (all, a folder, or the trash).
 *  The arrows step to the previous or next one, or pan while zoomed in; the number keys zoom,
 *  turn, crop, share and trash (listed on the Shortcuts page, [G9Application]). OK plays or pauses
 *  a video, and opens the menu on a photo. A slideshow stops on any key. Opened by another app
 *  with a single photo or video, it shows just that one. */
class ViewerActivity : NineActivity() {
    private val writeApproval = WriteApproval()

    /** What's on screen: a gallery item (with its place in the list), or another app's file. */
    private sealed interface Shown {
        val uri: Uri
        val isVideo: Boolean
        val mimeType: String

        data class Item(val item: GalleryItem) : Shown {
            override val uri: Uri get() = GalleryStore.contentUri(item)
            override val isVideo get() = item.isVideo
            override val mimeType get() = item.mimeType
        }

        data class External(override val uri: Uri, override val isVideo: Boolean, override val mimeType: String, val name: String, val size: Long) : Shown
    }

    private val main = Handler(Looper.getMainLooper())
    private val decoder = Executors.newSingleThreadExecutor()
    // Still images can be replaced while metadata and file actions must keep their own FIFO.
    private val stillDecoder = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, LinkedBlockingQueue<Runnable>(1),
    )
    @Volatile private var stillEpoch = 0L

    private fun invalidateStillDecode() {
        stillEpoch++
        stillDecoder.queue.clear()
    }
    private val externalMetadataCancellation = CancellationSignal()

    private var scope: Scope = Scope.All
    private var items: List<GalleryItem> = emptyList()
    private var loadedListMayBeLimited = false
    private var index = -1
    private var shown: Shown? = null
    private var videoReady = false
    private var detailsShown = false
    /** Which showing ([ViewerLifetime.selection]) already has its closer decode asked for. */
    private var sharpenedSelection: Any? = null
    private val lifetime = ViewerLifetime()

    private lateinit var image: ZoomImageView
    private lateinit var video: VideoView
    private lateinit var status: TextView
    private lateinit var details: TextView
    private lateinit var hintBar: HintBar
    private lateinit var menuSheet: MenuSheet
    private lateinit var renameBox: RenameBox
    private val okHold = OkHold()
    private val slideshowExitPress = SlideshowExitPress()
    private lateinit var fileMenu: FileMenu

    private var slideshowOn = false
    private val slideshow = object : Runnable {
        override fun run() {
            if (!slideshowOn) return
            nextPhoto()?.let { showAt(it) } ?: stopSlideshow()
            if (slideshowOn) main.postDelayed(this, Prefs.slideshowSeconds(this@ViewerActivity) * 1000L)
        }
    }

    private val ticker = object : Runnable {
        override fun run() {
            updateHint()
            if (videoReady && video.isPlaying) main.postDelayed(this, TICK_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        image = ZoomImageView(this)
        video = VideoView(this).apply {
            visibility = View.GONE
            setOnPreparedListener { player ->
                if (isDestroyed || isFinishing || shown?.isVideo != true) return@setOnPreparedListener
                if (shown is Shown.Item && !GalleryStore.hasAccess(this@ViewerActivity)) {
                    showLibraryUnavailable()
                    return@setOnPreparedListener
                }
                videoReady = true
                image.visibility = View.GONE
                showStatus(null)
                player.isLooping = false
                if (lifetime.canStartAutomatically(isFinishing, isDestroyed)) {
                    if (Prefs.autoplay(this@ViewerActivity)) start() else seekTo(1)
                    startTicker()
                }
                updateHint()
            }
            setOnCompletionListener { updateHint() }
            setOnErrorListener { _, what, extra ->
                Log.w("G9", "video playback failed: $what/$extra")
                videoReady = false
                visibility = View.GONE
                image.visibility = View.VISIBLE
                showStatus(if (shown is Shown.External) EXTERNAL_OPEN_ERROR else "Can't play this video on this phone")
                updateHint()
                true
            }
        }
        status = TextView(this).apply {
            textSize = 14f
            includeFontPadding = false
            setPadding(dp(12), dp(8), dp(12), dp(8))
            gravity = Gravity.CENTER
            // On the black photo stage in either look.
            setTextColor(0xFFCCCCCC.toInt())
            setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt())
        }
        details = TextView(this).apply {
            textSize = 12f
            includeFontPadding = false
            setTextColor(0xFFFFFFFF.toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(0xE6161B22.toInt()) // media overlay always dark for legibility
                setStroke(dp(1), 0xFF3A4350.toInt())
            }
            setPadding(dp(Dimens.SIDE_PADDING_DP), dp(8), dp(Dimens.SIDE_PADDING_DP), dp(8))
            visibility = View.GONE
        }
        hintBar = HintBar(this)
        menuSheet = MenuSheet(this)
        renameBox = RenameBox(this)
        fileMenu = FileMenu(
            this, writeApproval, menuSheet, renameBox,
            say = hintBar::say, currentIds = { listOfNotNull((shown as? Shown.Item)?.item?.id) },
        ) { reloadList() }
        val stage = FrameLayout(this).apply {
            setBackgroundColor(0xFF000000.toInt())
            val full = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addView(image, full)
            addView(video, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
            addView(status, FrameLayout.LayoutParams(full))
            addView(details, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply {
                setMargins(dp(8), dp(8), dp(8), 0)
            })
        }
        setContentView(
            FrameLayout(this).apply {
                setBackgroundColor(Palette.BLACK)
                addView(
                    LinearLayout(this@ViewerActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                        addView(hintBar)
                    },
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                addView(renameBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                addView(menuSheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            },
        )

        if (intent.action == Intent.ACTION_VIEW) {
            val uri = intent.data
            if (uri != null && uri.scheme == ContentResolver.SCHEME_CONTENT) openExternal(uri)
            else {
                showStatus(EXTERNAL_OPEN_ERROR)
                updateHint()
            }
        } else {
            openFromList(Scope.from(intent), intent.getLongExtra(EXTRA_ITEM_ID, 0L))
        }
    }

    override fun onResume() {
        super.onResume()
        lifetime.resume()
        if (intent.action != Intent.ACTION_VIEW && !GalleryStore.hasAccess(this)) {
            showLibraryUnavailable()
        } else {
            updateHint()
        }
    }

    override fun onPause() {
        fileMenu.cancelFolderRequest()
        okHold.cancel()
        renameBox.cancelKeyPress()
        slideshowExitPress.cancel()
        lifetime.pause()
        super.onPause()
        if (videoReady && video.isPlaying) video.pause()
        main.removeCallbacks(ticker)
        stopSlideshow()
        updateHint()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            if (::fileMenu.isInitialized) fileMenu.cancelFolderRequest()
            okHold.cancel()
            if (::renameBox.isInitialized) renameBox.cancelKeyPress()
            slideshowExitPress.cancel()
        }
    }

    override fun onDestroy() {
        lifetime.pause()
        writeApproval.destroy()
        super.onDestroy()
        main.removeCallbacks(ticker)
        externalMetadataCancellation.cancel()
        invalidateStillDecode()
        stillDecoder.shutdownNow()
        decoder.shutdownNow()
        video.stopPlayback()
    }

    /** Tells the list which item was last on screen, so it lands there on return. */
    override fun finish() {
        (shown as? Shown.Item)?.let { setResult(RESULT_OK, Intent().putExtra(RESULT_ITEM_ID, it.item.id)) }
        super.finish()
    }

    // ── Opening ─────────────────────────────────────────────────────────────────────────────

    private fun openFromList(listScope: Scope, itemId: Long) {
        scope = listScope
        showStatus("Loading…")
        val appContext = applicationContext
        decoder.execute {
            val result = listScope.load(appContext)
            main.post {
                if (isDestroyed || isFinishing) return@post
                val loaded = result.itemsIfAllowed(GalleryStore.hasAccess(this)) ?: run {
                    showLibraryUnavailable()
                    return@post
                }
                items = inGridOrder(loaded)
                loadedListMayBeLimited = galleryMayBeLimited(loaded.size, listScope.queryLimit) ||
                    (listScope as? Scope.Category)?.recentLimited == true
                val at = items.indexOfFirst { it.id == itemId }
                if (at < 0) {
                    showStatus(missingGalleryItemStatus(loadedListMayBeLimited))
                    updateHint()
                } else {
                    showAt(at)
                    if (intent.getBooleanExtra(EXTRA_SLIDESHOW, false) &&
                        lifetime.canStartAutomatically(isFinishing, isDestroyed)
                    ) startSlideshow()
                }
            }
        }
    }

    /** The order the cards stand in, so the next photo is the next card. */
    private fun inGridOrder(loaded: List<GalleryItem>): List<GalleryItem> =
        buildGroupedRows(loaded, Prefs.group(this), LocalDate.now()).mapNotNull { (it as? GalleryRow.Item)?.item }

    private fun openExternal(uri: Uri) {
        showStatus("Loading…")
        updateHint()
        val suppliedType = intent.type
        decoder.execute {
            val external = try {
                val type = suppliedType ?: optionalExternalMetadata { contentResolver.getType(uri) }.orEmpty()
                var name = uri.lastPathSegment.orEmpty()
                var size = 0L
                optionalExternalMetadata<Unit> {
                    contentResolver.query(
                        uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                        null, null, null, externalMetadataCancellation,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                            if (nameIndex >= 0) cursor.getString(nameIndex)?.let { name = it }
                            if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
                        }
                        Unit
                    }
                }
                Shown.External(uri, type.startsWith("video/", ignoreCase = true), type, name, size)
            } catch (_: OperationCanceledException) {
                return@execute
            } catch (_: SecurityException) {
                null
            }
            main.post {
                if (isDestroyed || isFinishing) return@post
                if (external != null) show(external) else {
                    showStatus(EXTERNAL_OPEN_ERROR)
                    updateHint()
                }
            }
        }
    }

    /** Metadata columns are optional; inability to read them need not prevent viewing the file. */
    private inline fun <T> optionalExternalMetadata(read: () -> T?): T? =
        readOptionalMetadata(isCancellation = { it is OperationCanceledException }) {
            externalMetadataCancellation.throwIfCanceled()
            read()
        }

    private fun showAt(at: Int) {
        index = at
        show(Shown.Item(items[at]))
    }

    private fun show(next: Shown) {
        invalidateStillDecode()
        lifetime.showNewSelection()
        shown = next
        main.removeCallbacks(ticker)
        if (videoReady || video.visibility == View.VISIBLE) video.stopPlayback()
        videoReady = false
        video.visibility = View.GONE
        image.visibility = View.VISIBLE
        image.show(null)
        renderDetails()
        if (next.isVideo) {
            // The still first, so there's a picture while the player gets ready.
            loadStill(next) { GalleryStore.thumbnail(applicationContext, next.uri, longestSide())?.let { android.graphics.drawable.BitmapDrawable(resources, it) } }
            showStatus(null)
            video.visibility = View.VISIBLE
            try {
                video.setVideoURI(next.uri)
            } catch (_: SecurityException) {
                video.visibility = View.GONE
                showStatus(if (next is Shown.External) EXTERNAL_OPEN_ERROR else "Can't play this video on this phone")
            }
        } else {
            showStatus(null)
            loadStill(next) { GalleryStore.decodeForViewing(applicationContext, next.uri, longestSide() * 2) }
        }
        updateHint()
    }

    private fun loadStill(
        forShown: Shown,
        onPicture: (android.graphics.drawable.Drawable) -> Unit = image::show,
        onNone: () -> Unit = {
            if (!forShown.isVideo) showStatus(if (forShown is Shown.External) EXTERNAL_OPEN_ERROR else "Can't open this picture")
        },
        load: () -> android.graphics.drawable.Drawable?) {
        val selection = lifetime.selection
        invalidateStillDecode()
        val epoch = stillEpoch
        stillDecoder.execute {
            if (epoch != stillEpoch) return@execute
            val picture = load()
            main.post {
                if (isDestroyed || isFinishing || lifetime.selection != selection || videoReady) return@post
                if (forShown is Shown.Item && !GalleryStore.hasAccess(this)) {
                    showLibraryUnavailable()
                    return@post
                }
                if (picture == null) {
                    onNone()
                } else {
                    onPicture(picture)
                }
            }
        }
    }

    private fun showLibraryUnavailable() {
        invalidateStillDecode()
        lifetime.showNewSelection()
        loadedListMayBeLimited = false
        items = emptyList()
        index = -1
        shown = null
        writeApproval.complete(false)
        menuSheet.hide()
        if (renameBox.isOpen) renameBox.close()
        stopSlideshow()
        main.removeCallbacks(ticker)
        video.stopPlayback()
        videoReady = false
        video.visibility = View.GONE
        image.show(null)
        image.visibility = View.VISIBLE
        detailsShown = false
        details.text = ""
        renderDetails()
        showStatus("Couldn't load photos or videos")
        updateHint()
    }

    private fun longestSide(): Int = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)

    private fun showStatus(text: String?) {
        status.text = text.orEmpty()
        status.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    // ── Details ─────────────────────────────────────────────────────────────────────────────

    private fun renderDetails() {
        details.visibility = if (detailsShown) View.VISIBLE else View.GONE
        if (!detailsShown) return
        details.text = when (val current = shown) {
            is Shown.Item -> itemDetails(current.item)
            is Shown.External -> listOfNotNull(
                current.name.takeIf { it.isNotBlank() },
                current.mimeType.takeIf { it.isNotBlank() },
                current.size.takeIf { it > 0 }?.let { Format.fileSize(it) },
                "opened from another app",
            ).joinToString("\n")
            null -> ""
        }
    }

    private fun itemDetails(item: GalleryItem): String {
        val date = Instant.ofEpochMilli(item.addedAtMs).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.getDefault()))
        return listOfNotNull(
            item.displayName.takeIf { it.isNotBlank() },
            "added $date",
            if (item.isVideo) "video, ${Format.duration((item.durationMs / 1000).toInt())}" else "photo",
            galleryMeta(item),
            trashExpiry(item.expiresAtMs, System.currentTimeMillis()).takeIf { it.isNotEmpty() },
            item.path,
        ).joinToString("\n")
    }

    // ── Moving and controls ─────────────────────────────────────────────────────────────────

    /** -1 the card before, +1 the one after. */
    private fun step(direction: Int) {
        fileMenu.cancelFolderRequest()
        if (shown !is Shown.Item || items.isEmpty()) return
        viewerStep(index, items.size, direction, loadedListMayBeLimited, { hintBar.hush(); showAt(it) }) { hintBar.say(it) }
    }

    private fun togglePlay() {
        if (!videoReady) return
        if (video.isPlaying) video.pause() else video.start()
        startTicker()
    }

    private fun seek(deltaMs: Int) {
        if (!videoReady) return
        video.seekTo((video.currentPosition + deltaMs).coerceIn(0, video.duration.coerceAtLeast(0)))
        updateHint()
    }

    private fun startTicker() {
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    private fun updateHint() {
        val position = if (shown is Shown.Item && items.isNotEmpty()) "${index + 1} of ${items.size}" else ""
        hintBar.setText(
            when {
                shown == null -> ""
                slideshowOn -> "$position · slideshow, any key stops"
                videoReady -> "${Format.duration(video.currentPosition / 1000)} / ${Format.duration(video.duration / 1000)}"
                image.isZoomed -> "${image.zoomLabel} · 1 out · 2 fit · 3 in"
                else -> position
            },
        )
        hintBar.setSoftKeys(
            if (shown == null) "" else "Menu",
            when {
                videoReady && !slideshowOn -> if (video.isPlaying) "Pause" else "Play"
                // On a photo OK opens the menu too, which the left label says already.
                else -> ""
            },
            if (image.isZoomed) "Zoom out" else "Back",
        )
    }

    // ── Zoom ────────────────────────────────────────────────────────────────────────────────

    private fun zoom(change: ZoomImageView.() -> Boolean, atEnd: String) {
        if (shown?.isVideo == true) {
            hintBar.say("Videos can't be zoomed")
            return
        }
        if (!image.hasPicture) return
        hintBar.hush()
        if (!image.change()) hintBar.say(atEnd)
        sharpenIfClose()
    }

    /** The first picture fits the screen; from the second zoom step on a finer one is worth its
     *  memory. Asked for once per showing. */
    private fun sharpenIfClose() {
        val current = shown ?: return
        val selection = lifetime.selection
        if (image.zoomStep < SHARPEN_STEP || sharpenedSelection == selection) return
        sharpenedSelection = selection
        loadStill(
            current,
            // A moving picture (GIF) keeps playing as it is.
            onPicture = { if (it !is AnimatedImageDrawable) image.sharpen(it) },
            onNone = {},
        ) {
            GalleryStore.decodeForViewing(applicationContext, current.uri, CLOSE_UP_PX)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The name box takes OK and the menu key itself; typing and Back go on to it.
        if (!menuSheet.isShowing && renameBox.intercept(event, menuSheet)) return true
        // A slideshow stops on any key; the rest of that same press must not act on the viewer.
        val key = PressKey(event)
        if (slideshowExitPress.consume(key, up = event.action == KeyEvent.ACTION_UP)) return true
        if (slideshowOn) {
            if (event.action == KeyEvent.ACTION_DOWN && !event.isCanceled) {
                slideshowExitPress.begin(key)
                okHold.cancel()
                stopSlideshow()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** The keys here are listed for the user on the Shortcuts page ([G9Application]). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode) && event.repeatCount == 0) okHold.cancel()
        // After a held OK opened the menu, its further repeats must not choose a row there.
        if (isOk(keyCode) && okHold.swallows(event)) return true
        if (menuSheet.handleKeyDown(keyCode, event)) return true
        if (renameBox.isOpen) return super.onKeyDown(keyCode, event)
        if (isOk(keyCode)) {
            // OK acts on release (onKeyUp); held, it opens the menu, also while a video plays.
            if (okHold.down(event)) {
                openMenu()
                updateHint()
            }
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) openMenu()
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (image.isZoomed) {
                    val panStep = image.panStep()
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> image.pan(panStep, 0f)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> image.pan(-panStep, 0f)
                        KeyEvent.KEYCODE_DPAD_UP -> image.pan(0f, panStep)
                        KeyEvent.KEYCODE_DPAD_DOWN -> image.pan(0f, -panStep)
                    }
                    updateHint()
                } else {
                    val towardsNewer = keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_UP
                    // A successful step renders its own hint; at a boundary keep the specific message.
                    step(if (towardsNewer) -1 else 1)
                }
                return true
            }
            KeyEvent.KEYCODE_4 -> { step(-1); return true }
            KeyEvent.KEYCODE_6 -> { step(1); return true }
            KeyEvent.KEYCODE_1 -> zoom({ zoomOut() }, "The whole picture is showing")
            KeyEvent.KEYCODE_2 -> zoom({ fit() || !isZoomed }, "")
            KeyEvent.KEYCODE_3 -> zoom({ zoomIn() }, "That's as close as it goes")
            KeyEvent.KEYCODE_5 -> if (event.repeatCount == 0) share()
            KeyEvent.KEYCODE_7 -> if (event.repeatCount == 0) rotate(clockwise = false)
            KeyEvent.KEYCODE_9 -> if (event.repeatCount == 0) rotate(clockwise = true)
            KeyEvent.KEYCODE_8 -> if (event.repeatCount == 0) photoToChange("cropped")?.let { edit(it, crop = true) }
            KeyEvent.KEYCODE_0 -> if (event.repeatCount == 0) remove()
            KeyEvent.KEYCODE_POUND -> if (event.repeatCount == 0) toggleDetails()
            KeyEvent.KEYCODE_STAR -> if (event.repeatCount == 0) startSlideshow()
            KeyEvent.KEYCODE_BACK -> when (
                viewerBackAction(event.repeatCount, event.isCanceled, image.isZoomed, detailsShown)
            ) {
                ViewerBackAction.IGNORE -> return true
                ViewerBackAction.EXIT_ZOOM -> image.toggleZoom()
                ViewerBackAction.HIDE_DETAILS -> {
                    detailsShown = false
                    renderDetails()
                }
                ViewerBackAction.CLOSE -> finish()
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        updateHint()
        return true
    }

    /** A short OK plays or pauses a video, and opens the menu on anything else. */
    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (okHold.up(event) && !menuSheet.isShowing && !renameBox.isOpen) {
            if (videoReady) togglePlay() else openMenu()
            updateHint()
        }
        return true
    }

    // ── Slideshow ───────────────────────────────────────────────────────────────────────────

    /** The next photo after the current one, wrapping round; videos are skipped. */
    private fun nextPhoto(): Int? {
        if (items.isEmpty()) return null
        for (k in 1..items.size) {
            val i = (index + k) % items.size
            if (!items[i].isVideo) return i
        }
        return null
    }

    private fun startSlideshow() {
        if (shown !is Shown.Item || items.none { !it.isVideo }) {
            hintBar.say("There are no photos here for a slideshow")
            return
        }
        if (shown?.isVideo == true) nextPhoto()?.let { showAt(it) }
        if (image.isZoomed) image.toggleZoom()
        detailsShown = false
        renderDetails()
        slideshowOn = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.removeCallbacks(slideshow)
        main.postDelayed(slideshow, Prefs.slideshowSeconds(this) * 1000L)
        updateHint()
    }

    private fun stopSlideshow() {
        if (!slideshowOn) return
        slideshowOn = false
        main.removeCallbacks(slideshow)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        updateHint()
    }

    // ── Menu and actions ────────────────────────────────────────────────────────────────────

    private fun openMenu() {
        fileMenu.cancelFolderRequest()
        val current = shown ?: return
        val rows = mutableListOf<MenuItem>()
        if (current.isVideo && videoReady) {
            rows += MenuItem(if (video.isPlaying) "Pause" else "Play", key = "OK") { togglePlay() }
            rows += MenuItem("Back 10 seconds") { seek(-SEEK_MS) }
            rows += MenuItem("Forward 10 seconds") { seek(SEEK_MS) }
        }
        if (!current.isVideo && image.hasPicture) {
            rows += if (image.isZoomed) {
                MenuItem("Zoom out", key = "2") { image.toggleZoom(); updateHint() }
            } else {
                MenuItem("Zoom in", key = "3") { image.toggleZoom(); sharpenIfClose(); updateHint() }
            }
        }
        val editable = current is Shown.Item && scope != Scope.Trash
        if (current is Shown.Item && editable && !current.isVideo) {
            val item = current.item
            rows += MenuItem("Crop", key = "8") { edit(item, crop = true) }
            rows += MenuItem("Edit (turn, flip)") { edit(item, crop = false) }
            rows += MenuItem("Rotate right", key = "9") { rotate(clockwise = true) }
            rows += MenuItem("Rotate left", key = "7") { rotate(clockwise = false) }
        }
        rows += MenuItem("Share", key = "5") { share() }
        if (current is Shown.Item && scope == Scope.Trash) {
            rows += MenuItem("Restore") { request { Actions.requestTrash(this, listOf(current.uri), trash = false) } }
            rows += MenuItem("Delete for good…", key = "0") { remove() }
        } else if (current is Shown.Item || (isMediaStoreUri(current.uri) && Actions.HAS_TRASH)) {
            rows += MenuItem(if (Actions.HAS_TRASH) "Move to trash…" else "Delete…", key = "0") { remove() }
        }
        rows += MenuItem(if (detailsShown) "Hide details" else "Details", key = "#") { toggleDetails() }
        if (current is Shown.Item && editable) {
            val item = current.item
            if (!item.isVideo) {
                rows += MenuItem("Slideshow", key = "*") { startSlideshow() }
                rows += MenuItem("Set as wallpaper…") { fileMenu.wallpaper(item) }
            }
            rows += MenuItem("Rename…") { fileMenu.rename(item) }
            rows += MenuItem("Copy to…") { fileMenu.copyTo(listOf(item)) }
            rows += MenuItem("Move to…") { fileMenu.moveTo(listOf(item)) }
        }
        rows += MenuItem("Shortcuts") { openShortcuts() }
        rows += MenuItem("Settings") { openNineSettings() }
        rows += MenuItem(if (current is Shown.Item) "Back to the list" else "Close") { finish() }
        menuSheet.show(rows)
    }

    private fun toggleDetails() {
        detailsShown = !detailsShown
        renderDetails()
    }

    private fun share() {
        val current = shown ?: return
        val result = Actions.share(this, listOf(current.uri), listOf(current.mimeType))
        val problem = if (result == ShareLaunch.DENIED && current is Shown.External) {
            "Can't share this from here: open it again in the app it came from"
        } else {
            Actions.shareProblem(result)
        }
        problem?.let(hintBar::say)
    }

    /** The photo on screen when it can be changed; otherwise says why it can't be [done]. */
    private fun photoToChange(done: String): GalleryItem? {
        val current = shown ?: return null
        when {
            current.isVideo -> hintBar.say("Videos can't be $done")
            current is Shown.External -> hintBar.say("This was opened from another app: open it from the Gallery to change it")
            scope == Scope.Trash -> hintBar.say("Restore it from the trash first")
            else -> return (current as? Shown.Item)?.item
        }
        return null
    }

    private fun edit(item: GalleryItem, crop: Boolean) {
        fileMenu.cancelFolderRequest()
        @Suppress("DEPRECATION")
        startActivityForResult(EditActivity.intentFor(this, item, crop), REQUEST_EDIT)
    }

    private fun rotate(clockwise: Boolean) {
        photoToChange("turned")?.let { item -> fileMenu.rotate(item, clockwise) { reshow() } }
    }

    /** The delete key and menu row. Someone always asks first: Android's own prompt when it
     *  shows, and when the gallery may change files directly ([Actions.canWriteDirect]) we do. */
    private fun remove() {
        val current = shown ?: return
        val what = if (current.isVideo) "this video" else "this photo"
        val uris = listOf(current.uri)
        when {
            current is Shown.Item && scope == Scope.Trash ->
                ask("Delete $what for good? This can't be undone.", "Delete") { Actions.requestDelete(this, uris) }
            current is Shown.External && !(isMediaStoreUri(current.uri) && Actions.HAS_TRASH) ->
                hintBar.say("This was opened from another app: delete it there")
            Actions.HAS_TRASH -> ask("Move $what to the trash?", "Move to trash") { Actions.requestTrash(this, uris, trash = true) }
            current is Shown.Item -> deleteNow(current.item)
        }
    }

    private fun ask(question: String, yes: String, launch: () -> Boolean) {
        if (Actions.canWriteDirect(this)) menuSheet.confirm(question, yes) { request(launch) } else request(launch)
    }

    private fun deleteNow(item: GalleryItem) {
        menuSheet.confirm("Delete this for good? Android 10 has no trash.", "Delete") {
            inBackground({ if (MediaOps.deleteNow(this, listOf(item)) == 1) null else "Couldn't delete it" }) { answer ->
                if (answer == null) removeCurrent("Deleted") else hintBar.say(answer)
            }
        }
    }

    /** Shows the current photo again from its file (after a turn or an edit). */
    private fun reshow() {
        (shown as? Shown.Item)?.let { show(it) }
    }

    /** Loads the list again after a rename, move or edit, staying on the same item; if it left
     *  this list (moved out of the folder), the neighbour takes its place. */
    private fun reloadList() {
        val current = (shown as? Shown.Item)?.item ?: return
        val request = lifetime.startRead()
        val listScope = scope
        val appContext = applicationContext
        decoder.execute {
            val result = listScope.load(appContext)
            main.post {
                if (isDestroyed || isFinishing) return@post
                val hasAccess = GalleryStore.hasAccess(this)
                if (!hasAccess) {
                    showLibraryUnavailable()
                    return@post
                }
                if (!lifetime.owns(request)) return@post
                val loaded = result.itemsIfAllowed(hasAccess) ?: run {
                    showLibraryUnavailable()
                    return@post
                }
                loadedListMayBeLimited = galleryMayBeLimited(loaded.size, listScope.queryLimit) ||
                    (listScope as? Scope.Category)?.recentLimited == true
                val ordered = inGridOrder(loaded)
                val at = ordered.indexOfFirst { it.id == current.id }
                if (at >= 0) {
                    items = ordered
                    index = at
                    val fresh = ordered[at]
                    if (fresh != current) {
                        shown = Shown.Item(fresh)
                        renderDetails()
                    }
                } else if (loaded.isEmpty()) {
                    shown = null
                    super.finish()
                } else {
                    items = ordered
                    showAt(index.coerceAtMost(ordered.size - 1))
                }
                updateHint()
            }
        }
    }

    private fun isMediaStoreUri(uri: Uri) = uri.authority == MediaStore.AUTHORITY

    private fun request(launch: () -> Boolean) {
        if (!launch()) hintBar.say("Android refused the request; nothing changed")
    }

    /** After a confirmed trash, restore or delete the item leaves this list. */
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (Actions.onWriteResult(this, writeApproval, requestCode, resultCode)) return
        if (requestCode == REQUEST_EDIT) {
            if (resultCode == RESULT_OK) {
                hintBar.say(data?.getStringExtra(EditActivity.RESULT_SAID) ?: "Saved")
                reshow()
                reloadList()
            }
            return
        }
        if (requestCode !in setOf(Actions.REQUEST_TRASH, Actions.REQUEST_RESTORE, Actions.REQUEST_DELETE)) return
        if (resultCode != RESULT_OK) {
            hintBar.say(if (Actions.notDone > 0) changedText(requestCode, 1, 1) else "Nothing changed: you didn't allow it")
            return
        }
        removeCurrent(changedText(requestCode, 1, 0))
    }

    /** The item left this list: show the next one (or the one before the last), or go back when
     *  none is left. */
    private fun removeCurrent(said: String) {
        val current = shown
        if (current !is Shown.Item) {
            super.finish()
            return
        }
        items = items.filterIndexed { i, _ -> i != index }
        if (items.isEmpty()) {
            shown = null
            super.finish()
            return
        }
        showAt(index.coerceAtMost(items.size - 1))
        hintBar.say(said)
    }

    companion object {
        private const val EXTRA_ITEM_ID = "item_id"
        private const val EXTRA_SLIDESHOW = "slideshow"
        private const val REQUEST_EDIT = 600
        private const val SHARPEN_STEP = 2
        /** Some 8 MB for a 4:3 photo; the phone has 1 GB. */
        private const val CLOSE_UP_PX = 1600
        const val RESULT_ITEM_ID = "item_id"

        fun intentFor(context: Context, scope: Scope, itemId: Long, slideshow: Boolean = false): Intent =
            scope.putInto(Intent(context, ViewerActivity::class.java))
                .putExtra(EXTRA_ITEM_ID, itemId)
                .putExtra(EXTRA_SLIDESHOW, slideshow)
    }
}
