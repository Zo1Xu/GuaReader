package com.zzo1.guareader.ui;

import com.zzo1.guareader.fanqie.FanqieFont;

import javax.swing.JTextPane;
import javax.swing.text.AttributeSet;
import javax.swing.text.DefaultStyledDocument;
import javax.swing.text.SimpleAttributeSet;
import java.awt.Font;

/** Uses the chapter font only for private-use glyphs; all other text follows reader settings. */
public final class ReaderTextPane extends JTextPane {
    private static final String GLYPH_FONT = "guaReader.chapterFont";

    public ReaderTextPane() {
        super(new DefaultStyledDocument() {
            @Override
            public Font getFont(AttributeSet attributes) {
                Object custom = attributes.getAttribute(GLYPH_FONT);
                return custom instanceof Font font ? font : super.getFont(attributes);
            }
        });
    }

    public void applyChapterFont(Font font) {
        var document = getStyledDocument();
        document.setCharacterAttributes(0, document.getLength(), new SimpleAttributeSet(), true);
        if (font == null) return;
        String text = getText();
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        attributes.addAttribute(GLYPH_FONT, font.deriveFont(getFont().getStyle(), getFont().getSize2D()));
        int runStart = -1;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            int length = Character.charCount(codePoint);
            if (FanqieFont.usesPrivateGlyph(codePoint)) {
                if (runStart < 0) {
                    runStart = offset;
                }
            } else if (runStart >= 0) {
                document.setCharacterAttributes(runStart, offset - runStart, attributes, false);
                runStart = -1;
            }
            offset += length;
        }
        if (runStart >= 0) {
            document.setCharacterAttributes(runStart, text.length() - runStart, attributes, false);
        }
    }

    @Override
    public boolean getScrollableTracksViewportWidth() {
        return true;
    }
}