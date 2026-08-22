package com.zzo1.guareader.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReaderAppearanceTest {
    @Test
    void normalizesColorsAndClampsInlayLines() {
        ReaderAppearance appearance = new ReaderAppearance(
                false,
                "JetBrains Mono",
                14,
                "a9b7c6",
                "not-a-color",
                false,
                false,
                99,
                4,
                200
        );

        assertEquals("#A9B7C6", appearance.foregroundHex());
        assertEquals("#1E1F22", appearance.backgroundHex());
        assertEquals(8, appearance.inlayMaxLines());
        assertEquals(8, appearance.inlayMinCharsPerLine());
        assertEquals(120, appearance.inlayMaxCharsPerLine());
    }
}
