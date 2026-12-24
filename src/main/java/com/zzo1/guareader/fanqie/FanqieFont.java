package com.zzo1.guareader.fanqie;

import com.itextpdf.io.font.woff2.Woff2Converter;

import java.awt.Font;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Chapter text is never persisted; the Java runtime manages native font lifetime. */
public final class FanqieFont {
    private static final int MAX_FONT_BYTES = 16 * 1024 * 1024;

    private FanqieFont() {
    }

    public static Font decode(byte[] bytes) throws IOException {
        try {
            if (bytes.length < 48 || !Woff2Converter.isWoff2Font(bytes)) {
                throw new IOException("官网字体格式不正确，请重试。");
            }
            long expandedSize = Integer.toUnsignedLong(ByteBuffer.wrap(bytes).getInt(16));
            if (expandedSize < 12 || expandedSize > MAX_FONT_BYTES) {
                throw new IOException("官网字体大小超出限制。");
            }
            byte[] ttf = Woff2Converter.convert(bytes);
            if (ttf.length > MAX_FONT_BYTES) throw new IOException("官网字体大小超出限制。");
            return Font.createFont(Font.TRUETYPE_FONT, new ByteArrayInputStream(ttf));
        } catch (IOException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IOException("官网字体无法加载，请重试。", exception);
        }
    }

    public static boolean usesPrivateGlyph(int codePoint) {
        return Character.getType(codePoint) == Character.PRIVATE_USE;
    }

    public static String withoutPrivateGlyphs(String text) {
        StringBuilder result = new StringBuilder();
        text.codePoints().filter(code -> !usesPrivateGlyph(code)).forEach(result::appendCodePoint);
        return result.toString();
    }
}