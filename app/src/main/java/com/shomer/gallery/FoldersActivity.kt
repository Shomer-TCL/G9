package com.shomer.gallery

import android.content.Context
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
import dev.g9.kit.GalleryFolder
import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryRead
import dev.g9.kit.GalleryStore
import dev.g9.kit.dayText
import dev.g9.kit.THUMB_DP
import dev.g9.kit.THUMB_ROW_HEIGHT_DP
import dev.g9.kit.ThumbRowView
import dev.g9.kit.ThumbnailLoader
import dev.g9.kit.galleryCount
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import life.furrer.nine.core.settings.openNineSettings
import life.furrer.nine.core.ui.Dimens
import life.furrer.nine.core.ui.HintBar
import life.furrer.nine.core.ui.MenuItem
import life.furrer.nine.core.ui.MenuSheet
import life.furrer.nine.core.ui.NineActivity
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.TextRole
import life.furrer.nine.core.ui.applyRole
import life.furrer.nine.core.ui.RowBinder
import life.furrer.nine.core.ui.RowListView
import life.furrer.nine.core.ui.dp
import life.furrer.nine.core.util.ProviderWatcher
import life.furrer.nine.core.util.Reloader

/** Every folder that holds photos or videos, the most recently added-to first, each with its
 *  newest picture — then the trash, when anything is in it. */
class FoldersActivity : NineActivity() {

    private sealed interface Row {
        val selectionKey: FolderRowKey
        data class Folder(val folder: GalleryFolder, val mayBeLimited: Boolean) : Row {
            override val selectionKey get() = FolderRowKey.Folder(folder.bucketId)
        }
        data class Trash(val photos: Int, val videos: Int, val newest: GalleryItem?, val mayBeLimited: Boolean) : Row {
            override val selectionKey get() = FolderRowKey.Trash
        }
    }

    private class Loaded(
        val folders: List<GalleryFolder>,
        val trash: GalleryStore.FolderTallies,
        val trashNewest: GalleryItem?,
        val foldersMayBeLimited: Boolean,
        val trashMayBeLimited: Boolean,
    )

    private var rows: List<Row> = emptyList()
    private var loaded = false

    private lateinit var title: TextView
    private lateinit var status: TextView
    private lateinit var rowListView: RowListView
    private lateinit var hintBar: HintBar
    private lateinit var menuSheet: MenuSheet
    private lateinit var thumbs: ThumbnailLoader
    private lateinit var watcher: ProviderWatcher
    private val okHold = OkHold()


    private val reloader = Reloader(
        background = { loadFolders() },
        onResult = ::onLoaded,
    )

    /** Counts from two small columns, then only each folder's newest item in full (not every row). */
    private fun loadFolders(): Loaded? {
        val all = GalleryStore.tallyFolders(applicationContext, limit = GalleryStore.ALL_LIMIT) ?: return null
        val trash = GalleryStore.tallyFolders(applicationContext, trashed = true, limit = GalleryStore.ALL_LIMIT)
            ?: return null
        val folders = ArrayList<GalleryFolder>(all.folders.size)
        for (tally in all.folders) {
            val read = GalleryStore.load(applicationContext, bucketId = tally.bucketId, limit = 1)
            if (read !is GalleryRead.Available) return null
            // emptied since it was counted
            val newest = read.items.firstOrNull() ?: continue
            folders += GalleryFolder(tally.bucketId, newest.folder.ifBlank { "Other" }, tally.count, newest)
        }
        val trashNewest = if (trash.rows > 0) {
            val read = GalleryStore.load(applicationContext, trashed = true, limit = 1)
            if (read !is GalleryRead.Available) return null
            read.items.firstOrNull()
        } else {
            null
        }
        return Loaded(
            folders.sortedByDescending { it.newest.addedAtMs }, trash, trashNewest,
            galleryMayBeLimited(all.rows, GalleryStore.ALL_LIMIT),
            galleryMayBeLimited(trash.rows, GalleryStore.ALL_LIMIT),
        )
    }

    private val binder = object : RowBinder {
        override fun rowCount(): Int = rows.size
        override fun createRowView(context: Context): View = ThumbRowView(context)
        override fun bind(view: View, index: Int, selected: Boolean) {
            val rowView = view as ThumbRowView
            when (val row = rows[index]) {
                is Row.Folder -> rowView.bindRow(
                    row.folder.name,
                    "${galleryShownCount(row.folder.count.toString(), row.mayBeLimited)} · newest ${dayOf(row.folder.newest)}",
                    selected,
                    false,
                    thumbs.get(row.folder.newest),
                )
                is Row.Trash -> rowView.bindRow(
                    "Trash",
                    "${galleryShownCount(galleryCount(row.photos, row.videos), row.mayBeLimited)} · kept 30 days",
                    selected,
                    false,
                    row.newest?.let { thumbs.get(it) },
                )
            }
        }
        override fun rowHeight(index: Int): Int = THUMB_ROW_HEIGHT_DP
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        thumbs = ThumbnailLoader(this, dp(THUMB_DP)) { rowListView.refreshVisibleContent() }
        watcher = ProviderWatcher(this, GalleryStore.CHANGES) { reloader.request() }
        title = TextView(this).apply {
            applyRole(TextRole.TITLE)
            setPadding(dp(Dimens.SIDE_PADDING_DP), dp(8), dp(Dimens.SIDE_PADDING_DP), dp(6))
            text = "Folders"
        }
        rowListView = RowListView(this).apply { setBinder(binder) }
        status = TextView(this).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Palette.GRAY_DIM)
            text = "Loading…"
        }
        hintBar = HintBar(this)
        menuSheet = MenuSheet(this)
        val listArea = FrameLayout(this).apply {
            addView(rowListView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        setContentView(
            FrameLayout(this).apply {
                setBackgroundColor(Palette.BLACK)
                addView(
                    LinearLayout(this@FoldersActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(title)
                        addView(listArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                        addView(hintBar)
                    },
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                addView(menuSheet, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            },
        )
        hintBar.setSoftKeys("Menu", "Open", "Back")
    }

    override fun onResume() {
        super.onResume()
        if (!GalleryStore.hasAccess(this)) {
            clearFolders()
            finish()
            return
        }
        watcher.start()
        reloader.request()
    }

    override fun onPause() {
        okHold.cancel()
        super.onPause()
        watcher.stop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            okHold.cancel()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        thumbs.close()
    }

    private fun clearFolders() {
        okHold.cancel()
        menuSheet.hide()
        rows = emptyList()
        thumbs.rowOf = emptyMap()
        thumbs.clear()
        rowListView.notifyDataChanged()
    }

    private fun onLoaded(result: Loaded?) {
        if (isDestroyed || isFinishing) return
        if (!GalleryStore.hasAccess(this)) {
            clearFolders()
            finish()
            return
        }
        if (result == null) {
            clearFolders()
            loaded = true
            status.text = "Couldn't load photos or videos"
            status.visibility = View.VISIBLE
            return
        }
        val previousFocus = rows.getOrNull(rowListView.selectedIndex)?.selectionKey
        rows = result.folders.map { Row.Folder(it, result.foldersMayBeLimited) } +
            if (result.trash.rows > 0) {
                listOf(Row.Trash(
                    result.trash.folders.sumOf { it.photos }, result.trash.folders.sumOf { it.videos },
                    result.trashNewest, result.trashMayBeLimited,
                ))
            } else {
                emptyList()
            }
        loaded = true
        thumbs.rowOf = buildMap {
            rows.forEachIndexed { index, row ->
                val item = when (row) {
                    is Row.Folder -> row.folder.newest
                    is Row.Trash -> row.newest
                }
                item?.let { put(it.id, index) }
            }
        }
        rowListView.notifyDataChanged()
        focusInRefreshedFolders(previousFocus, rows.map { it.selectionKey })?.let(rowListView::setSelectedIndex)
        if (previousFocus != rows.getOrNull(rowListView.selectedIndex)?.selectionKey) okHold.cancel()
        thumbs.focusRow = rowListView.selectedIndex
        rowListView.refreshVisibleContent()
        status.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        if (rows.isEmpty()) status.text = "No photos or videos on this phone"
    }

    private fun dayOf(item: GalleryItem): String =
        dayText(Instant.ofEpochMilli(item.addedAtMs).atZone(ZoneId.systemDefault()).toLocalDate(), LocalDate.now())

    private fun open(row: Row?) {
        when (row) {
            is Row.Folder -> startActivity(BrowseActivity.intentFor(this, Scope.Folder(row.folder.bucketId, row.folder.name)))
            is Row.Trash -> startActivity(BrowseActivity.intentFor(this, Scope.Trash))
            null -> {}
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode) && event.repeatCount == 0) okHold.cancel()
        // After a held OK opened the menu, its further repeats must not choose a row there.
        if (isOk(keyCode) && okHold.swallows(event)) return true
        if (menuSheet.handleKeyDown(keyCode, event)) return true
        if (isOk(keyCode)) {
            // OK opens on release (onKeyUp); held, it opens the menu for the selected folder.
            if (okHold.down(event)) openMenu()
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> rowListView.moveSelection(-1)
            KeyEvent.KEYCODE_DPAD_DOWN -> rowListView.moveSelection(1)
            KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) openMenu()
            KeyEvent.KEYCODE_BACK -> finish()
            else -> return super.onKeyDown(keyCode, event)
        }
        thumbs.focusRow = rowListView.selectedIndex
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (okHold.up(event) && !menuSheet.isShowing) open(rows.getOrNull(rowListView.selectedIndex))
        return true
    }

    private fun openMenu() {
        val items = mutableListOf<MenuItem>()
        rows.getOrNull(rowListView.selectedIndex)?.let { row -> items += MenuItem("Open") { open(row) } }
        items += MenuItem("All photos and videos") { finish() }
        if (GalleryStore.hasPartialAccess(this)) {
            items += MenuItem("Choose which photos Gallery sees") { requestPermissions(GalleryStore.PERMISSIONS, 300) }
        }
        items += MenuItem("Shortcuts") { openShortcuts() }
        items += MenuItem("Settings") { openNineSettings() }
        menuSheet.show(items)
    }
}
