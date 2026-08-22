package com.zzo1.guareader.model;

import java.util.ArrayList;
import java.util.List;

public final class BookPaginator {
    public static final int MIN_PAGE_SIZE = 240;
    public static final int MAX_PAGE_SIZE = 4_000;

    private BookPaginator() {
    }

    public static List<BookPage> paginate(Book book, int requestedPageSize) {
        int pageSize = Math.clamp(requestedPageSize, MIN_PAGE_SIZE, MAX_PAGE_SIZE);
        List<BookPage> pages = new ArrayList<>();

        for (int chapterIndex = 0; chapterIndex < book.chapters().size(); chapterIndex++) {
            Chapter chapter = book.chapters().get(chapterIndex);
            String content = chapter.content();
            if (content.isBlank()) {
                continue;
            }

            int start = skipWhitespace(content, 0);
            while (start < content.length()) {
                int end = chooseEnd(content, start, pageSize);
                String pageText = content.substring(start, end).strip();
                if (!pageText.isEmpty()) {
                    pages.add(new BookPage(chapterIndex, start, end, chapter.title(), pageText));
                }
                start = skipWhitespace(content, end);
            }
        }

        if (pages.isEmpty()) {
            Chapter first = book.chapters().getFirst();
            pages.add(new BookPage(0, 0, 0, first.title(), "（本章节没有可显示的文字）"));
        }
        return List.copyOf(pages);
    }

    private static int chooseEnd(String content, int start, int pageSize) {
        int hardEnd = Math.min(content.length(), start + pageSize);
        if (hardEnd == content.length()) {
            return hardEnd;
        }

        int preferredMinimum = start + pageSize / 2;
        for (int i = hardEnd; i >= preferredMinimum; i--) {
            if (isStrongBoundary(content.charAt(i - 1))) {
                return i;
            }
        }
        for (int i = hardEnd; i >= preferredMinimum; i--) {
            if (Character.isWhitespace(content.charAt(i - 1))) {
                return i;
            }
        }
        return hardEnd;
    }

    private static boolean isStrongBoundary(char value) {
        return value == '\n'
                || value == '。'
                || value == '！'
                || value == '？'
                || value == '.'
                || value == '!'
                || value == '?'
                || value == ';'
                || value == '；';
    }

    private static int skipWhitespace(String text, int start) {
        int index = start;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }
}

