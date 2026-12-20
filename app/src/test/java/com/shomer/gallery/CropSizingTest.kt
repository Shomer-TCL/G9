package com.shomer.gallery

import org.junit.Assert.assertEquals
import org.junit.Test

class CropSizingTest {
    private val min = .08f
    private val step = .02f
    private val tolerance = .00001f

    @Test fun smallPanoramicCropCanTouchTheRightEdgeWithoutAnInvertedClamp() {
        assertEquals(1f, resizeCropEdge(.96f, .98f, step, min), tolerance)
        assertEquals(.98f, resizeCropEdge(.96f, .98f, -step, min), tolerance)
        assertEquals(1f, resizeCropEdge(.96f, 1f, -step, min), tolerance)
    }

    @Test fun rotatedSmallCropCanGrowAtTheBottomWithoutMovingTheOtherEdge() {
        assertEquals(.99f, resizeCropEdge(.94f, .97f, step, min), tolerance)
        assertEquals(.97f, resizeCropEdge(.94f, .97f, 0f, min), tolerance)
        assertEquals(.97f, resizeCropEdge(.94f, .97f, -step, min), tolerance)
    }

    @Test fun ordinaryCropsStillRespectTheUsualMinimumAndUnitBoundary() {
        assertEquals(.28f, resizeCropEdge(.20f, .29f, -step, min), tolerance)
        assertEquals(.40f, resizeCropEdge(.20f, .40f, 0f, min), tolerance)
        assertEquals(1f, resizeCropEdge(.20f, .99f, step, min), tolerance)
    }
}
