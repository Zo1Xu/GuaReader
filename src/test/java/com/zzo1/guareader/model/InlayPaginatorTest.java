package com.zzo1.guareader.model;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InlayPaginatorTest {
    @Test
    void consecutivePagesContainEveryCharacterExactlyOnce() {
        String content = "天地玄黄宇宙洪荒日月盈昃辰宿列张寒来暑往秋收冬藏".repeat(20);
        Book book = new Book(
                "continuous",
                "连续阅读",
                Path.of("continuous.txt"),
                List.of(new Chapter("正文", content))
        );

        List<BookPage> pages = InlayPaginator.paginate(book, 8, 12, 4);
        String reconstructed = pages.stream()
                .map(BookPage::content)
                .map(value -> value.replace("\n", ""))
                .reduce("", String::concat);

        assertTrue(pages.size() > 1);
        assertEquals(content, reconstructed);
        for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
            List<String> lines = pages.get(pageIndex).content().lines().toList();
            assertTrue(lines.size() <= 4);
            for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
                boolean isFinalLine = pageIndex == pages.size() - 1 && lineIndex == lines.size() - 1;
                int count = lines.get(lineIndex).codePointCount(0, lines.get(lineIndex).length());
                assertTrue(count <= 12);
                if (!isFinalLine) {
                    assertTrue(count >= 8);
                }
            }
        }
    }

    @Test
    void whitespaceBetweenSegmentsIsNormalizedWithoutLosingWords() {
        String content = "第一段文字。\n\n第二段文字带有空格。   第三段文字。".repeat(20);
        Book book = new Book(
                "whitespace",
                "空白处理",
                Path.of("whitespace.txt"),
                List.of(new Chapter("正文", content))
        );

        List<BookPage> pages = InlayPaginator.paginate(book, 8, 14, 3);
        String reconstructed = pages.stream().map(BookPage::content).reduce("", String::concat);

        assertEquals(removeWhitespace(content), removeWhitespace(reconstructed));
    }

    @Test
    void paginatesLargeSingleChapterInLinearTimeAndPreservesSurrogatePairs() {
        String chunk = "天地玄黄🌙宇宙洪荒  hello\tworld\n\n日月盈昃辰宿列张\u3000寒来暑往秋收冬藏。";
        String content = chunk.repeat(20_000);
        Book book = new Book(
                "large-chapter",
                "大章性能",
                Path.of("large-chapter.txt"),
                List.of(new Chapter("正文", content))
        );

        long startNanos = System.nanoTime();
        List<BookPage> pages = InlayPaginator.paginate(book, 28, 42, 3);
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;

        assertTrue(pages.size() > 5_000);
        assertTrue(elapsedMillis < 5_000, "Paginating ~800k chars took " + elapsedMillis + "ms");
        assertEquals(
                removeWhitespace(content),
                removeWhitespace(pages.stream().map(BookPage::content).collect(Collectors.joining()))
        );
    }

    private static String removeWhitespace(String value) {
        return value.replaceAll("[\\s\\u3000]+", "");
    }
}
