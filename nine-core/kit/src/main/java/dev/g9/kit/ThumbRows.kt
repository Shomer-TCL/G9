package dev.g9.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import kotlin.math.abs
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.dp

const val THUMB_HEADER_HEIGHT_DP = 24
const val THUMB_ROW_HEIGHT_DP = 58
const val THUMB_DP = 44

/** One list row with a thumbnail — a photo, a video, a folder — or a day header, built once and
 *  re-bound in place (RowListView re-binds every visible row on every key press, and a keypad
 *  phone's CPU notices allocations there). The thumbnail sits left, then a title line over a dim
 *  meta line. The selected row is lit and the rest sit back, as in every list of the suite. */
class ThumbRowView(context: Context) : LinearLayout(context) {
    private val header = TextView(context).apply {
        textSize = 11f
        includeFontPadding = false
        letterSpacing = 0.06f
        gravity = Gravity.CENTER
        setTextColor(Palette.GRAY_FAINT)
    }
    private val thumb = ImageView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply {
            cornerRadius = context.dp(8).toFloat()
            setColor(Palette.SURFACE_ALT)
        }
        clipToOutline = true
    }
    private val title = TextView(context).apply {
        textSize = 14f
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val meta = TextView(context).apply {
        textSize = 12f
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(Palette.GRAY_MUTED)
    }
    private val row = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(context.dp(6), 0, context.dp(8), 0)
        val size = context.dp(THUMB_DP)
        addView(thumb, LayoutParams(size, size))
        addView(
            LinearLayout(context).apply {
                orientation = VERTICAL
                setPadding(context.dp(8), 0, 0, 0)
                addView(title)
                addView(meta)
            },
            LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
    }

    private var boundKey: Any? = null

    init {
        orientation = VERTICAL
        addView(header, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(row, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            setMargins(context.dp(6), context.dp(2), context.dp(6), context.dp(2))
        })
    }

    fun bindHeader(label: String) {
        if (boundKey == label) return
        boundKey = label
        header.text = label
        header.visibility = VISIBLE
        row.visibility = GONE
    }

    /** [marked] shows a green tick in front of the title — `#`'s mark for sharing, sending or the
     *  trash. */
    fun bindRow(titleText: String, metaText: String, selected: Boolean, marked: Boolean, bitmap: Bitmap?) {
        val key = Bound(titleText, metaText, selected, marked, bitmap)
        if (boundKey == key) return
        boundKey = key
        header.visibility = GONE
        row.visibility = VISIBLE
        thumb.setImageBitmap(bitmap)
        thumb.alpha = 1f
        title.text = if (marked) "✓ $titleText" else titleText
        title.setTextColor(
            when {
                selected -> Palette.FOCUS_TEXT
                marked -> Palette.GREEN
                else -> Palette.GRAY_DIM
            },
        )
        meta.setTextColor(if (selected) Palette.FOCUS_TEXT else Palette.GRAY_MUTED)
        row.background = Palette.cardBackground(row, selected)
        title.setTypeface(title.typeface, if (selected) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
        meta.text = metaText
    }

    /** Bitmaps compare by identity, which is what a fresh thumbnail arriving should break. */
    private data class Bound(val title: String, val meta: String, val selected: Boolean, val marked: Boolean, val bitmap: Bitmap?)
}

/** Differs whenever the file behind [item] has changed. */
internal fun thumbnailStamp(item: GalleryItem): Long =
    ((item.modifiedAtMs * 31 + item.sizeBytes) * 31 + item.width) * 31 + item.height

/** Loads list thumbnails one at a time off the main thread, keeps the last [cacheSize] in memory,
 *  and calls [onLoaded] on the main thread when one arrives so the list can re-bind.
 *
 *  Holding Down through a long gallery asks for far more thumbnails than anyone looks at: a
 *  request whose row has since scrolled more than [windowRows] from [focusRow] is skipped when its
 *  turn comes, and asked for again if that row is shown again. */
class ThumbnailLoader(
    context: Context,
    private val sidePx: Int,
    private val cacheSize: Int = 80,
    private val windowRows: Int = 12,
    private val onLoaded: () -> Unit,
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val cache = LruCache<Long, Bitmap>(cacheSize)
    private val loading = HashSet<Long>()
    /** Files Android can't make a thumbnail of: asked once, not on every redraw. */
    private val failed = HashSet<Long>()
    /** Which version of each item's file its thumbnail is of. */
    private val stamps = HashMap<Long, Long>()
    private val epoch = ThumbnailEpoch()

    /** Which row each item is in, and which row is selected — read on the loader's thread. */
    @Volatile var rowOf: Map<Long, Int> = emptyMap()
    @Volatile var focusRow: Int = 0

    private var closed = false
    private var refreshPosted = false
    private val refresh = Runnable {
        refreshPosted = false
        if (!closed) onLoaded()
    }

    /** Several thumbnails typically finish together. Rebind only once per frame. */
    private fun signalLoaded() {
        if (!refreshPosted && !closed) {
            refreshPosted = true
            main.postDelayed(refresh, 16L)
        }
    }

    /** The cached thumbnail, or null after queueing a load for it. Main thread. */
    fun get(item: GalleryItem): Bitmap? = get(item, prepare = { it })

    /** The same, with [prepare] run on the loader's thread before it is kept (cutting it to size). */
    fun get(item: GalleryItem, prepare: (Bitmap) -> Bitmap?): Bitmap? {
        val stamp = thumbnailStamp(item)
        if (stamps.put(item.id, stamp) != stamp) {
            // The file changed since (turned, edited): its old picture is no longer right.
            cache.remove(item.id)
            failed.remove(item.id)
        }
        return get(item.id) { GalleryStore.thumbnail(appContext, item, sidePx)?.let(prepare) }
    }

    /** Whether the last try found no thumbnail for [key]. */
    fun hasFailed(key: Long): Boolean = key in failed

    fun get(key: Long, load: () -> Bitmap?): Bitmap? {
        cache.get(key)?.let { return it }
        if (closed || key in failed || !loading.add(key)) return null
        val stamp = stamps[key]
        val issued = epoch.snapshot()
        executor.execute {
            if (!epoch.isCurrent(issued)) return@execute
            val row = rowOf[key]
            val wanted = row == null || abs(row - focusRow) <= windowRows
            val bitmap = if (wanted) load() else null
            main.post {
                if (!epoch.isCurrent(issued)) return@post
                loading.remove(key)
                if (closed) return@post
                if (stamps[key] != stamp) {
                    // Changed while it was loading: ask again.
                    signalLoaded()
                    return@post
                }
                if (bitmap == null) {
                    if (wanted) {
                        failed.add(key)
                        signalLoaded()
                    } else {
                        // A key press may bring this skipped row back into the
                        // visible window while its queue entry is being removed.
                        // Prompt a rebind only if it is now wanted.
                        val currentRow = rowOf[key]
                        if (currentRow == null || abs(currentRow - focusRow) <= windowRows) signalLoaded()
                    }
                    return@post
                }
                cache.put(key, bitmap)
                signalLoaded()
            }
        }
        return null
    }

    fun peek(key: Long): Bitmap? = cache.get(key)

    /** Clears visible items and pending results without closing the loader for future reads. */
    fun clear() {
        epoch.invalidate()
        main.removeCallbacks(refresh)
        refreshPosted = false
        cache.evictAll()
        loading.clear()
        failed.clear()
        stamps.clear()
    }

    fun close() {
        closed = true
        clear()
        executor.shutdownNow()
    }
}
