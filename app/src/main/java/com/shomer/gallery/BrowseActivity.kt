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
import dev.g9.kit.GRID_GAP_DP
import dev.g9.kit.GRID_GUTTER_DP
import dev.g9.kit.GRID_CORNER_DP
import dev.g9.kit.gridCardSide
import dev.g9.kit.GalleryGroup
import dev.g9.kit.MediaGridView
import dev.g9.kit.buildGroupedRows
import dev.g9.kit.cardThumbnail
import dev.g9.kit.GalleryItem
import dev.g9.kit.GalleryRead
import dev.g9.kit.GalleryMarks
import dev.g9.kit.GalleryRow
import dev.g9.kit.GalleryStore
import dev.g9.kit.ThumbnailLoader
import java.time.LocalDate
import life.furrer.nine.core.settings.openNineSettings
import life.furrer.nine.core.ui.HintBar
import life.furrer.nine.core.ui.MenuItem
import life.furrer.nine.core.ui.MenuSheet
import life.furrer.nine.core.ui.NineActivity
import life.furrer.nine.core.ui.Palette
import life.furrer.nine.core.ui.TextRole
import life.furrer.nine.core.ui.applyRole
import life.furrer.nine.core.ui.PermissionScreen
import life.furrer.nine.core.ui.dp
import life.furrer.nine.core.util.ProviderWatcher
import life.furrer.nine.core.util.Reloader



/** Photos and videos as cards — all of them (the launcher entry), one folder, or the trash — in
 *  sections by type, day, week or month. Several can be ticked and then shared, trashed, copied or
 *  moved together. It follows MediaStore live: a photo just taken, or one a messenger saved, shows
 *  up without leaving the screen. [PickActivity] is the same screen choosing for another app. */
open class BrowseActivity : NineActivity() {
    private val writeApproval = WriteApproval()

    /** What another app wants picked; null when this is just the gallery. */
    private val pick: PickRequest? by lazy { if (this is PickActivity) PickRequest.from(intent, intent.resolveType(this)) else null }

    private lateinit var scope: Scope
    private lateinit var group: GalleryGroup
    private var items: List<GalleryItem> = emptyList()
    private var rows: List<GalleryRow> = emptyList()
    private var byId: Map<Long, GalleryItem> = emptyMap()
    private val marks by lazy { if (pick == null) GalleryMarks() else GalleryMarks(Actions.MAX_SHARE) }
    /** Picking several: OK ticks a card instead of opening it. */
    private var selecting = false
    private var loaded = false
    private var readUnavailable = false
    private var mayBeLimited = false
    /** How many the last trash, restore or delete was asked to do. */
    private var asked = 0
    /** The item to land on after the next load: the one the viewer was showing when it closed. */
    private val viewerReturn = ViewerReturnSelection()

    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var status: TextView
    private lateinit var gridView: MediaGridView
    private lateinit var categoryView: CategoryCardsView
    private var categories: List<CategoryCard> = emptyList()
    private var folderSelection: String? = null
    private var folders = false
    private var density = 9
    private val categoryThumbsDelegate = lazy {
        ThumbnailLoader(this, resources.displayMetrics.widthPixels / 2, cacheSize = 27, windowRows = 10) {
            if (folders) categoryView.redraw()
        }
    }
    private val categoryThumbs by categoryThumbsDelegate
    private lateinit var hintBar: HintBar
    private lateinit var menuSheet: MenuSheet
    private lateinit var permissionScreen: PermissionScreen
    private lateinit var thumbs: ThumbnailLoader
    private lateinit var watcher: ProviderWatcher

    private lateinit var renameBox: RenameBox
    private val okHold = OkHold()
    private lateinit var fileMenu: FileMenu

    private val reloader = Reloader(background = { scope.load(applicationContext) }, onResult = ::onLoaded)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scope = Scope.from(intent)
        group = Prefs.group(this)
        folders = scope == Scope.All && pick == null && Prefs.folderCards(this)
        density = Prefs.folderDensity(this)
        folderSelection = savedInstanceState?.getString("folder_selection")
        if (scope is Scope.Category) viewerReturn.set(savedInstanceState?.getLong("category_media_selection", 0L))
        selecting = pick?.multiple == true
        val cardSide = gridCardSide(resources.displayMetrics.widthPixels, dp(GRID_GUTTER_DP), dp(GRID_GAP_DP))
        val corner = dp(GRID_CORNER_DP).toFloat()
        thumbs = ThumbnailLoader(this, cardSide, cacheSize = THUMBS_KEPT, windowRows = THUMBS_NEAR) { gridView.refreshThumbnails() }
        watcher = ProviderWatcher(this, GalleryStore.CHANGES) { reloader.request() }

        title = TextView(this).apply {
            applyRole(TextRole.TITLE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Palette.WHITE)
        }
        subtitle = TextView(this).apply {
            textSize = 12f
            includeFontPadding = false
            maxLines = 1
            setTextColor(Palette.GRAY_MUTED)
            setPadding(dp(8), 0, 0, 0)
        }
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(7), dp(10), dp(5))
            addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(subtitle)
        }
        gridView = MediaGridView(this).apply {
            thumbnail = { item ->
                val page = Palette.BLACK
                val under = Palette.SURFACE_ALT
                thumbs.get(item) { cardThumbnail(it, cardSide, corner, page, under) }
            }
            isMarked = marks::isMarked
        }
        categoryView = CategoryCardsView(this).apply {
            preview = { categoryThumbs.get(it) }
            onOpen = { index ->
                moveCategory(index)
                openCategory()
            }
        }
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
            say = hintBar::say, currentIds = { chosen().map { it.id } },
        ) {
            stopSelecting()
            reloader.request()
        }
        permissionScreen = PermissionScreen(this).apply {
            onGrant = { requestPermissions(GalleryStore.PERMISSIONS, REQUEST_MEDIA) }
            onLeave = { finish() }
        }
        val gridArea = FrameLayout(this).apply {
            addView(gridView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(categoryView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(heading)
            addView(gridArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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
        // Changed in Settings, or in a category opened from here.
        val nextFolders = scope == Scope.All && pick == null && Prefs.folderCards(this)
        val nextDensity = Prefs.folderDensity(this)
        if (folders != nextFolders || density != nextDensity) {
            folders = nextFolders
            density = nextDensity
            if (folders) {
                marks.clear()
                selecting = false
                showCategories()
            } else layOut(selectedItem()?.id)
        }
        if (group != Prefs.group(this)) regroup(Prefs.group(this))
        render()
        watcher.start()
        reloader.request()
    }

    /** The cards' corners are painted on the page color. */
    override fun onLookChanged() {
        thumbs.clear()
        gridView.updateTypography()
        gridView.refresh()
        if (folders) {
            categoryThumbs.clear()
            categoryView.redraw()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("folder_selection", folderSelection)
        if (scope is Scope.Category) outState.putLong("category_media_selection", selectedItem()?.id ?: 0L)
        super.onSaveInstanceState(outState)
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
        if (categoryThumbsDelegate.isInitialized()) categoryThumbs.close()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (Actions.onWriteResult(this, writeApproval, requestCode, resultCode)) return
        when (requestCode) {
            Actions.REQUEST_TRASH, Actions.REQUEST_RESTORE, Actions.REQUEST_DELETE -> {
                val failed = Actions.notDone
                if (resultCode == RESULT_OK || failed > 0) {
                    stopSelecting()
                    hintBar.say(changedText(requestCode, asked, failed))
                } else {
                    hintBar.say("Nothing changed: you didn't allow it")
                }
                reloader.request()
            }
            REQUEST_VIEWER -> viewerReturn.set(data?.getLongExtra(ViewerActivity.RESULT_ITEM_ID, 0L))
            REQUEST_EDIT -> if (resultCode == RESULT_OK) {
                hintBar.say(data?.getStringExtra(EditActivity.RESULT_SAID) ?: "Saved")
                viewerReturn.set(data?.getLongExtra(EditActivity.RESULT_ID, 0L))
                reloader.request()
            }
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
        items = emptyList()
        rows = emptyList()
        byId = emptyMap()
        categories = emptyList()
        if (categoryThumbsDelegate.isInitialized()) {
            categoryThumbs.rowOf = emptyMap()
            categoryThumbs.clear()
        }
        stopSelecting()
        categoryView.show(emptyList(), density, folderSelection, false)
        thumbs.rowOf = emptyMap()
        thumbs.clear()
        loaded = unavailable
        readUnavailable = unavailable
        gridView.show(rows, -1)
        render()
    }

    private fun onLoaded(result: GalleryRead) {
        if (isDestroyed || isFinishing) return
        val hasAccess = GalleryStore.hasAccess(this)
        if (!hasAccess) {
            showAccessRequired()
            return
        }
        val read = result.itemsIfAllowed(hasAccess)
        if (read == null) {
            clearGallery(unavailable = true)
            return
        }
        readUnavailable = false
        mayBeLimited = galleryMayBeLimited(read.size, scope.queryLimit) ||
            (scope as? Scope.Category)?.recentLimited == true
        items = pick?.let { wanted -> read.filter { wanted.accepts(it.mimeType) } } ?: read
        byId = items.associateBy { it.id }
        marks.retainAll(byId.keys)
        val oldSelection = selectedItem()?.id
        if (folders) showCategories()
        else layOut(viewerReturn.resolve(reloader.isStale, oldSelection, byId.keys))
        if (oldSelection != selectedItem()?.id) okHold.cancel()
        loaded = true
        render()
    }

    private fun showCategories() {
        categories = categoryCards(items)
        categoryThumbs.rowOf = categories.mapIndexed { index, card -> card.newest.id to index }.toMap()
        val target = categories.indexOfFirst { it.name == folderSelection }
        categoryThumbs.focusRow = if (target >= 0) target else categoryView.selectedIndex.coerceAtLeast(0)
        categoryView.show(categories, density, folderSelection, mayBeLimited)
        folderSelection = categoryView.selected()?.name
        categoryThumbs.focusRow = categoryView.selectedIndex.coerceAtLeast(0)
    }

    private fun moveCategory(index: Int) {
        if (index == categoryView.selectedIndex) return
        hintBar.hush()
        categoryThumbs.focusRow = index.coerceAtLeast(0)
        categoryView.select(index)
        folderSelection = categoryView.selected()?.name
        render()
    }

    private fun openCategory() {
        categoryView.selected()?.let {
            // The launcher is singleTop; use a distinct private component for a real Back stack.
            startActivity(Scope.Category(it.name, mayBeLimited).putInto(Intent(this, CategoryActivity::class.java)))
        }
    }

    private fun changeGalleryView(showFolders: Boolean) {
        Prefs.setFolderCards(this, showFolders)
        folders = showFolders
        if (folders) showCategories() else layOut(selectedItem()?.id)
        render()
    }

    /** Puts the cards in their sections and lands on [keep]; when that is gone, near where the
     *  selection was. */
    private fun layOut(keep: Long?) {
        val before = gridView.selectedIndex
        rows = buildGroupedRows(items, group, LocalDate.now())
        val rowOf = HashMap<Long, Int>(items.size * 2)
        rows.forEachIndexed { i, row -> if (row is GalleryRow.Item) rowOf[row.item.id] = i }
        thumbs.rowOf = rowOf
        val target = keep?.let { rowOf[it] }
            ?: (before.coerceAtMost(rows.lastIndex) downTo 0).firstOrNull { rows[it] is GalleryRow.Item }
            ?: -1
        thumbs.focusRow = target.coerceAtLeast(0)
        gridView.show(rows, target)
        thumbs.focusRow = gridView.selectedIndex
    }

    private fun regroup(next: GalleryGroup) {
        group = next
        if (!folders) layOut(selectedItem()?.id)
        render()
    }

    private fun setGroup(next: GalleryGroup) {
        Prefs.setGroup(this, next)
        regroup(next)
        hintBar.say(if (next == GalleryGroup.NONE) "Not grouped" else "Grouped by ${next.label.lowercase()}")
    }

    private fun selectedItem(): GalleryItem? = gridView.grid.item(gridView.selectedIndex)

    /** The ticked ones while picking several, else the selected one. */
    private fun chosen(): List<GalleryItem> =
        if (selecting) marks.resolve(byId) else listOfNotNull(selectedItem())

    private fun render() {
        gridView.visibility = if (folders) View.GONE else View.VISIBLE
        categoryView.visibility = if (folders) View.VISIBLE else View.GONE
        if (folders) {
            title.text = "Folders"
            val nav = categoryView.navigation
            subtitle.text = if (!loaded || readUnavailable || categories.isEmpty()) "" else
                "${categories.size} · ${nav.page(categoryView.selectedIndex) + 1}/${nav.pages}"
            val readStatus = galleryBrowseStatus(loaded, categories.isNotEmpty(), readUnavailable, false)
            status.text = readStatus.orEmpty()
            status.visibility = if (readStatus == null) View.GONE else View.VISIBLE
            hintBar.setText("")
            if (permissionScreen.visibility != View.VISIBLE)
                hintBar.setSoftKeys("Menu", if (categoryView.selected() == null) "" else "Open", if (isTaskRoot) "Exit" else "Back")
            return
        }
        thumbs.focusRow = gridView.selectedIndex.coerceAtLeast(0)
        gridView.selecting = selecting
        title.text = when {
            selecting -> if (marks.size == 0) "Select" else "${marks.size} selected"
            pick != null -> "Choose one"
            else -> scope.title
        }
        subtitle.text = when {
            !loaded || readUnavailable -> ""
            selecting -> "of ${galleryShownCount(items.size.toString(), mayBeLimited)}"
            else -> galleryShownCount(items.size.toString(), mayBeLimited)
        }
        val readStatus = galleryBrowseStatus(loaded, rows.isNotEmpty(), readUnavailable, scope == Scope.Trash)
        status.text = readStatus.orEmpty()
        status.visibility = if (readStatus == null) View.GONE else View.VISIBLE
        val item = selectedItem()
        hintBar.setText(
            when {
                item == null -> ""
                scope == Scope.Trash && !selecting -> trashExpiry(item.expiresAtMs, System.currentTimeMillis())
                selecting && marks.size == 0 -> "6 all · 4 this section"
                else -> ""
            },
        )
        val ticked = item != null && marks.isMarked(item.id)
        when {
            permissionScreen.visibility == View.VISIBLE -> Unit
            pick != null && selecting -> hintBar.setSoftKeys(
                if (marks.size > 0) "Done" else "Menu", if (item == null) "" else if (ticked) "Untick" else "Tick", "Cancel",
            )
            pick != null -> hintBar.setSoftKeys("Menu", if (item == null) "" else "Choose", "Cancel")
            selecting -> hintBar.setSoftKeys("Menu", if (item == null) "" else if (ticked) "Untick" else "Tick", "Cancel")
            else -> hintBar.setSoftKeys("Menu", if (item == null) "" else "Open", if (isTaskRoot) "Exit" else "Back")
        }
    }

    // ── Keys ────────────────────────────────────────────────────────────────────────────────

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The name box takes OK and the menu key itself; typing and Back go on to it.
        if (!menuSheet.isShowing && renameBox.intercept(event, menuSheet)) return true
        return super.dispatchKeyEvent(event)
    }

    /** The keys here are listed for the user on the Shortcuts page ([G9Application]). */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode) && event.repeatCount == 0) okHold.cancel()
        // After a held OK opened the menu, its further repeats must not choose a row there.
        if (isOk(keyCode) && okHold.swallows(event)) return true
        if (permissionScreen.handleKeyDown(keyCode)) return true
        if (menuSheet.handleKeyDown(keyCode, event)) return true
        if (renameBox.isOpen) return super.onKeyDown(keyCode, event)
        if (folders) return categoryKeyDown(keyCode, event)
        if (isOk(keyCode)) {
            // OK opens or ticks on release (onKeyUp); held, it starts picking several with this
            // card, and once that is on (or another app wants just one) it opens the menu.
            if (okHold.down(event)) {
                if (selecting || pick != null) openMenu() else startSelecting()
                render()
            }
            return true
        }
        val grid = gridView.grid
        val at = gridView.selectedIndex
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> go(grid.vertical(at, -1))
            KeyEvent.KEYCODE_DPAD_DOWN -> go(grid.vertical(at, 1))
            KeyEvent.KEYCODE_DPAD_LEFT -> go(grid.sideways(at, -1))
            KeyEvent.KEYCODE_DPAD_RIGHT -> go(grid.sideways(at, 1))
            KeyEvent.KEYCODE_1 -> go(grid.section(at, -1), atTop = true)
            KeyEvent.KEYCODE_3 -> go(grid.section(at, 1), atTop = true)
            KeyEvent.KEYCODE_7 -> go(grid.vertical(at, -gridView.pageLines))
            KeyEvent.KEYCODE_9 -> go(grid.vertical(at, gridView.pageLines))
            KeyEvent.KEYCODE_STAR -> if (first && loaded) setGroup(group.next())
            KeyEvent.KEYCODE_POUND -> if (first) { if (selecting) tick() else startSelecting() }
            KeyEvent.KEYCODE_4 -> if (first) tickSection()
            KeyEvent.KEYCODE_6 -> if (first) tickAll()
            KeyEvent.KEYCODE_5 -> if (first && pick == null) share()
            KeyEvent.KEYCODE_0 -> if (first && pick == null) remove()
            KeyEvent.KEYCODE_8 -> if (first && pick == null) crop()
            KeyEvent.KEYCODE_2 -> if (first && pick == null && scope != Scope.Trash) openFolders()
            KeyEvent.KEYCODE_MENU -> if (first) { if (pick != null && selecting && marks.size > 0) answer(chosen()) else openMenu() }
            KeyEvent.KEYCODE_BACK -> handleBrowseBack(
                event.repeatCount, event.isCanceled, selecting && pick == null,
                cancelFolder = fileMenu::cancelFolderRequest,
                clearMarks = ::stopSelecting,
                close = ::finish,
            )
            else -> return super.onKeyDown(keyCode, event)
        }
        render()
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (okHold.up(event) && !menuSheet.isShowing && !renameBox.isOpen) {
            if (folders) {
                openCategory()
                return true
            }
            selectedItem()?.let {
                when {
                    selecting -> tick()
                    pick != null -> answer(listOf(it))
                    else -> openViewer(it)
                }
            }
            render()
        }
        return true
    }

    private fun categoryKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode)) {
            if (okHold.down(event)) openMenu()
            return true
        }
        val at = categoryView.selectedIndex
        val nav = categoryView.navigation
        val first = event.repeatCount == 0
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> moveCategory(nav.horizontal(at, -1))
            KeyEvent.KEYCODE_DPAD_RIGHT -> moveCategory(nav.horizontal(at, 1))
            KeyEvent.KEYCODE_DPAD_UP -> moveCategory(nav.vertical(at, -1))
            KeyEvent.KEYCODE_DPAD_DOWN -> moveCategory(nav.vertical(at, 1))
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_1 -> moveCategory(nav.pageMove(at, -1))
            KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_3 -> moveCategory(nav.pageMove(at, 1))
            KeyEvent.KEYCODE_2 -> if (first) openFolders()
            KeyEvent.KEYCODE_MENU -> if (first) openMenu()
            KeyEvent.KEYCODE_BACK -> if (first) finish()
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }

    private fun go(index: Int, atTop: Boolean = false) {
        fileMenu.cancelFolderRequest()
        if (index == gridView.selectedIndex) return
        hintBar.hush()
        // Before the drawing asks for pictures: only those near the selection are loaded.
        thumbs.focusRow = index.coerceAtLeast(0)
        gridView.select(index, atTop)
    }

    // ── Picking several ─────────────────────────────────────────────────────────────────────

    /** Turns ticking on, with the selected card ticked. */
    private fun startSelecting() {
        val item = selectedItem() ?: return
        if (pick != null) return
        selecting = true
        setGalleryMark(marks, byId, item.id, true)
        refreshMarks()
    }

    /** Leaves nothing ticked; an app that asked for several still gets the tick boxes. */
    private fun stopSelecting() {
        marks.clear()
        selecting = pick?.multiple == true
        refreshMarks()
    }

    private fun tick() {
        val item = selectedItem() ?: return
        if (marks.toggle(item.id) == GalleryMarks.Result.FULL) sayFull()
        refreshMarks()
    }

    /** All of this card's section, or none of it when all are ticked already. */
    private fun tickSection() {
        val item = selectedItem() ?: return
        tickMany(gallerySection(rows, item.id))
    }

    private fun tickAll() = tickMany(items.map { it.id })

    private fun tickMany(ids: List<Long>) {
        if (ids.isEmpty() || (pick != null && !selecting)) return
        selecting = true
        if (!toggleGalleryMarks(marks, ids)) sayFull()
        refreshMarks()
    }

    private fun sayFull() = hintBar.say("${Actions.MAX_SHARE} at a time is the most")

    private fun refreshMarks() {
        gridView.refresh()
        render()
    }

    // ── Actions ─────────────────────────────────────────────────────────────────────────────

    private fun openViewer(item: GalleryItem, slideshow: Boolean = false) {
        fileMenu.cancelFolderRequest()
        @Suppress("DEPRECATION") // Activity's own result API: the suite uses no AndroidX.
        startActivityForResult(ViewerActivity.intentFor(this, scope, item.id, slideshow), REQUEST_VIEWER)
    }

    private fun edit(item: GalleryItem, crop: Boolean) {
        @Suppress("DEPRECATION")
        startActivityForResult(EditActivity.intentFor(this, item, crop), REQUEST_EDIT)
    }

    /** The crop key: one photo only, and not in the trash. */
    private fun crop() {
        val item = chosen().singleOrNull()
        when {
            scope == Scope.Trash -> hintBar.say("Restore it first, then crop")
            item == null -> if (selecting) hintBar.say("Crop works on one photo at a time")
            item.isVideo -> hintBar.say("Videos can't be cropped")
            else -> edit(item, crop = true)
        }
    }

    /** Gives the other app what it asked for, with leave to read it. */
    private fun answer(chosen: List<GalleryItem>) {
        if (chosen.isEmpty()) return
        setResult(RESULT_OK, pickResult(uris(chosen)))
        finish()
    }

    /** The delete key and menu row: to the trash; out of the trash for good; on Android 10, which
     *  has no trash, for good at once. Someone is always asked first, by Android or by us. */
    private fun remove() {
        val chosen = chosen()
        if (chosen.isEmpty()) {
            sayNothingTicked()
            return
        }
        when {
            scope == Scope.Trash -> ask(chosen, "Delete ${countText(chosen)} for good? This can't be undone.", "Delete") {
                Actions.requestDelete(this, uris(chosen))
            }
            Actions.HAS_TRASH -> ask(chosen, "Move ${countText(chosen)} to the trash?", "Move to trash") {
                Actions.requestTrash(this, uris(chosen), trash = true)
            }
            else -> deleteNow(chosen)
        }
    }

    /** Android's own prompt asks when it shows; when the gallery may change files directly
     *  ([Actions.canWriteDirect]) nothing would, so it asks itself. */
    private fun ask(chosen: List<GalleryItem>, question: String, yes: String, launch: () -> Boolean) {
        val go = { request(chosen.size, launch) }
        if (Actions.canWriteDirect(this)) menuSheet.confirm(question, yes) { go() } else go()
    }

    private fun deleteNow(chosen: List<GalleryItem>) {
        menuSheet.confirm("Delete ${countText(chosen)} for good? Android 10 has no trash.", "Delete") {
            inBackground({
                val n = MediaOps.deleteNow(this, chosen)
                if (n == chosen.size) null else "Deleted $n of ${chosen.size}; Android refused the rest"
            }) { answer ->
                hintBar.say(answer ?: "Deleted")
                stopSelecting()
                reloader.request()
            }
        }
    }

    private fun openFolders() {
        // From a folder or the trash, the folders screen is already behind this one.
        if (scope == Scope.All) startActivity(Intent(this, FoldersActivity::class.java)) else finish()
    }

    private fun openMenu() {
        fileMenu.cancelFolderRequest()
        val rows = mutableListOf<MenuItem>()
        if (folders) {
            if (categoryView.selected() != null) rows += MenuItem("Open", key = "OK") { openCategory() }
            rows += MenuItem("All media") { changeGalleryView(false) }
            rows += MenuItem("Folders and trash", key = "2") { openFolders() }
            if (GalleryStore.hasPartialAccess(this)) rows += MenuItem("Choose which photos Gallery sees") {
                requestPermissions(GalleryStore.PERMISSIONS, REQUEST_MEDIA)
            }
            rows += MenuItem("Shortcuts") { openShortcuts() }
            rows += MenuItem("Settings") { openNineSettings() }
            menuSheet.show(rows)
            return
        }
        val item = selectedItem()
        when {
            pick != null -> pickRows(rows, item)
            selecting -> selectionRows(rows)
            item != null -> cardRows(rows, item)
        }
        if (items.isNotEmpty()) rows += MenuItem("Group by: ${group.label}…", key = "*") { chooseGroup() }
        if (pick == null && scope == Scope.All && !selecting) rows += MenuItem("Folder cards") { changeGalleryView(true) }
        if (pick == null && scope != Scope.Trash) rows += MenuItem("Folders and trash", key = "2") { openFolders() }
        if (GalleryStore.hasPartialAccess(this)) {
            rows += MenuItem("Choose which photos Gallery sees") { requestPermissions(GalleryStore.PERMISSIONS, REQUEST_MEDIA) }
        }
        rows += MenuItem("Shortcuts") { openShortcuts() }
        if (pick == null) rows += MenuItem("Settings") { openNineSettings() }
        menuSheet.show(rows)
    }

    /** For another app: choosing and nothing that changes files. */
    private fun pickRows(rows: MutableList<MenuItem>, item: GalleryItem?) {
        if (!selecting) {
            if (item != null) rows += MenuItem("Choose this one", key = "OK") { answer(listOf(item)) }
            return
        }
        if (marks.size > 0) rows += MenuItem("Done, use ${marks.size}") { answer(chosen()) }
        tickRows(rows)
    }

    private fun tickRows(rows: MutableList<MenuItem>) {
        if (items.isEmpty()) return
        rows += MenuItem(if (marks.size == items.size) "Untick all" else "Select all", key = "6") { tickAll() }
        if (group != GalleryGroup.NONE) rows += MenuItem("Select this section", key = "4") { tickSection() }
    }

    /** While picking several: what to do with the ticked ones. */
    private fun selectionRows(rows: MutableList<MenuItem>) {
        val chosen = chosen()
        if (chosen.isNotEmpty()) {
            val count = chosen.size
            rows += MenuItem("Share $count", key = "5") { share() }
            if (scope == Scope.Trash) {
                rows += MenuItem("Restore $count") { request(count) { Actions.requestTrash(this, uris(chosen), trash = false) } }
                rows += MenuItem("Delete $count for good…", key = "0") { remove() }
            } else {
                rows += MenuItem(if (Actions.HAS_TRASH) "Move $count to trash…" else "Delete $count…", key = "0") { remove() }
                rows += MenuItem("Copy $count to…") { fileMenu.copyTo(chosen) }
                rows += MenuItem("Move $count to…") { fileMenu.moveTo(chosen) }
            }
        }
        tickRows(rows)
        rows += MenuItem("Stop selecting") { stopSelecting() }
    }

    /** The selected card's own rows. */
    private fun cardRows(rows: MutableList<MenuItem>, item: GalleryItem) {
        val one = listOf(item)
        rows += MenuItem("Open", key = "OK") { openViewer(item) }
        rows += MenuItem("Select several", key = "#") { startSelecting() }
        rows += MenuItem("Select all", key = "6") { tickAll() }
        rows += MenuItem("Share", key = "5") { share() }
        if (scope == Scope.Trash) {
            rows += MenuItem("Restore") { request(1) { Actions.requestTrash(this, uris(one), trash = false) } }
            rows += MenuItem("Delete for good…", key = "0") { remove() }
            return
        }
        rows += MenuItem(if (Actions.HAS_TRASH) "Move to trash…" else "Delete…", key = "0") { remove() }
        if (!item.isVideo) {
            rows += MenuItem("Crop", key = "8") { edit(item, crop = true) }
            rows += MenuItem("Edit (turn, flip)") { edit(item, crop = false) }
            rows += MenuItem("Rotate right") { fileMenu.rotate(item, clockwise = true) }
            rows += MenuItem("Rotate left") { fileMenu.rotate(item, clockwise = false) }
            rows += MenuItem("Set as wallpaper…") { fileMenu.wallpaper(item) }
        }
        rows += MenuItem("Rename…") { fileMenu.rename(item) }
        rows += MenuItem("Copy to…") { fileMenu.copyTo(one) }
        rows += MenuItem("Move to…") { fileMenu.moveTo(one) }
        if (items.any { !it.isVideo }) rows += MenuItem("Slideshow") { openViewer(item, slideshow = true) }
    }

    private fun chooseGroup() {
        menuSheet.show(
            GalleryGroup.entries.map { choice ->
                MenuItem(choice.label, key = if (choice == group) "now" else "") { setGroup(choice) }
            },
            "Group by",
        )
    }

    private fun uris(items: List<GalleryItem>) = items.map(GalleryStore::contentUri)

    private fun sayNothingTicked() {
        if (selecting) hintBar.say("Nothing is selected yet: OK ticks a card, 6 ticks all")
    }

    private fun share() {
        val chosen = chosen()
        if (chosen.isEmpty()) {
            sayNothingTicked()
            return
        }
        Actions.shareProblem(Actions.share(this, uris(chosen), chosen.map { it.mimeType }))?.let(hintBar::say)
    }

    private fun request(count: Int, launch: () -> Boolean) {
        asked = count
        if (!launch()) hintBar.say("Android refused the request; nothing changed")
    }

    companion object {
        private const val REQUEST_MEDIA = 300
        private const val REQUEST_VIEWER = 400
        private const val REQUEST_EDIT = 401
        /** About eight screens of cards, some 1.5 MB. */
        private const val THUMBS_KEPT = 120
        /** Cards further from the selection than this are not loaded any more. */
        private const val THUMBS_NEAR = 24

        fun intentFor(context: Context, scope: Scope): Intent = scope.putInto(Intent(context, BrowseActivity::class.java))
    }
}
