package com.zzo1.guareader.ui.inlay;

import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorCustomElementRenderer;
import com.intellij.openapi.editor.Inlay;
import com.intellij.openapi.editor.ex.util.EditorUtil;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.zzo1.guareader.fanqie.FanqieFont;
import com.zzo1.guareader.service.ReaderSnapshot;
import com.zzo1.guareader.ui.ReaderFontResolver;
import org.jetbrains.annotations.NotNull;

import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.util.List;

/** Draws the current page as ordinary comments, without a card, border, or custom background. */
final class InlayReaderRenderer implements EditorCustomElementRenderer {
    private static final String PREVIOUS_LABEL = "‹ 上一页";
    private static final String NEXT_LABEL = "下一页 ›";
    private static final String LABEL_GAP = "  ";

    private final Editor editor;
    private ReaderSnapshot snapshot;
    private CommentStyleResolver.CommentStyle commentStyle;
    private List<String> contentLines;
    private Font chapterFont;
    private int cachedMeasuredWidth = -1;

    InlayReaderRenderer(
            Editor editor,
            int anchorOffset,
            ReaderSnapshot snapshot
    ) {
        this.editor = editor;
        this.commentStyle = CommentStyleResolver.resolve(editor, anchorOffset);
        updateSnapshot(snapshot);
    }

    void updateSnapshot(ReaderSnapshot next) {
        this.snapshot = next;
        this.contentLines = next.content().lines().toList();
        this.chapterFont = deriveChapterFont(next.contentFont());
        this.cachedMeasuredWidth = -1;
    }

    void refreshStyle(int anchorOffset) {
        this.commentStyle = CommentStyleResolver.resolve(editor, anchorOffset);
        this.chapterFont = deriveChapterFont(snapshot == null ? null : snapshot.contentFont());
        this.cachedMeasuredWidth = -1;
    }

    private Font deriveChapterFont(Font base) {
        return base == null
                ? null
                : base.deriveFont(commentStyle.fontStyle(), editor.getColorsScheme().getEditorFontSize2D());
    }

    @Override
    public int calcWidthInPixels(@NotNull Inlay inlay) {
        if (cachedMeasuredWidth < 0) {
            int measured = Math.max(
                    textWidth(commentLine(headerMetadata())),
                    textWidth(commentLine(navigationLine()))
            );
            for (String line : contentLines) {
                measured = Math.max(measured, textWidth(commentLine(line)));
            }
            cachedMeasuredWidth = measured;
        }
        int visibleWidth = Math.max(120, editor.getScrollingModel().getVisibleArea().width - 20);
        return Math.min(
                visibleWidth,
                Math.max(120, commentStyle.indentPixels() + cachedMeasuredWidth)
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
            int x = targetRegion.x + commentStyle.indentPixels();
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
        if (text.isEmpty()) {
            return 0;
        }
        int width = 0;
        var component = editor.getContentComponent();
        Font runFont = null;
        int runStart = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            int charCount = Character.charCount(codePoint);
            Font font = resolveFont(codePoint);
            if (runFont == null) {
                runFont = font;
                runStart = offset;
            } else if (!font.equals(runFont)) {
                width += component.getFontMetrics(runFont).stringWidth(text.substring(runStart, offset));
                runFont = font;
                runStart = offset;
            }
            offset += charCount;
        }
        if (runFont != null && runStart < text.length()) {
            width += component.getFontMetrics(runFont).stringWidth(text.substring(runStart));
        }
        return width;
    }

    private void drawEditorText(Graphics2D canvas, String text, int x, int baseline) {
        if (text.isEmpty()) {
            return;
        }
        int cursor = x;
        Font runFont = null;
        int runStart = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            int charCount = Character.charCount(codePoint);
            Font font = resolveFont(codePoint);
            if (runFont == null) {
                runFont = font;
                runStart = offset;
            } else if (!font.equals(runFont)) {
                cursor = drawRun(canvas, runFont, text.substring(runStart, offset), cursor, baseline);
                runFont = font;
                runStart = offset;
            }
            offset += charCount;
        }
        if (runFont != null && runStart < text.length()) {
            drawRun(canvas, runFont, text.substring(runStart), cursor, baseline);
        }
    }

    private static int drawRun(Graphics2D canvas, Font font, String run, int x, int baseline) {
        canvas.setFont(font);
        canvas.drawString(run, x, baseline);
        return x + canvas.getFontMetrics(font).stringWidth(run);
    }

    private Font resolveFont(int codePoint) {
        if (chapterFont != null && FanqieFont.usesPrivateGlyph(codePoint)) {
            return chapterFont;
        }
        if (codePoint <= 0xFFFF) {
            return EditorUtil.fontForChar((char) codePoint, commentStyle.fontStyle(), editor).getFont();
        }
        Font primary = EditorUtil.fontForChar(' ', commentStyle.fontStyle(), editor).getFont();
        if (primary.canDisplay(codePoint)) {
            return primary;
        }
        return ReaderFontResolver.resolve(
                editor.getColorsScheme().getEditorFontName(),
                commentStyle.fontStyle(),
                Math.round(editor.getColorsScheme().getEditorFontSize2D()),
                new String(Character.toChars(codePoint))
        );
    }

    private String navigationLine() {
        return PREVIOUS_LABEL + LABEL_GAP + NEXT_LABEL;
    }

    private String headerMetadata() {
        if (snapshot.errorMessage() != null && !snapshot.errorMessage().isBlank()) {
            return snapshot.errorMessage();
        }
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
