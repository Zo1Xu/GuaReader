package com.zzo1.guareader.ui;

import java.awt.Font;
import java.util.LinkedHashSet;
import java.util.Set;

/** Selects a single Swing font that can display the current page, including CJK text. */
public final class ReaderFontResolver {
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

    private ReaderFontResolver() {
    }

    public static Font resolve(String preferredFamily, int style, int size, String sample) {
        Set<String> families = new LinkedHashSet<>();
        families.add(preferredFamily);
        for (String fallback : CJK_FALLBACKS) {
            families.add(fallback);
        }

        Font best = new Font(preferredFamily, style, size);
        int bestMissing = missingGlyphs(best, sample);
        if (bestMissing == 0) {
            return best;
        }

        for (String family : families) {
            Font candidate = new Font(family, style, size);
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
}
