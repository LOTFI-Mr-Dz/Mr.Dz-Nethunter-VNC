package com.lotfi.mrdzvnc

import com.lotfi.mrdzvnc.display.DisplayGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DisplayGeometryTest {
    @Test fun viewportDimensionsAreEvenAndWithinLimit() {
        val size = DisplayGeometry.fromViewport(1081, 2341)
        assertEquals(1080, size.width)
        assertEquals(2340, size.height)
        assertTrue(size.width <= 8192 && size.height <= 8192)
    }

    @Test fun oversizedViewportIsScaledDown() {
        val size = DisplayGeometry.fromViewport(12000, 8000)
        assertTrue(size.width <= 8192)
        assertTrue(size.height <= 8192)
        assertEquals(0, size.width % 2)
        assertEquals(0, size.height % 2)
    }

    @Test fun fitScaleUsesSmallerAxis() {
        assertEquals(0.5f, DisplayGeometry.fitScale(960, 540, 1920, 1080), 0.0001f)
    }
}
