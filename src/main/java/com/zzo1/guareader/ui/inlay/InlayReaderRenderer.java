package com.zzo1.guareader.ui.inlay;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorCustomElementRenderer;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.ex.util.EditorUtil;
import com.intellij.openapi.editor.impl.FontInfo;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.zzo1.guareader.service.ReaderSnapshot;
import org.jetbrains.annotations.NotNull;

import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;

/** Draws the current page as ordinary comments, without a card, border, or custom background. */
final class InlayReaderRenderer implements EditorCustomElementRenderer {
    private static final int HORIZONTAL_GAP = 2;
    private static final String PREVIOUS_LABEL = "‹ 上一页";
    private static final String NEXT_LABEL = "下一页 ›";
    private static final String LABEL_GAP = "  ";

    private final Editor editor;
    private final ReaderSnapshot snapshot;
    private final CommentStyleResolver.CommentStyle commentStyle;
    private final List<String> contentLines;

    InlayReaderRenderer(
            Editor editor,
            int anchorOffset,
            ReaderSnapshot snapshot
    ) {
        this.editor = editor;
        this.snapshot = snapshot;
        this.commentStyle = CommentStyleResolver.resolve(editor, anchorOffset);
        this.contentLines = snapshot.content().lines().toList();
    }

    @Override
    public int calcWidthInPixels(@NotNull Inlay inlay) {
        int measured = Math.max(
                textWidth(commentLine(headerMetadata())),
                textWidth(commentLine(navigationLine()))
        );
        for (String line : contentLines) {
            measured = Math.max(measured, textWidth(commentLine(line)));
        }
        int visibleWidth = Math.max(120, editor.getScrollingModel().getVisibleArea().width - 20);
        return Math.min(
                visibleWidth,
                Math.max(120, commentStyle.indentPixels() + measured + HORIZONTAL_GAP * 2)
        );
    }

    @Override
    public int calcHeightInPixels(@NotNull Inlay inlay) {
        return editor.getLineHeight() * (2 + contentLines.size());
    }

    @Override
    public void paint(
            @NotNull Inlay inlay,
            @NotNull Graphics graphics,
            @NotNull Rectangle targetRegion,
            @NotNull TextAttributes textAttributes
    ) {
        Graphics2D canvas = (Graphics2D) graphics.create();
        try {
            canvas.setColor(commentStyle.foreground());
            int x = targetRegion.x + commentStyle.indentPixels() + HORIZONTAL_GAP;
            int y = targetRegion.y + editor.getAscent();

            drawEditorText(canvas, commentLine(headerMetadata()), x, y);
            y += editor.getLineHeight();
            for (String line : contentLines) {
                drawEditorText(canvas, commentLine(line), x, y);
                y += editor.getLineHeight();
            }
            drawEditorText(canvas, commentLine(navigationLine()), x, y);
        } finally {
            canvas.dispose();
        }
    }

    Navigation navigationAt(Point point, Rectangle bounds) {
        if (point == null || bounds == null) {
            return Navigation.NONE;
        }
        int x = bounds.x
                + commentStyle.indentPixels()
                + HORIZONTAL_GAP
                + textWidth(commentStyle.prefix());
        int y = bounds.y + editor.getLineHeight() * (1 + contentLines.size());
        Rectangle previous = new Rectangle(x, y, textWidth(PREVIOUS_LABEL), editor.getLineHeight());
        if (previous.contains(point)) {
            return Navigation.PREVIOUS;
        }
        x += previous.width + textWidth(LABEL_GAP);
        Rectangle next = new Rectangle(x, y, textWidth(NEXT_LABEL), editor.getLineHeight());
        return next.contains(point) ? Navigation.NEXT : Navigation.NONE;
    }

    private int textWidth(String text) {
        int width = 0;
        for (int offset = 0; offset < text.length(); offset++) {
            char character = text.charAt(offset);
            FontInfo font = EditorUtil.fontForChar(character, commentStyle.fontStyle(), editor);
            width += font.charWidth(character);
        }
        return width;
    }

    private void drawEditorText(Graphics2D canvas, String text, int x, int baseline) {
        int cursor = x;
        Font previousFont = null;
        for (int offset = 0; offset < text.length(); offset++) {
            char character = text.charAt(offset);
            FontInfo fontInfo = EditorUtil.fontForChar(character, commentStyle.fontStyle(), editor);
            Font font = fontInfo.getFont();
            if (!font.equals(previousFont)) {
                canvas.setFont(font);
                previousFont = font;
            }
            canvas.drawString(String.valueOf(character), cursor, baseline);
            cursor += fontInfo.charWidth(character);
        }
    }

    private String navigationLine() {
        return PREVIOUS_LABEL + LABEL_GAP + NEXT_LABEL;
    }

    private String headerMetadata() {
        return snapshot.chapterTitle() + "  ·  " + snapshot.pageNumber() + "/" + snapshot.pageCount();
    }

    private String commentLine(String content) {
        return commentStyle.prefix() + content + commentStyle.suffix();
    }

    enum Navigation {
        NONE,
        PREVIOUS,
        NEXT
    }
}
