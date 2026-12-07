// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperImmersive, https://github.com/Lewewe/HyperImmersive)
package com.os4.immersive

import org.junit.Assert.*
import org.junit.Test

class PhotoCropTest {
    @Test fun justFittingImageDoesNotCrashWhenBoundsDifferByOneFloatStep() {
        val start = 958.68f
        val end = 1958.68f
        val size = 1000f
        assertTrue(end - size > start)
        for (drag in listOf(-5000f, start, 5000f)) {
            assertEquals(start, clampPhotoOffset(drag, start, end, size), 0f)
        }
    }

    @Test fun zoomedImageCanPanButCannotExposeSpaceInsideTheFrame() {
        assertEquals(-900f, clampPhotoOffset(-2000f, 100f, 1100f, 2000f), 0f)
        assertEquals(-400f, clampPhotoOffset(-400f, 100f, 1100f, 2000f), 0f)
        assertEquals(100f, clampPhotoOffset(500f, 100f, 1100f, 2000f), 0f)
    }

    @Test fun returningFromZoomToTheMinimumLocksTheFittingAxis() {
        val start = 958.68f
        val end = 1958.68f
        for (zoom in listOf(5f, 2f, 1.001f, 1f)) {
            val size = 1000f * zoom
            val offset = clampPhotoOffset(-5000f, start, end, size)
            assertTrue(offset <= start)
            assertTrue(offset + size >= end - 0.001f)
        }
    }
}
