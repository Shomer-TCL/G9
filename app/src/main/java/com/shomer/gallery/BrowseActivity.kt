package com.shomer.gallery

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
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
import dev.g9.kit.GalleryRead
import dev.g9.kit.GalleryMarks
import dev.g9.kit.GalleryRow
import dev.g9.kit.GalleryStore
import dev.g9.kit.THUMB_DP
import dev.g9.kit.THUMB_HEADER_HEIGHT_DP
import dev.g9.kit.THUMB_ROW_HEIGHT_DP
import dev.g9.kit.ThumbRowView
import dev.g9.kit.ThumbnailLoader
import dev.g9.kit.buildGalleryRows
import dev.g9.kit.galleryCount
import dev.g9.kit.galleryDayJump
import dev.g9.kit.galleryMeta
import dev.g9.kit.galleryTitle
import java.time.LocalDate
import life.furrer.nine.core.settings.openNineSettings
import life.furrer.nine.core.ui.Dimens
import life.furrer.nine.core.ui.HintBar
import life.furrer.nine.core.ui.MenuItem
import life.furrer.nine.core.ui.MenuSheet
import life.furrer.nine.core.ui.NineActivity
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.PermissionScreen
import life.furrer.nine.core.ui.RowBinder
import life.furrer.nine.core.ui.RowListView
import life.furrer.nine.core.ui.dp
import life.furrer.nine.core.util.ProviderWatcher
import life.furrer.nine.core.util.Reloader

private const val REQUEST_MEDIA = 300

/** A list of photos and videos — all of them (the launcher entry), one folder, or the trash —
 *  newest first under day headers, one row each with its thumbnail. It follows MediaStore live:
 *  a photo just taken, or one a messenger saved, shows up without leaving the screen. */
class BrowseActivity : NineActivity() {
    private val writeApproval = WriteApproval()

    private lateinit var scope: Scope
    private var rows: List<GalleryRow> = emptyList()
    private var byId: Map<Long, GalleryItem> = emptyMap()
    private val marks = GalleryMarks()
    private var loaded = false
    private var readUnavailable = false
    private var mayBeLimited = false
    /** The item to land on after the next load: the one the viewer was showing when it closed. */
    private val viewerReturn = ViewerReturnSelection()

    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var status: TextView
    private lateinit var rowListView: RowListView
    private lateinit var hintBar: HintBar
    private lateinit var menuSheet: MenuSheet
    private lateinit var permissionScreen: PermissionScreen
    private lateinit var thumbs: ThumbnailLoader
    private lateinit var watcher: ProviderWatcher

    private lateinit var renameBox: RenameBox
    private val okHold = OkHold()
    private lateinit var fileMenu: FileMenu

    private val reloader = Reloader(background = { scope.load(applicationContext) }, onResult = ::onLoaded)

    private val binder = object : RowBinder {
        override fun rowCount(): Int = rows.size
        override fun createRowView(context: Context): View = ThumbRowView(context)
        override fun bind(view: View, index: Int, selected: Boolean) {
            val rowView = view as ThumbRowView
            when (val row = rows[index]) {
                is GalleryRow.DayHeader -> rowView.bindHeader(row.label)
                is GalleryRow.Item -> rowView.bindRow(
                    galleryTitle(row.item),
                    meta(row.item),
                    selected,
                    marks.isMarked(row.item.id),
                    thumbs.get(row.item),
                )
            }
        }
        override fun rowHeight(index: Int): Int = if (rows[index] is GalleryRow.DayHeader) THUMB_HEADER_HEIGHT_DP else THUMB_ROW_HEIGHT_DP
        override fun isSelectable(index: Int): Boolean = rows[index].isSelectable()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope = Scope.from(intent)
        thumbs = ThumbnailLoader(this, dp(THUMB_DP)) { rowListView.notifyDataChanged() }
        watcher = ProviderWatcher(this, GalleryStore.CHANGES) { reloader.request() }

        title = TextView(this).apply {
            textSize = 18f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Palette.WHITE)
            setPadding(dp(Dimens.SIDE_PADDING_DP), dp(10), dp(Dimens.SIDE_PADDING_DP), 0)
            text = scope.title
        }
        subtitle = TextView(this).apply {
            textSize = 12f
            maxLines = 1
            setTextColor(Palette.GRAY_MUTED)
            setPadding(dp(Dimens.SIDE_PADDING_DP), 0, dp(Dimens.SIDE_PADDING_DP), dp(6))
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
        renameBox = RenameBox(this)
        fileMenu = FileMenu(
            this, writeApproval, menuSheet, renameBox,
            say = { hintBar.setText(it) }, currentIds = { chosen().map { it.id } },
        ) {
            marks.clear()
            reloader.request()
        }
        permissionScreen = PermissionScreen(this).apply {
            onGrant = { requestPermissions(GalleryStore.PERMISSIONS, REQUEST_MEDIA) }
            onLeave = { finish() }
        }
        val listArea = FrameLayout(this).apply {
            addView(rowListView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(subtitle)
            addView(listArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(hintBar)
        }
        setContentView(
            FrameLayout(this).apply {
                setBackgroundColor(Palette.BLACK)
                val full = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                addView(column, full)
                addView(renameBox, FrameLayout.LayoutParams(full))
                addView(menuSheet, FrameLayout.LayoutParams(full))
                addView(permissionScreen, FrameLayout.LayoutParams(full))
            },
        )
        render()
    }

    override fun onResume() {
        super.onResume()
        if (!GalleryStore.hasAccess(this)) {
            showAccessRequired()
            return
        }
        permissionScreen.hide()
        watcher.start()
        reloader.request()
    }

    override fun onPause() {
        fileMenu.cancelFolderRequest()
        okHold.cancel()
        renameBox.cancelKeyPress()
        super.onPause()
        watcher.stop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) {
            if (::fileMenu.isInitialized) fileMenu.cancelFolderRequest()
            okHold.cancel()
            if (::renameBox.isInitialized) renameBox.cancelKeyPress()
        }
    }

    override fun onDestroy() {
        writeApproval.destroy()
        super.onDestroy()
        thumbs.close()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // onResume follows the permission dialog and loads if access was granted.
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (Actions.onWriteResult(this, writeApproval, requestCode, resultCode)) return
        when (requestCode) {
            Actions.REQUEST_TRASH, Actions.REQUEST_RESTORE, Actions.REQUEST_DELETE -> {
                if (resultCode == RESULT_OK) {
                    marks.clear()
                    hintBar.setText(
                        when (requestCode) {
                            Actions.REQUEST_TRASH -> "moved to the trash"
                            Actions.REQUEST_RESTORE -> "restored"
                            else -> "deleted"
                        },
                    )
                }
                reloader.request()
            }
            REQUEST_VIEWER -> viewerReturn.set(data?.getLongExtra(ViewerActivity.RESULT_ITEM_ID, 0L))
        }
    }

    private fun showAccessRequired() {
        watcher.stop()
        clearGallery(unavailable = false)
        permissionScreen.show(galleryReadAccessCopy(Build.VERSION.SDK_INT))
    }

    private fun clearGallery(unavailable: Boolean) {
        okHold.cancel()
        mayBeLimited = false
        menuSheet.hide()
        if (renameBox.isOpen) renameBox.close()
        writeApproval.complete(false)
        rows = emptyList()
        byId = emptyMap()
        marks.clear()
        thumbs.rowOf = emptyMap()
        thumbs.clear()
        loaded = unavailable
        readUnavailable = unavailable
        rowListView.notifyDataChanged()
        render()
    }

    private fun onLoaded(result: GalleryRead) {
        if (isDestroyed || isFinishing) return
        val hasAccess = GalleryStore.hasAccess(this)
        if (!hasAccess) {
            showAccessRequired()
            return
        }
        val items = result.itemsIfAllowed(hasAccess)
        if (items == null) {
            clearGallery(unavailable = true)
            return
        }
        if (readUnavailable) loaded = false
        readUnavailable = false
        val oldSelection = selectedItem()?.id
        mayBeLimited = galleryMayBeLimited(items.size, scope.queryLimit)
        rows = buildGalleryRows(items, LocalDate.now())
        byId = items.associateBy { it.id }
        marks.retainAll(byId.keys)
        val rowOf = rows.withIndex().mapNotNull { (i, row) -> (row as? GalleryRow.Item)?.let { it.item.id to i } }.toMap()
        thumbs.rowOf = rowOf
        val firstLoad = !loaded
        loaded = true
        rowListView.notifyDataChanged()
        val keep = viewerReturn.resolve(reloader.isStale, oldSelection, rowOf.keys)
        val keepRow = keep?.let { rowOf[it] }
        when {
            keepRow != null -> rowListView.setSelectedIndex(keepRow)
            firstLoad -> rowListView.selectFirstSelectable()
        }
        if (oldSelection != selectedItem()?.id) okHold.cancel()
        render()
    }

    private fun meta(item: GalleryItem): String =
        if (scope == Scope.Trash) "${trashExpiry(item.expiresAtMs, System.currentTimeMillis())} · ${galleryMeta(item)}" else galleryMeta(item)

    private fun selectedItem(): GalleryItem? = (rows.getOrNull(rowListView.selectedIndex) as? GalleryRow.Item)?.item

    /** The marked ones if any, else the selected one. */
    private fun chosen(): List<GalleryItem> =
        if (marks.size > 0) marks.resolve(byId) else listOfNotNull(selectedItem())

    private fun render() {
        thumbs.focusRow = rowListView.selectedIndex
        subtitle.text = when {
            !loaded || readUnavailable -> ""
            marks.size > 0 -> "${marks.size} marked"
            else -> {
                val count = galleryCount(byId.values) +
                    if (scope == Scope.All && GalleryStore.hasPartialAccess(this)) " you allowed G9 to see" else ""
                galleryShownCount(count, mayBeLimited)
            }
        }
        subtitle.visibility = if (subtitle.text.isEmpty()) View.GONE else View.VISIBLE
        val readStatus = galleryBrowseStatus(loaded, rows.isNotEmpty(), readUnavailable, scope == Scope.Trash)
        status.text = readStatus.orEmpty()
        status.visibility = if (readStatus == null) View.GONE else View.VISIBLE
        hintBar.setText(
            when {
                !loaded || rows.isEmpty() -> "menu ‹ soft key · back ›"
                marks.size > 0 -> "${marks.size} marked · menu ‹ soft key · back › unmarks"
                else -> "ok open · menu ‹ soft key · back ›"
            },
        )
    }

    // ── Keys ────────────────────────────────────────────────────────────────────────────────

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The name box takes OK and the menu key itself; typing and Back go on to it.
        if (!menuSheet.isShowing && renameBox.intercept(event, menuSheet)) return true
        return super.dispatchKeyEvent(event)
    }

    /** Only moving, opening and going back have keys; everything else is in the menu (the left
     *  soft key, which NineActivity turns into MENU). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode) && event.repeatCount == 0) okHold.cancel()
        // After a held OK opened the menu, its further repeats must not choose a row there.
        if (isOk(keyCode) && okHold.swallows(event)) return true
        if (permissionScreen.handleKeyDown(keyCode)) return true
        if (menuSheet.handleKeyDown(keyCode, event)) return true
        if (renameBox.isOpen) return super.onKeyDown(keyCode, event)
        if (isOk(keyCode)) {
            // OK opens on release (onKeyUp); held, it opens the menu for the selected picture.
            if (okHold.down(event)) {
                openMenu()
                render()
            }
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                fileMenu.cancelFolderRequest()
                rowListView.moveSelection(if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
            }
            // Left/Right jump to the first picture of the newer/older day, so a long list
            // doesn't need one press per row.
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                fileMenu.cancelFolderRequest()
                val direction = if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                galleryDayJump(rows, rowListView.selectedIndex, direction)?.let(rowListView::setSelectedIndex)
            }
            KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) openMenu()
            KeyEvent.KEYCODE_BACK -> {
                handleBrowseBack(
                    event.repeatCount, event.isCanceled, marks.size > 0,
                    cancelFolder = fileMenu::cancelFolderRequest,
                    clearMarks = {
                        marks.clear()
                        rowListView.notifyDataChanged()
                    },
                    close = ::finish,
                )
            }
            else -> return super.onKeyDown(keyCode, event)
        }
        render()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (okHold.up(event) && !menuSheet.isShowing && !renameBox.isOpen) {
            selectedItem()?.let { openViewer(it) }
            render()
        }
        return true
    }

    // ── Actions ─────────────────────────────────────────────────────────────────────────────

    private fun openViewer(item: GalleryItem, slideshow: Boolean = false) {
        fileMenu.cancelFolderRequest()
        @Suppress("DEPRECATION") // Activity's own result API: the suite uses no AndroidX.
        startActivityForResult(ViewerActivity.intentFor(this, scope, item.id, slideshow), REQUEST_VIEWER)
    }

    /** Android 10: no trash, so G9 asks first and then deletes for good. */
    private fun deleteNow(items: List<GalleryItem>) {
        val what = if (items.size == 1) "this" else "these ${items.size}"
        menuSheet.confirm("Delete $what for good? Android 10 has no trash.", "Delete") {
            inBackground({
                val n = MediaOps.deleteNow(this, items)
                if (n == items.size) null else "deleted $n of ${items.size}"
            }) { answer ->
                hintBar.setText(answer ?: "deleted")
                marks.clear()
                reloader.request()
            }
        }
    }

    /** Android's own delete prompt confirms when it shows; when G9 may delete directly
     *  ([Actions.canWriteDirect]) it asks first itself. */
    private fun deleteForGood(items: List<GalleryItem>) {
        if (!Actions.canWriteDirect(this)) {
            request { Actions.requestDelete(this, uris(items)) }
            return
        }
        val what = if (items.size == 1) "this" else "these ${items.size}"
        menuSheet.confirm("Delete $what for good?", "Delete") { request { Actions.requestDelete(this, uris(items)) } }
    }

    private fun openFolders() {
        // From a folder or the trash, the folders screen is already behind this one.
        if (scope == Scope.All) startActivity(Intent(this, FoldersActivity::class.java)) else finish()
    }

    private fun openMenu() {
        fileMenu.cancelFolderRequest()
        val items = mutableListOf<MenuItem>()
        val chosen = chosen()
        val count = if (marks.size > 0) " ${marks.size} marked" else ""
        selectedItem()?.let { item -> items += MenuItem("Open") { openViewer(item) } }
        if (chosen.isNotEmpty()) {
            items += MenuItem("Share$count") { share(chosen) }
            if (scope == Scope.Trash) {
                items += MenuItem("Restore$count") { request { Actions.requestTrash(this, uris(chosen), trash = false) } }
                items += MenuItem("Delete for good$count…") { deleteForGood(chosen) }
            } else {
                if (Actions.HAS_TRASH) {
                    items += MenuItem("Move to trash$count…") { request { Actions.requestTrash(this, uris(chosen), trash = true) } }
                } else {
                    items += MenuItem("Delete$count…") { deleteNow(chosen) }
                }
                items += MenuItem("Copy$count to…") { fileMenu.copyTo(chosen) }
                items += MenuItem("Move$count to…") { fileMenu.moveTo(chosen) }
            }
        }
        val single = selectedItem()?.takeIf { marks.size == 0 && scope != Scope.Trash }
        if (single != null) {
            items += MenuItem("Rename…") { fileMenu.rename(single) }
            if (!single.isVideo) {
                items += MenuItem("Rotate right") { fileMenu.rotate(single, clockwise = true) }
                items += MenuItem("Rotate left") { fileMenu.rotate(single, clockwise = false) }
                items += MenuItem("Edit (crop, flip)") { startActivity(EditActivity.intentFor(this, single)) }
                items += MenuItem("Set as wallpaper…") { fileMenu.wallpaper(single) }
            }
        }
        if (scope != Scope.Trash && byId.values.any { !it.isVideo }) {
            items += MenuItem("Slideshow") { selectedItem()?.let { openViewer(it, slideshow = true) } }
        }
        selectedItem()?.let { item ->
            val anchor = item.id
            val shouldMark = !marks.isMarked(anchor)
            items += MenuItem(if (shouldMark) "Mark" else "Unmark") {
                refreshAfterMark(setGalleryMark(marks, byId, anchor, shouldMark))
            }
            items += MenuItem("Mark this day") {
                refreshAfterMark(markGalleryDay(marks, rows, anchor))
            }
        }
        if (marks.size > 0) {
            items += MenuItem("Clear marks") {
                marks.clear()
                rowListView.notifyDataChanged()
                render()
            }
        }
        if (scope != Scope.Trash) items += MenuItem("Folders and trash") { openFolders() }
        if (GalleryStore.hasPartialAccess(this)) {
            items += MenuItem("Choose which photos G9 sees") { requestPermissions(GalleryStore.PERMISSIONS, REQUEST_MEDIA) }
        }
        items += MenuItem("Settings") { openNineSettings() }
        menuSheet.show(items)
    }

    private fun refreshAfterMark(anchorPresent: Boolean) {
        if (!anchorPresent) {
            hintBar.setText("that item is no longer in this list")
            return
        }
        rowListView.notifyDataChanged()
        render()
    }

    private fun uris(items: List<GalleryItem>) = items.map(GalleryStore::contentUri)

    private fun share(items: List<GalleryItem>) {
        when (Actions.share(this, uris(items), items.map { it.mimeType })) {
            ShareLaunch.OPENED -> Unit
            ShareLaunch.NO_HANDLER -> hintBar.setText("no app on this phone takes these")
            ShareLaunch.DENIED -> hintBar.setText("Android couldn't share these items")
        }
    }

    private fun request(launch: () -> Boolean) {
        if (!launch()) hintBar.setText("Android refused the request")
    }

    companion object {
        private const val REQUEST_VIEWER = 400

        fun intentFor(context: Context, scope: Scope): Intent = scope.putInto(Intent(context, BrowseActivity::class.java))
    }
}
