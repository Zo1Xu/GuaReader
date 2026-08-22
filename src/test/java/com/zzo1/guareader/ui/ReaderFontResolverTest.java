package com.zzo1.guareader.ui;

import org.junit.jupiter.api.Test;

import java.awt.Font;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ReaderFontResolverTest {
    @Test
    void selectsAFontThatCanDisplayChineseText() {
        String sample = "世界上最简单的会计书：第一章";

        Font resolved = ReaderFontResolver.resolve("JetBrains Mono", Font.PLAIN, 14, sample);

        assertEquals(-1, resolved.canDisplayUpTo(sample));
    }
}
