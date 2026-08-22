package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TxtBookParserTest {
    @TempDir
    Path directory;

    @Test
    void parsesUtf8AndRecognizesChineseChapterHeadings() throws Exception {
        Path file = directory.resolve("故事.txt");
        Files.writeString(file, "序言文字\n\n第一章 雨夜\n门外正在下雨。\n\n第二章 清晨\n天亮了。", StandardCharsets.UTF_8);

        Book book = new TxtBookParser().parse(file);

        assertEquals("故事", book.title());
        assertEquals(3, book.chapters().size());
        assertEquals("第一章 雨夜", book.chapters().get(1).title());
        assertTrue(book.chapters().get(2).content().contains("天亮了"));
    }

    @Test
    void fallsBackToGb18030() throws Exception {
        Path file = directory.resolve("旧编码.txt");
        Files.write(file, "第一章\n中文内容。".getBytes(Charset.forName("GB18030")));

        Book book = new TxtBookParser().parse(file);

        assertEquals("第一章", book.chapters().getFirst().title());
        assertTrue(book.chapters().getFirst().content().contains("中文内容"));
    }
}

