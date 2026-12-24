package com.zzo1.guareader.ui;

import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Selects a single Swing font that can display the current page, including CJK text. */
public final class ReaderFontResolver {
    private static final int MAX_CACHED_FONTS = 64;
    private static final String[] CJK_FALLBACKS = {
            "Microsoft YaHei UI",
            "Microsoft YaHei",
            "Noto Sans Mono CJK SC",
            "Noto Sans CJK SC",
            "Sarasa Mono SC",
            "SimSun",
            Font.DIALOG_INPUT,
            Font.DIALOG
    };
    private static final Map<FontKey, Font> FONT_CACHE = new LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<FontKey, Font> eldest) {
            return size() > MAX_CACHED_FONTS;
        }
    };

    private ReaderFontResolver() {
    }

    public static Font resolve(String preferredFamily, int style, int size, String sample) {
        Font best = cachedFont(preferredFamily, style, size);
        int bestMissing = missingGlyphs(best, sample);
        if (bestMissing == 0) {
            return best;
        }

        for (String fallback : CJK_FALLBACKS) {
            if (Objects.equals(fallback, preferredFamily)) {
                continue;
            }
            Font candidate = cachedFont(fallback, style, size);
            int missing = missingGlyphs(candidate, sample);
            if (missing < bestMissing) {
                best = candidate;
                bestMissing = missing;
            }
            if (missing == 0) {
                return candidate;
            }
        }
        return best;
    }

    private static Font cachedFont(String family, int style, int size) {
        FontKey key = new FontKey(family, style, size);
        synchronized (FONT_CACHE) {
            return FONT_CACHE.computeIfAbsent(key, ignored -> new Font(family, style, size));
        }
    }

    private static int missingGlyphs(Font font, String sample) {
        if (sample == null || sample.isEmpty()) {
            return 0;
        }
        int missing = 0;
        for (int offset = 0; offset < sample.length(); ) {
            int codePoint = sample.codePointAt(offset);
            if (!Character.isWhitespace(codePoint)
                    && !Character.isISOControl(codePoint)
                    && !font.canDisplay(codePoint)) {
                missing++;
            }
            offset += Character.charCount(codePoint);
        }
        return missing;
    }

    private record FontKey(String family, int style, int size) {
    }
}
