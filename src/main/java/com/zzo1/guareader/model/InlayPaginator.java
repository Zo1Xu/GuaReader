package com.zzo1.guareader.model;

import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;

/** Paginates a book into small pages that can be shown completely inside the code-line reader. */
public final class InlayPaginator {
    private InlayPaginator() {
    }

    public static List<BookPage> paginate(Book book, int minimum, int maximum, int lineLimit) {
        int safeMinimum = Math.clamp(minimum, 8, 120);
        int safeMaximum = Math.clamp(maximum, safeMinimum, 120);
        int safeLineLimit = Math.clamp(lineLimit, 1, 8);
        long seed = 31L * book.id().hashCode()
                + 17L * safeMinimum
                + 13L * safeMaximum
                + safeLineLimit;
        SplittableRandom random = new SplittableRandom(seed);
        List<BookPage> pages = new ArrayList<>();

        for (int chapterIndex = 0; chapterIndex < book.chapters().size(); chapterIndex++) {
            Chapter chapter = book.chapters().get(chapterIndex);
            String content = chapter.content();
            int cursor = skipWhitespace(content, 0);
            while (cursor < content.length()) {
                int pageStart = cursor;
                int pageEnd = cursor;
                List<String> lines = new ArrayList<>(safeLineLimit);

                while (cursor < content.length() && lines.size() < safeLineLimit) {
                    int desired = safeMinimum == safeMaximum
                            ? safeMinimum
                            : random.nextInt(safeMinimum, safeMaximum + 1);
                    int end = chooseEnd(content, cursor, safeMinimum, safeMaximum, desired);
                    String line = normalize(content.substring(cursor, end));
                    pageEnd = end;
                    cursor = skipWhitespace(content, end);
                    if (!line.isEmpty()) {
                        lines.add(line);
                    }
                }

                if (lines.isEmpty()) {
                    break;
                }
                pages.add(new BookPage(
                        chapterIndex,
                        pageStart,
                        pageEnd,
                        chapter.title(),
                        String.join("\n", lines)
                ));
            }
        }

        if (pages.isEmpty()) {
            Chapter first = book.chapters().getFirst();
            pages.add(new BookPage(0, 0, 0, first.title(), "（本章节没有可显示的文字）"));
        }
        return List.copyOf(pages);
    }

    private static int chooseEnd(
            String text,
            int start,
            int minimum,
            int maximum,
            int desired
    ) {
        int remaining = text.codePointCount(start, text.length());
        if (remaining <= desired) {
            return text.length();
        }
        int minimumEnd = text.offsetByCodePoints(start, Math.min(minimum, remaining));
        int desiredEnd = text.offsetByCodePoints(start, desired);
        int maximumEnd = text.offsetByCodePoints(start, Math.min(maximum, remaining));

        for (int offset = desiredEnd; offset >= minimumEnd; offset--) {
            if (offset < text.length()
                    && Character.isWhitespace(text.charAt(offset))
                    && visibleLength(text, start, offset) >= minimum) {
                return offset;
            }
        }
        for (int offset = desiredEnd; offset < maximumEnd; offset++) {
            if (Character.isWhitespace(text.charAt(offset))) {
                return offset;
            }
        }
        return desiredEnd;
    }

    private static int visibleLength(String text, int start, int end) {
        String candidate = normalize(text.substring(start, end));
        return candidate.codePointCount(0, candidate.length());
    }

    private static int skipWhitespace(String text, int start) {
        int offset = start;
        while (offset < text.length()) {
            int codePoint = text.codePointAt(offset);
            if (!Character.isWhitespace(codePoint)) {
                break;
            }
            offset += Character.charCount(codePoint);
        }
        return offset;
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }
}
