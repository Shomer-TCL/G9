package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropBoxTest {
    private fun CropBox.isInside() = left >= -EPS && top >= -EPS && right <= 1f + EPS && bottom <= 1f + EPS

    @Test
    fun movingStopsAtTheEdges() {
        var box = CropBox.START
        repeat(20) { box = box.moved(0.04f, 0f) }
        assertEquals(1f, box.right, EPS)
        assertEquals(0.8f, box.width, EPS)
        repeat(50) { box = box.moved(-0.04f, -0.04f) }
        assertEquals(0f, box.left, EPS)
        assertEquals(0f, box.top, EPS)
        assertEquals(0.8f, box.height, EPS)
    }

    @Test
    fun aShapeIsRightInPixelsAndKeptWhileSizing() {
        for (shape in CropShape.entries) {
            val parts = shape.inParts(1200, 800) ?: continue
            var box = CropBox.START.shaped(parts)
            fun check() {
                assertTrue("$shape $box", box.isInside())
                assertEquals("$shape", shape.ratio!!, box.width * 1200 / (box.height * 800), 0.01f)
            }
            check()
            repeat(40) { box = box.sized(0.04f, 0f, parts, 0.08f); check() }
            assertTrue("$shape fills", box.width > 0.99f || box.height > 0.99f)
            repeat(40) { box = box.sized(0f, -0.04f, parts, 0.08f); check() }
            assertTrue("$shape small", minOf(box.width, box.height) < 0.13f)
            assertTrue("$shape not gone", minOf(box.width, box.height) > 0.05f)
        }
    }

    @Test
    fun freeSizingMovesOneEdgeOnly() {
        val box = CropBox.START.sized(-0.04f, 0f, null, 0.08f)
        assertEquals(CropBox.START.left, box.left, EPS)
        assertEquals(0.86f, box.right, EPS)
        assertEquals(CropBox.START.bottom, box.bottom, EPS)
    }

    @Test
    fun shapesCycleAndTurnWithThePicture() {
        assertEquals(CropShape.FREE, CropShape.entries.last().next())
        CropShape.entries.forEach { assertEquals(it, it.turned().turned()) }
        assertEquals(CropShape.TALL_3_4, CropShape.WIDE_4_3.turned())
    }

    private companion object {
        const val EPS = 0.0005f
    }
}
