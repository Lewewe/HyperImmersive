// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperMusicCover-Enhanced, https://github.com/Lewewe/HyperMusicCover-Enhanced)
package com.os4.immersive;

import org.junit.Test;
import static org.junit.Assert.*;

public class CoverBackdropPaletteTest {
    @Test public void meshKeepsTheArtworksSpatialColours() {
        int[] pixels = new int[1024];
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) pixels[y * 32 + x] = 0xff000000 | (y / 8 * 60) << 8 | (x / 8 * 60);
        }
        int[] mesh = CoverBackdropPalette.meshSamples(pixels);
        assertEquals(16, mesh.length);
        assertEquals(0xff000000, mesh[0]);
        assertEquals(0xff0000b4, mesh[3]);
        assertEquals(0xff00b400, mesh[12]);
        assertEquals(0xff00b4b4, mesh[15]);
    }

    @Test(expected = IllegalArgumentException.class) public void meshRejectsUnexpectedSampleSizes() {
        CoverBackdropPalette.meshSamples(new int[16]);
    }

    @Test public void retainsFrequentDistinctColorsAndIgnoresTransparentPixels() {
        int[] colors = CoverBackdropPalette.colors(new int[]{
                0xffff0000, 0xffff0000, 0xfffe0101, 0xff00ff00, 0xff0000ff,
                0x00ffffff, 0x00ffffff, 0x00ffffff});
        assertEquals(3, colors.length);
        assertTrue(((colors[0] >>> 16) & 255) >= 254);
        assertEquals(0xff0000ff, colors[1]);
        assertEquals(0xff00ff00, colors[2]);
    }

    @Test public void monochromeAndTransparentArtworkHaveUsablePalettes() {
        assertArrayEquals(new int[]{0xff808080},
                CoverBackdropPalette.colors(new int[]{0xff808080, 0xff818181}));
        assertArrayEquals(new int[]{0xff000000},
                CoverBackdropPalette.colors(new int[]{0x00000000}));
    }

    @Test public void regionsStayStableAndWithinTheRequestedOpacityRange() {
        int[] colors = {0xffcc5533, 0xff3366aa, 0xff998877};
        float[][] a = CoverBackdropPalette.regions(colors);
        float[][] b = CoverBackdropPalette.regions(colors.clone());
        for (int i = 0; i < a.length; i++) {
            assertArrayEquals(a[i], b[i], 0f);
            assertTrue(a[i][0] >= 0.1f && a[i][0] <= 0.9f);
            assertTrue(a[i][1] > i / 3f && a[i][1] < (i + 1) / 3f);
            assertTrue(a[i][3] >= 0.30f && a[i][3] <= 0.40f);
        }
        assertFalse(java.util.Arrays.equals(a[0],
                CoverBackdropPalette.regions(new int[]{0xff112233})[0]));
    }
}
