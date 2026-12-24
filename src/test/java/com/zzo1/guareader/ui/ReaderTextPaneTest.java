package com.zzo1.guareader.ui;

import org.junit.jupiter.api.Test;

import javax.swing.SwingUtilities;
import javax.swing.text.DefaultStyledDocument;
import java.awt.Font;

import static org.junit.jupiter.api.Assertions.*;

class ReaderTextPaneTest {
    @Test
    void fontOnlyAppliesToPrivateGlyphsAndIsRemovedForLocalReading() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            ReaderTextPane pane = new ReaderTextPane();
            pane.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 16));
            Font chapterFont = new Font(Font.SERIF, Font.PLAIN, 12);
            pane.setText("正文\uE000\uE001\uE002终\uE003\nBUILD SUCCESSFUL");
            pane.applyChapterFont(chapterFont);
            var document = (DefaultStyledDocument) pane.getStyledDocument();
            assertEquals(Font.SERIF, document.getFont(document.getCharacterElement(2).getAttributes()).getFamily());
            assertEquals(Font.SERIF, document.getFont(document.getCharacterElement(3).getAttributes()).getFamily());
            assertEquals(Font.SERIF, document.getFont(document.getCharacterElement(4).getAttributes()).getFamily());
            assertNotEquals(Font.SERIF, document.getFont(document.getCharacterElement(5).getAttributes()).getFamily());
            assertEquals(Font.SERIF, document.getFont(document.getCharacterElement(6).getAttributes()).getFamily());
            assertNotEquals(Font.SERIF, document.getFont(document.getCharacterElement(0).getAttributes()).getFamily());
            pane.setText("本地\uE000内容");
            pane.applyChapterFont(null);
            assertNotEquals(Font.SERIF, document.getFont(document.getCharacterElement(2).getAttributes()).getFamily());
        });
    }
}