package dev.g9.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GridCardSideTest {
    @Test fun compact240KeepsExactlyThreeCardsWithVisibleGutters() {
        val side = gridCardSide(240, 8, 5)
        assertEquals(71, side)
        assertTrue(3 * side + 2 * 5 + 2 * 8 <= 240)
        assertTrue(3 * (side + 1) + 2 * 5 + 2 * 8 > 240)
    }

    @Test fun higherDensityUsesSameProportionsAndNeverNegative() {
        assertEquals(142, gridCardSide(480, 16, 10))
        assertEquals(1, gridCardSide(0, 8, 5))
    }
}
