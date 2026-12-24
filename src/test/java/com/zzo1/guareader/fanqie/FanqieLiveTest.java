package com.zzo1.guareader.fanqie;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Opt-in anonymous smoke check. No credentials or complete chapter text are saved. */
@EnabledIfEnvironmentVariable(named = "GUA_READER_FANQIE_SMOKE", matches = "true")
class FanqieLiveTest {
    @Test
    void readsOfficialPublicChapterAndDrawsItsNativeFont() throws Exception {
        FanqieClient client = new FanqieClient();
        FanqieBook book = client.getBook(FanqieClientTest.BOOK);
        assertFalse(book.chapters().isEmpty());
        FanqieChapter chapter = client.getChapter(FanqieClientTest.ITEM, () -> {
            fail("Anonymous public chapter should not need credentials");
            return "";
        });
        assertEquals(book.id(), chapter.bookId());
        assertTrue(chapter.content().length() > 100);
        assertNotNull(chapter.font());
        assertTrue(chapter.content().codePoints().filter(FanqieFont::usesPrivateGlyph).allMatch(chapter.font()::canDisplay));
        // A short native-font specimen for visual verification, never the complete chapter.
        BufferedImage image = new BufferedImage(920, 145, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(new Color(30, 31, 34));
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        graphics.setColor(new Color(169, 183, 198));
        graphics.setFont(new Font("Microsoft YaHei", Font.PLAIN, 18));
        graphics.drawString("番茄官网字体 → Java 原生绘制（仅 28 字样本）", 20, 32);
        Font font = chapter.font().deriveFont(24f);
        Font fallback = new Font("Microsoft YaHei", Font.PLAIN, 24);
        graphics.setRenderingHint(java.awt.RenderingHints.KEY_TEXT_ANTIALIASING,
                java.awt.RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        int x = 20;
        for (char ch : chapter.content().replaceAll("\\s+", " ").substring(0, 28).toCharArray()) {
            Font selected = FanqieFont.usesPrivateGlyph(ch) ? font : fallback;
            graphics.setFont(selected);
            if (FanqieFont.usesPrivateGlyph(ch)) {
                assertFalse(selected.createGlyphVector(graphics.getFontRenderContext(), String.valueOf(ch))
                        .getGlyphVisualBounds(0).getBounds2D().isEmpty(), "Private glyph must have visible ink");
            }
            graphics.drawString(String.valueOf(ch), x, 85);
            x += graphics.getFontMetrics().charWidth(ch);
        }
        graphics.dispose();
        Path output = Path.of("build", "qa", "fanqie-font.png");
        Files.createDirectories(output.getParent());
        ImageIO.write(image, "png", output.toFile());
    }
}