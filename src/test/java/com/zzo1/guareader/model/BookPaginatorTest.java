package com.zzo1.guareader.model;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookPaginatorTest {
    @Test
    void paginatesAllChaptersInOrder() {
        String first = "第一段。".repeat(100);
        String second = "Second paragraph. ".repeat(80);
        Book book = new Book(
                "book-id",
                "Test Book",
                Path.of("test.txt"),
                List.of(new Chapter("第一章", first), new Chapter("Chapter 2", second))
        );

        List<BookPage> pages = BookPaginator.paginate(book, 240);

        assertTrue(pages.size() > 2);
        assertEquals("第一章", pages.getFirst().chapterTitle());
        assertEquals("Chapter 2", pages.getLast().chapterTitle());
        assertTrue(pages.stream().noneMatch(page -> page.content().isBlank()));
    }
}

