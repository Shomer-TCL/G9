package com.shomer.gallery

import android.content.Context
import android.graphics.Bitmap
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.g9.kit.GalleryItem
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.dp

/** At most nine actual native cards. No hidden offscreen views or thumbnail work. */
internal class CategoryCardsView(context: Context) : LinearLayout(context) {
    var preview: (GalleryItem) -> Bitmap? = { null }
    var onOpen: (Int) -> Unit = {}
    private var cards = emptyList<CategoryCard>()
    var navigation = CategoryNavigation(0, 9)
        private set
    var selectedIndex = -1
        private set
    private var limited = false
    private var builtColumns = 0
    private val cells = ArrayList<Cell>()

    init {
        orientation = VERTICAL
        setPadding(context.dp(4), context.dp(2), context.dp(4), context.dp(3))
        isFocusable = false
    }

    fun show(newCards: List<CategoryCard>, density: Int, selectedName: String?, mayBeLimited: Boolean) {
        cards = newCards
        limited = mayBeLimited
        navigation = CategoryNavigation(cards.size, density)
        selectedIndex = navigation.select(selectedIndex, cards.indexOfFirst { it.name == selectedName }.takeIf { it >= 0 })
        if (builtColumns != navigation.columns) build()
        redraw()
    }

    fun select(index: Int) {
        selectedIndex = navigation.select(selectedIndex, index)
        redraw()
    }

    fun selected(): CategoryCard? = cards.getOrNull(selectedIndex)

    private fun build() {
        removeAllViews()
        cells.clear()
        builtColumns = navigation.columns
        repeat(builtColumns) {
            val row = LinearLayout(context)
            addView(row, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            repeat(builtColumns) {
                val cell = Cell(context)
                row.addView(cell, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
                    setMargins(context.dp(2), context.dp(2), context.dp(2), context.dp(2))
                })
                cells += cell
            }
        }
    }

    fun redraw() {
        val start = navigation.page(selectedIndex) * navigation.capacity
        cells.forEachIndexed { offset, cell ->
            val index = start + offset
            val card = cards.getOrNull(index)
            cell.visibility = if (card == null) View.INVISIBLE else View.VISIBLE
            if (card == null) {
                cell.thumbnail.setImageDrawable(null)
                cell.contentDescription = null
            } else {
                val selected = index == selectedIndex
                cell.isSelected = selected
                cell.background = Palette.cardBackground(cell, selected)
                cell.title.text = card.name
                cell.title.setTextColor(if (selected) Palette.FOCUS_TEXT else Palette.GRAY_DIM)
                cell.count.text = if (limited) "${card.count} shown" else "${card.count} items"
                cell.count.setTextColor(if (selected) Palette.FOCUS_TEXT else Palette.GRAY_MUTED)
                cell.thumbnail.setImageBitmap(preview(card.newest))
                cell.contentDescription = "Folder card: ${card.name}, ${card.count} items, ${navigation.columns} columns, page ${navigation.page(index) + 1} of ${navigation.pages}"
                cell.setOnClickListener { onOpen(index) }
            }
        }
    }

    private class Cell(context: Context) : LinearLayout(context) {
        val thumbnail = ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val title = TextView(context).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            maxLines = 2
            includeFontPadding = false
            ellipsize = TextUtils.TruncateAt.END
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val count = TextView(context).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            maxLines = 1
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        init {
            orientation = VERTICAL
            isFocusable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(3))
            addView(thumbnail, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            addView(title, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(count, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }
}
