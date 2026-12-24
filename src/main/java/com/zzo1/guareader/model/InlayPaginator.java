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
                    String line = normalize(content, cursor, end);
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
        int length = text.length();
        int minimumEnd = length;
        int desiredEnd = length;
        int offset = start;
        int count = 0;

        while (offset < length && count < maximum) {
            if (count == minimum) {
                minimumEnd = offset;
            }
            if (count == desired) {
                desiredEnd = offset;
            }
            offset += Character.charCount(text.codePointAt(offset));
            count++;
        }
        if (count == minimum) {
            minimumEnd = offset;
        }
        if (count == desired) {
            desiredEnd = offset;
        }
        int maximumEnd = offset;

        if (offset == length && count <= desired) {
            return length;
        }

        for (int candidate = desiredEnd; candidate >= minimumEnd; candidate--) {
            if (candidate < length && Character.isWhitespace(text.charAt(candidate))) {
                if (visibleLength(text, start, candidate) >= minimum) {
                    return candidate;
                }
                break;
            }
        }
        for (int candidate = desiredEnd; candidate < maximumEnd; candidate++) {
            if (Character.isWhitespace(text.charAt(candidate))) {
                return candidate;
            }
        }
        return desiredEnd;
    }

    private static int visibleLength(String text, int start, int end) {
        int left = trimLeadingWhitespace(text, start, end);
        int right = trimTrailingWhitespace(text, left, end);
        int count = 0;
        boolean inAsciiWhitespace = false;
        for (int offset = left; offset < right; ) {
            int codePoint = text.codePointAt(offset);
            if (isAsciiWhitespace(codePoint)) {
                if (!inAsciiWhitespace) {
                    count++;
                    inAsciiWhitespace = true;
                }
            } else {
                inAsciiWhitespace = false;
                count++;
            }
            offset += Character.charCount(codePoint);
        }
        return count;
    }

    private static int skipWhitespace(String text, int start) {
        return trimLeadingWhitespace(text, start, text.length());
    }

    private static int trimLeadingWhitespace(String text, int start, int end) {
        int offset = start;
        while (offset < end) {
            int codePoint = text.codePointAt(offset);
            if (!Character.isWhitespace(codePoint)) {
                break;
            }
            offset += Character.charCount(codePoint);
        }
        return offset;
    }

    private static int trimTrailingWhitespace(String text, int start, int end) {
        int offset = end;
        while (offset > start) {
            int codePoint = text.codePointBefore(offset);
            if (!Character.isWhitespace(codePoint)) {
                break;
            }
            offset -= Character.charCount(codePoint);
        }
        return offset;
    }

    private static String normalize(String text, int start, int end) {
        int left = trimLeadingWhitespace(text, start, end);
        int right = trimTrailingWhitespace(text, left, end);
        if (left >= right) {
            return "";
        }
        StringBuilder normalized = null;
        boolean inAsciiWhitespace = false;
        for (int offset = left; offset < right; offset++) {
            char ch = text.charAt(offset);
            if (isAsciiWhitespace(ch)) {
                if (!inAsciiWhitespace) {
                    if (ch != ' ') {
                        if (normalized == null) {
                            normalized = new StringBuilder(right - left);
                            normalized.append(text, left, offset);
                        }
                        normalized.append(' ');
                    } else if (normalized != null) {
                        normalized.append(' ');
                    }
                    inAsciiWhitespace = true;
                } else if (normalized == null) {
                    normalized = new StringBuilder(right - left);
                    normalized.append(text, left, offset);
                }
            } else {
                inAsciiWhitespace = false;
                if (normalized != null) {
                    normalized.append(ch);
                }
            }
        }
        return normalized == null ? text.substring(left, right) : normalized.toString();
    }

    private static boolean isAsciiWhitespace(int codePoint) {
        return codePoint == ' '
                || codePoint == '\t'
                || codePoint == '\n'
                || codePoint == '\r'
                || codePoint == '\f'
                || codePoint == '\u000B';
    }
}
