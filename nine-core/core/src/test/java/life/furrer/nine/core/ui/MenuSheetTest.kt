package life.furrer.nine.core.ui

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class MenuSheetTest {

    private val sheet = MenuSheet(RuntimeEnvironment.getApplication())
    private val chosen = mutableListOf<String>()

    private fun item(label: String, enabled: Boolean = true) = MenuItem(label, enabled) { chosen += label }

    private fun key(code: Int) = sheet.handleKeyDown(code, KeyEvent(KeyEvent.ACTION_DOWN, code))

    @Test
    fun `an enabled item can be chosen with direction and OK`() {
        sheet.show(listOf(item("a"), item("b")))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("b"), chosen)
        assertFalse(sheet.isShowing)
    }

    @Test
    fun `digits do not select a disabled or enabled row`() {
        sheet.show(listOf(item("a", enabled = false), item("b")))
        key(KeyEvent.KEYCODE_1)
        key(KeyEvent.KEYCODE_2)
        assertTrue(chosen.isEmpty())
        assertTrue(sheet.isShowing)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("b"), chosen)
    }

    @Test
    fun `the highlight starts on and moves between enabled items only`() {
        sheet.show(listOf(item("a", enabled = false), item("b"), item("c", enabled = false), item("d")))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("d"), chosen)
    }

    @Test
    fun `OK with nothing enabled leaves the menu open`() {
        sheet.show(listOf(item("a", enabled = false)))
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(chosen.isEmpty())
        assertTrue(sheet.isShowing)
    }

    private fun down(code: Int) = sheet.interceptKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
    private fun up(code: Int) = sheet.interceptKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))

    @Test
    fun `the UP of the key that chose an item is swallowed after the menu closed`() {
        sheet.show(listOf(item("a")))
        assertTrue(down(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(sheet.isShowing)
        assertEquals(listOf("a"), chosen)
        assertTrue(up(KeyEvent.KEYCODE_DPAD_CENTER))
        // Only that one UP: the next press goes to the host again.
        assertFalse(down(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(up(KeyEvent.KEYCODE_DPAD_CENTER))
    }

    @Test
    fun `a hidden menu with nothing pending lets every key through`() {
        assertFalse(down(KeyEvent.KEYCODE_STAR))
        assertFalse(up(KeyEvent.KEYCODE_STAR))
    }

    @Test
    fun `a shown menu takes every event, even ones it doesn't act on`() {
        sheet.show(listOf(item("a")))
        assertTrue(down(KeyEvent.KEYCODE_POUND))
        assertTrue(up(KeyEvent.KEYCODE_POUND))
        assertTrue(sheet.isShowing)
    }

    private fun repeat(code: Int) = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 1)

    @Test
    fun `auto-repeats of the key that chose an item are swallowed, a fresh press is not`() {
        sheet.show(listOf(item("a")))
        assertTrue(down(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(sheet.interceptKeyEvent(repeat(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(up(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(down(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(listOf("a"), chosen)
    }

    @Test
    fun `onKeyDown hosts get the same repeat swallowing through handleKeyDown`() {
        sheet.show(listOf(item("a")))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(sheet.handleKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, repeat(KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertFalse(sheet.handleKeyDown(KeyEvent.KEYCODE_2, repeat(KeyEvent.KEYCODE_2)))
    }

    @Test
    fun `held OK cannot choose the newly opened sheet across supported aliases`() {
        for (code in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            chosen.clear()
            sheet.show(listOf(MenuItem("parent") {
                chosen += "parent"
                sheet.show(listOf(item("child")))
            }))
            assertTrue(down(code))
            assertTrue(sheet.isShowing)
            assertTrue(sheet.interceptKeyEvent(repeat(code)))
            assertEquals(listOf("parent"), chosen)
            assertTrue(up(code))
            assertTrue(down(code))
            assertEquals(listOf("parent", "child"), chosen)
        }
    }

    @Test
    fun `canceled OK is consumed without choosing anything`() {
        val code = KeyEvent.KEYCODE_ENTER
        sheet.show(listOf(item("a")))
        val canceled = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, code, 0, 0, 0, 0, KeyEvent.FLAG_CANCELED)
        assertTrue(sheet.handleKeyDown(code, canceled))
        assertTrue(sheet.isShowing)
        assertTrue(chosen.isEmpty())
        assertTrue(key(code))
        assertEquals(listOf("a"), chosen)
    }

    @Test
    fun `direction repeats still move within the shown sheet`() {
        sheet.show(listOf(item("a"), item("b"), item("c")))
        val direction = KeyEvent.KEYCODE_DPAD_DOWN
        key(direction)
        assertTrue(sheet.handleKeyDown(direction, repeat(direction)))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("c"), chosen)
    }

    private fun rowTexts(view: android.view.View = sheet): List<String> = when (view) {
        is android.widget.TextView -> listOf(view.text.toString())
        is android.view.ViewGroup -> (0 until view.childCount).flatMap { rowTexts(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun `long unnumbered menus let the D-pad reach the tenth row`() {
        sheet.show((1..11).map { item("r$it") })
        assertEquals((1..11).map { "r$it" } + listOf("Close", "Select", "Back"), rowTexts())
        key(KeyEvent.KEYCODE_0)
        assertTrue(chosen.isEmpty())
        assertTrue(sheet.isShowing)
        repeat(9) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("r10"), chosen)
        assertFalse(sheet.isShowing)
    }

    @Test
    fun `0 in a short menu chooses nothing and keeps it open`() {
        sheet.show(listOf(item("a")))
        key(KeyEvent.KEYCODE_0)
        assertTrue(chosen.isEmpty())
        assertTrue(sheet.isShowing)
    }

    private fun texts(): List<String> {
        val out = mutableListOf<String>()
        fun walk(v: android.view.View) {
            if (v is android.widget.TextView && v.visibility == android.view.View.VISIBLE) out += v.text.toString()
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(sheet)
        return out
    }

    @Test
    fun `a confirmation shows its question above the yes and no rows`() {
        sheet.confirm("Log out?", "Log out") { chosen += "yes" }
        assertEquals(listOf("Log out?", "Log out", "Cancel"), texts().take(3))
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf("yes"), chosen)
        assertFalse(sheet.isShowing)
    }

    @Test
    fun `no or Back does nothing`() {
        sheet.confirm("Clear?", "Clear", "Keep") { chosen += "yes" }
        key(KeyEvent.KEYCODE_DPAD_DOWN)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        assertTrue(chosen.isEmpty())
        assertFalse(sheet.isShowing)
        sheet.confirm("Clear?", "Clear", "Keep") { chosen += "yes" }
        key(KeyEvent.KEYCODE_BACK)
        assertTrue(chosen.isEmpty())
        assertFalse(sheet.isShowing)
    }

    @Test
    fun `a plain menu shows no question, even after a confirmation`() {
        sheet.confirm("Clear?", "Clear") {}
        sheet.hide()
        sheet.show(listOf(item("a")))
        assertEquals("a", texts().first())
    }
}
