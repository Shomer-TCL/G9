package dev.g9.kit

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import java.util.Locale
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.prefs.NinePrefs
import life.furrer.nine.core.ui.dp

/** Photos and videos as cards, [GRID_COLUMNS] across, under section headers. It draws the few
 *  cards on the screen itself (no view per card) and asks [thumbnail] for each picture when it
 *  comes into view, so a list of thousands costs no more than a short one. */
class MediaGridView(context: Context) : View(context) {

    var thumbnail: (GalleryItem) -> Bitmap? = { null }
    var isMarked: (Long) -> Boolean = { false }

    /** While picking several, every card shows a tick box. */
    var selecting: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            describe()
            invalidate()
        }

    var grid: GalleryGrid = GalleryGrid(emptyList(), GRID_COLUMNS)
        private set
    var selectedIndex: Int = -1
        private set

    private val headerHeight = context.dp(24)
    private val gap = context.dp(GRID_GAP_DP)
    private val gutter = context.dp(GRID_GUTTER_DP)
    private val corner = context.dp(GRID_CORNER_DP).toFloat()
    private val outline = context.dp(2).toFloat()
    private var scroll = 0

    /** Each line's top, and at the end the height of everything. */
    private var tops = IntArray(1)
    private var sectionAtLine = emptyArray<String?>()

    private val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(13f)
        typeface = Typeface.DEFAULT_BOLD
    }
    private val countPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(12f)
        textAlign = Paint.Align.RIGHT
    }
    private val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(12f)
        typeface = Typeface.DEFAULT_BOLD
        color = 0xFFFFFFFF.toInt()
    }
    private val emptyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp(11f)
        textAlign = Paint.Align.CENTER
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val picturePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val card = RectF()
    private val cardRect = Rect()
    private val shape = Path()

    init {
        isFocusable = false
        updateTypography()
    }

    fun updateTypography() {
        val regular = if (NinePrefs.useMonospaceFont(context)) Typeface.MONOSPACE else Typeface.SANS_SERIF
        val bold = Typeface.create(regular, Typeface.BOLD)
        headerPaint.typeface = bold
        countPaint.typeface = regular
        badgePaint.typeface = bold
        emptyPaint.typeface = regular
        invalidate()
    }

    private fun sp(value: Float) = value * resources.displayMetrics.scaledDensity

    /** The side of one card, gaps included; 0 before the first layout. */
    private val cardSide: Int get() = gridCardSide(width, gutter, gap)
    private val cell: Int get() = cardSide + gap

    /** How many whole lines of cards fit: what a page key moves by. */
    val pageLines: Int get() = if (cell <= 0) 1 else (height / cell).coerceAtLeast(1)

    fun show(rows: List<GalleryRow>, selected: Int) {
        grid = GalleryGrid(rows, GRID_COLUMNS)
        measureLines()
        select(selected)
    }

    /** [atTop] puts the card's line, with its header, at the top: a jump to a section shows it. */
    fun select(index: Int, atTop: Boolean = false) {
        selectedIndex = if (grid.item(index) != null) index else grid.firstItem ?: -1
        if (atTop && selectedIndex >= 0) {
            val line = grid.line(selectedIndex)
            scroll = tops[if (line > 0 && grid.lines[line - 1].isHeader) line - 1 else line]
        }
        reveal()
        describe()
        invalidate()
    }

    /** Something about the cards changed (a tick, a thumbnail): draw them again. */
    fun refresh() {
        describe()
        invalidate()
    }

    /** Thumbnail results affect pixels only, not the accessibility description
     * or logical selection. Coalesced by the loader and next display frame. */
    fun refreshThumbnails() = postInvalidateOnAnimation()

    private fun measureLines() {
        val lines = grid.lines
        tops = IntArray(lines.size + 1)
        sectionAtLine = arrayOfNulls(lines.size)
        var section: String? = null
        for (i in lines.indices) {
            if (lines[i].isHeader) section = (grid.rows[lines[i].first] as GalleryRow.DayHeader).label
            sectionAtLine[i] = section
            tops[i + 1] = tops[i] + if (lines[i].isHeader) headerHeight else cell
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        measureLines()
        reveal()
    }

    /** Scrolls just enough to show the whole selected card, with its header when it is on the
     *  first line of a section. */
    private fun reveal() {
        if (height <= 0) return
        val line = grid.line(selectedIndex)
        if (selectedIndex >= 0 && line < grid.lines.size) {
            val withHeader = if (line > 0 && grid.lines[line - 1].isHeader) line - 1 else line
            if (tops[withHeader] < scroll) scroll = tops[withHeader]
            if (tops[line + 1] + gap > scroll + height) scroll = tops[line + 1] + gap - height
        }
        scroll = scroll.coerceIn(0, (tops.last() + gap - height).coerceAtLeast(0))
    }

    override fun onDraw(canvas: Canvas) {
        val lines = grid.lines
        if (lines.isEmpty() || cell <= 0) return
        var line = tops.binarySearch(scroll).let { if (it < 0) -it - 2 else it }.coerceIn(0, lines.lastIndex)
        while (line < lines.size && tops[line] - scroll < height) {
            val top = tops[line] - scroll
            if (lines[line].isHeader) drawHeader(canvas, grid.rows[lines[line].first] as GalleryRow.DayHeader, top) else drawCards(canvas, lines[line], top)
            line++
        }
        // Asked for after everything on screen, so one press down finds its pictures ready.
        lines.getOrNull(line)?.takeIf { !it.isHeader }?.let { next ->
            for (i in next.first..next.last) grid.item(i)?.let(thumbnail)
        }
    }

    private fun drawHeader(canvas: Canvas, header: GalleryRow.DayHeader, top: Int) {
        headerPaint.color = Palette.GRAY_DIM
        countPaint.color = Palette.GRAY_MUTED
        val side = gutter.toFloat()
        val base = top + headerHeight / 2f - (headerPaint.ascent() + headerPaint.descent()) / 2
        val count = if (header.count > 0) header.count.toString() else ""
        val room = (width - 3 * side - countPaint.measureText(count)).coerceAtLeast(0f)
        val label = TextUtils.ellipsize(header.label, headerPaint, room, TextUtils.TruncateAt.END)
        canvas.drawText(label, 0, label.length, side, base, headerPaint)
        canvas.drawText(count, width - side, base, countPaint)
    }

    private fun drawCards(canvas: Canvas, line: GalleryGrid.Line, top: Int) {
        for (i in line.first..line.last) {
            val item = grid.item(i) ?: continue
            val left = gutter + (i - line.first) * cell
            cardRect.set(left, top + gap, left + cardSide, top + gap + cardSide)
            card.set(cardRect)
            val picture = thumbnail(item)
            if (picture != null) {
                canvas.drawBitmap(picture, null, cardRect, picturePaint)
            } else {
                fill.color = Palette.SURFACE_ALT
                emptyPaint.color = Palette.GRAY_MUTED
                canvas.drawRoundRect(card, corner, corner, fill)
                canvas.drawText(
                    if (item.isVideo) "VIDEO" else item.mimeType.substringAfter('/').uppercase(Locale.ROOT).take(6),
                    card.centerX(), card.centerY(), emptyPaint,
                )
            }
            // Thin neutral border separates light photos from light cards;
            // the selected one is an unmistakable blue 2dp ring.
            stroke.color = Palette.DIVIDER
            stroke.strokeWidth = context.dp(1).toFloat()
            canvas.drawRoundRect(card, corner, corner, stroke)
            if (item.isVideo) drawVideoMark(canvas, item)
            if (selecting) drawTick(canvas, isMarked(item.id))
            if (i == selectedIndex) drawFocus(canvas)
        }
    }

    /** A play triangle and the length on a dark strip along the card's foot. */
    private fun drawVideoMark(canvas: Canvas, item: GalleryItem) {
        val height = badgePaint.fontSpacing + gap / 2f
        fill.color = 0xB3000000.toInt()
        shape.rewind()
        shape.addRoundRect(
            card.left, card.bottom - height, card.right, card.bottom,
            floatArrayOf(0f, 0f, 0f, 0f, corner, corner, corner, corner), Path.Direction.CW,
        )
        canvas.drawPath(shape, fill)
        val side = height * 0.5f
        val left = card.left + gap * 1.2f
        val middle = card.bottom - height / 2
        fill.color = 0xFFFFFFFF.toInt()
        shape.rewind()
        shape.moveTo(left, middle - side / 2)
        shape.lineTo(left + side, middle)
        shape.lineTo(left, middle + side / 2)
        shape.close()
        canvas.drawPath(shape, fill)
        if (item.durationMs > 0) {
            val base = middle - (badgePaint.ascent() + badgePaint.descent()) / 2
            val start = left + side + gap
            val room = (card.right - gap - start).coerceAtLeast(0f)
            val label = TextUtils.ellipsize(Format.duration((item.durationMs / 1000).toInt()), badgePaint, room, TextUtils.TruncateAt.END)
            canvas.drawText(label, 0, label.length, start, base, badgePaint)
        }
    }

    private fun drawTick(canvas: Canvas, marked: Boolean) {
        if (marked) {
            fill.color = 0x553D8BFF
            canvas.drawRoundRect(card, corner, corner, fill)
        }
        val radius = context.dp(11).toFloat()
        val x = card.right - radius - gap
        val y = card.top + radius + gap
        fill.color = if (marked) Palette.ACCENT else 0x99000000.toInt()
        canvas.drawCircle(x, y, radius, fill)
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = context.dp(2).toFloat()
        canvas.drawCircle(x, y, radius, stroke)
        if (marked) {
            shape.rewind()
            shape.moveTo(x - radius * 0.5f, y)
            shape.lineTo(x - radius * 0.1f, y + radius * 0.4f)
            shape.lineTo(x + radius * 0.5f, y - radius * 0.4f)
            canvas.drawPath(shape, stroke)
        }
    }

    private fun drawFocus(canvas: Canvas) {
        stroke.color = Palette.ACCENT
        stroke.strokeWidth = outline
        card.inset(outline / 2, outline / 2)
        canvas.drawRoundRect(card, corner, corner, stroke)
        // A thin light line inside, so the outline also shows on a blue picture.
        card.inset(outline / 2, outline / 2)
        stroke.color = 0xFFFFFFFF.toInt()
        stroke.strokeWidth = context.dp(1).toFloat()
        canvas.drawRoundRect(card, corner, corner, stroke)
    }

    /** Says which card is selected, for a screen reader. */
    private fun describe() {
        val item = grid.item(selectedIndex)
        contentDescription = if (item == null) {
            ""
        } else {
            listOfNotNull(
                item.displayName,
                if (item.isVideo) "video ${Format.duration((item.durationMs / 1000).toInt())}" else "photo",
                sectionAtLine.getOrNull(grid.line(selectedIndex)),
                if (!selecting) null else if (isMarked(item.id)) "ticked" else "not ticked",
            ).joinToString(", ")
        }
    }
}

/** [picture] cut to a square of [side] pixels with rounded corners on the screen's background, in
 *  two bytes a pixel: a screen of cards then costs a few hundred kilobytes. */
fun cardThumbnail(picture: Bitmap, side: Int, corner: Float, pageColor: Int, underColor: Int): Bitmap? {
    if (side <= 0 || picture.width <= 0 || picture.height <= 0) return null
    val source = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) ?: return null else picture
    val out = Bitmap.createBitmap(side, side, Bitmap.Config.RGB_565)
    val canvas = Canvas(out)
    canvas.drawColor(pageColor)
    val area = RectF(0f, 0f, side.toFloat(), side.toFloat())
    // Behind pictures with see-through parts.
    canvas.drawRoundRect(area, corner, corner, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = underColor })
    val scale = maxOf(side / source.width.toFloat(), side / source.height.toFloat())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
    paint.shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        setLocalMatrix(
            Matrix().apply {
                postScale(scale, scale)
                postTranslate((side - source.width * scale) / 2, (side - source.height * scale) / 2)
            },
        )
    }
    canvas.drawRoundRect(area, corner, corner, paint)
    return out
}
