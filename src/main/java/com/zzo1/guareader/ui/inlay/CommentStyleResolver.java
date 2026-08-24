package com.zzo1.guareader.ui.inlay;

import com.intellij.lang.Commenter;
import com.intellij.lang.LanguageCommenters;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;

import java.awt.Color;
import java.awt.Font;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves the actual comment token at the inlay's source line, then falls back to IDE defaults. */
final class CommentStyleResolver {
    private static final Delimiters JAVA_LINE_COMMENT = new Delimiters("// ", "");
    private static final Pattern BLOCK_INTERIOR = Pattern.compile("^(\\*+)([\\t ]+|(?=/)|$)");

    private CommentStyleResolver() {
    }

    static CommentStyle resolve(Editor editor, int anchorOffset) {
        Document document = editor.getDocument();
        int safeOffset = Math.clamp(anchorOffset, 0, document.getTextLength());
        int line = document.getLineNumber(safeOffset);
        int lineStart = document.getLineStartOffset(line);
        int lineEnd = document.getLineEndOffset(line);
        CommentMatch match = findComment(editor.getProject(), document, line);
        EditorColorsScheme scheme = editor.getColorsScheme();
        TextAttributes defaults = scheme.getAttributes(DefaultLanguageHighlighterColors.LINE_COMMENT);
        TextAttributes attributes = match == null
                ? defaults
                : attributesAt(editor, match.styleOffset(), defaults);
        Delimiters fallback = defaultDelimiters(editor.getProject(), document);
        CommentPresentation presentation = match == null
                ? new CommentPresentation(fallback, -1)
                : inferPresentation(match.lineText(), fallback);
        Delimiters delimiters = presentation.delimiters();

        int fontStyle = resolvedFontStyle(attributes, defaults);
        Color foreground = attributes == null ? null : attributes.getForegroundColor();
        if (foreground == null && defaults != null) {
            foreground = defaults.getForegroundColor();
        }
        if (foreground == null) {
            foreground = scheme.getDefaultForeground();
        }
        int alignmentOffset;
        if (match == null) {
            alignmentOffset = firstVisibleOffset(document, lineStart, lineEnd, new TextRange(lineStart, lineEnd));
        } else if (presentation.markerIndex() >= 0) {
            alignmentOffset = lineStart + Math.min(presentation.markerIndex(), lineEnd - lineStart);
        } else {
            alignmentOffset = match.styleOffset();
        }
        int indentPixels = Math.max(
                0,
                editor.offsetToXY(alignmentOffset).x - editor.offsetToXY(lineStart).x
        );
        return new CommentStyle(delimiters.prefix(), delimiters.suffix(), fontStyle, foreground, indentPixels);
    }

    static Delimiters inferDelimiters(String sourceLine, Delimiters fallback) {
        return inferPresentation(sourceLine, fallback).delimiters();
    }

    static CommentPresentation inferPresentation(String sourceLine, Delimiters fallback) {
        String trimmed = sourceLine.stripLeading();
        int indentation = sourceLine.length() - trimmed.length();

        if (trimmed.startsWith("/**")) {
            boolean closesOnLine = sourceLine.indexOf("*/", indentation + 3) >= 0;
            return closesOnLine
                    ? new CommentPresentation(
                    new Delimiters(markerWithFollowingSpacing(sourceLine, indentation, "/**"), " */"),
                    indentation
            )
                    : new CommentPresentation(new Delimiters("* ", ""), indentation + 1);
        }

        if (trimmed.startsWith("*/")) {
            return new CommentPresentation(new Delimiters("/* ", " */"), indentation);
        }

        Matcher interior = BLOCK_INTERIOR.matcher(trimmed);
        if (interior.find()) {
            return new CommentPresentation(
                    new Delimiters(interior.group(1) + interior.group(2), ""),
                    indentation
            );
        }

        int markupIndex = findOutsideStrings(sourceLine, "<!--");
        if (markupIndex >= 0) {
            return new CommentPresentation(
                    new Delimiters(
                            markerWithFollowingSpacing(sourceLine, markupIndex, "<!--"),
                            sourceLine.indexOf("-->", markupIndex + 4) >= 0 ? " -->" : ""
                    ),
                    markupIndex
            );
        }

        int blockIndex = findOutsideStrings(sourceLine, "/*");
        if (blockIndex >= 0) {
            String marker = sourceLine.startsWith("/**", blockIndex) ? "/**" : "/*";
            boolean closesOnLine = sourceLine.indexOf("*/", blockIndex + marker.length()) >= 0;
            return closesOnLine
                    ? new CommentPresentation(
                    new Delimiters(markerWithFollowingSpacing(sourceLine, blockIndex, marker), " */"),
                    blockIndex
            )
                    : new CommentPresentation(new Delimiters("* ", ""), blockIndex + 1);
        }

        String detectedMarker = null;
        int detectedIndex = -1;
        for (String marker : lineCommentMarkers(fallback)) {
            int index = marker.equals("'")
                    ? sourceLine.indexOf(marker)
                    : findOutsideStrings(sourceLine, marker);
            if (index >= 0 && (detectedIndex < 0 || index < detectedIndex
                    || (index == detectedIndex && marker.length() > detectedMarker.length()))) {
                detectedMarker = marker;
                detectedIndex = index;
            }
        }
        if (detectedMarker != null) {
            return new CommentPresentation(
                    new Delimiters(
                            markerWithFollowingSpacing(sourceLine, detectedIndex, detectedMarker),
                            ""
                    ),
                    detectedIndex
            );
        }

        return new CommentPresentation(fallback, -1);
    }

    private static String[] lineCommentMarkers(Delimiters fallback) {
        String marker = fallback.prefix().stripTrailing();
        if (marker.equals("//")) {
            return new String[]{"///", "//"};
        }
        return marker.isEmpty() ? new String[0] : new String[]{marker};
    }

    private static String markerWithFollowingSpacing(String line, int index, String marker) {
        int end = index + marker.length();
        while (end < line.length() && (line.charAt(end) == ' ' || line.charAt(end) == '\t')) {
            end++;
        }
        return line.substring(index, end);
    }

    private static int findOutsideStrings(String line, String marker) {
        char quote = 0;
        boolean escaped = false;
        for (int index = 0; index <= line.length() - marker.length(); index++) {
            char character = line.charAt(index);
            if (escaped) {
                escaped = false;
                continue;
            }
            if (quote != 0 && character == '\\') {
                escaped = true;
                continue;
            }
            if (quote != 0) {
                if (character == quote) {
                    quote = 0;
                }
                continue;
            }
            if (character == '"' || character == '\'' || character == '`') {
                quote = character;
                continue;
            }
            if (line.startsWith(marker, index)) {
                return index;
            }
        }
        return -1;
    }

    private static TextAttributes attributesAt(Editor editor, int offset, TextAttributes fallback) {
        int textLength = editor.getDocument().getTextLength();
        if (textLength == 0) {
            return fallback;
        }
        HighlighterIterator iterator = editor.getHighlighter().createIterator(Math.clamp(offset, 0, textLength - 1));
        if (iterator.atEnd()) {
            return fallback;
        }
        TextAttributes attributes = iterator.getTextAttributes();
        return attributes == null ? fallback : attributes;
    }

    private static int resolvedFontStyle(TextAttributes attributes, TextAttributes defaults) {
        int fontStyle = attributes == null ? -1 : attributes.getFontType();
        int defaultFontStyle = defaults == null ? -1 : defaults.getFontType();
        return resolvedFontStyle(fontStyle, defaultFontStyle);
    }

    static int resolvedFontStyle(int fontStyle, int defaultFontStyle) {
        int resolved = fontStyle < 0 ? defaultFontStyle : fontStyle;
        if (resolved < 0) {
            resolved = Font.PLAIN;
        }
        return resolved & (Font.BOLD | Font.ITALIC);
    }

    private static CommentMatch findComment(Project project, Document document, int line) {
        if (project == null || project.isDisposed() || document.getTextLength() == 0) {
            return null;
        }
        PsiFile file = PsiDocumentManager.getInstance(project).getPsiFile(document);
        if (file == null) {
            return null;
        }
        int lineStart = document.getLineStartOffset(line);
        int lineEnd = document.getLineEndOffset(line);
        String lineText = document.getText(new TextRange(lineStart, lineEnd));
        return ReadAction.compute(() -> {
            int offset = lineStart;
            while (offset < Math.max(lineStart + 1, lineEnd)) {
                int lookupOffset = Math.min(offset, document.getTextLength() - 1);
                PsiElement leaf = file.findElementAt(lookupOffset);
                if (leaf == null) {
                    offset++;
                    continue;
                }
                PsiComment comment = PsiTreeUtil.getParentOfType(leaf, PsiComment.class, false);
                if (comment != null && comment.getTextRange().getStartOffset() <= lineEnd
                        && comment.getTextRange().getEndOffset() >= lineStart) {
                    int styleOffset = firstVisibleOffset(document, lineStart, lineEnd, comment.getTextRange());
                    return new CommentMatch(lineText, styleOffset);
                }
                int nextOffset = Math.max(offset + 1, leaf.getTextRange().getEndOffset());
                offset = Math.min(nextOffset, Math.max(lineStart + 1, lineEnd));
            }
            return null;
        });
    }

    private static int firstVisibleOffset(Document document, int lineStart, int lineEnd, TextRange commentRange) {
        int start = Math.max(lineStart, commentRange.getStartOffset());
        int end = Math.min(lineEnd, commentRange.getEndOffset());
        CharSequence characters = document.getCharsSequence();
        while (start < end && Character.isWhitespace(characters.charAt(start))) {
            start++;
        }
        return start;
    }

    private static Delimiters defaultDelimiters(Project project, Document document) {
        if (project == null || project.isDisposed()) {
            return JAVA_LINE_COMMENT;
        }
        PsiFile file = PsiDocumentManager.getInstance(project).getPsiFile(document);
        if (file == null) {
            return JAVA_LINE_COMMENT;
        }
        return ReadAction.compute(() -> {
            Commenter commenter = LanguageCommenters.INSTANCE.forLanguage(file.getLanguage());
            if (commenter == null) {
                return JAVA_LINE_COMMENT;
            }
            String linePrefix = commenter.getLineCommentPrefix();
            if (linePrefix != null && !linePrefix.isBlank()) {
                return new Delimiters(linePrefix + " ", "");
            }
            String blockPrefix = commenter.getBlockCommentPrefix();
            String blockSuffix = commenter.getBlockCommentSuffix();
            if (blockPrefix != null && blockSuffix != null) {
                return new Delimiters(blockPrefix + " ", " " + blockSuffix);
            }
            return JAVA_LINE_COMMENT;
        });
    }

    record CommentStyle(String prefix, String suffix, int fontStyle, Color foreground, int indentPixels) {
    }

    record Delimiters(String prefix, String suffix) {
    }

    record CommentPresentation(Delimiters delimiters, int markerIndex) {
    }

    private record CommentMatch(String lineText, int styleOffset) {
    }
}
