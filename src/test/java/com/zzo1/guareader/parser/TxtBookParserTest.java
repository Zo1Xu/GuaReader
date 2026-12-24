package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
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

    @Test
    void decodesUtf16BomAndToleratesSingleCorruptedBytes() throws Exception {
        Path utf16File = directory.resolve("记事本.txt");
        ByteArrayOutputStream utf16Bytes = new ByteArrayOutputStream();
        utf16Bytes.write(0xFF);
        utf16Bytes.write(0xFE);
        utf16Bytes.write("楔子 雨夜\n门外下着雨。\n\n【第一章】重逢\n天亮了。\n\n番外一 尾声\n再见。".getBytes(StandardCharsets.UTF_16LE));
        Files.write(utf16File, utf16Bytes.toByteArray());

        Book utf16Book = new TxtBookParser().parse(utf16File);
        assertEquals(3, utf16Book.chapters().size());
        assertEquals("楔子 雨夜", utf16Book.chapters().get(0).title());
        assertEquals("【第一章】重逢", utf16Book.chapters().get(1).title());
        assertEquals("番外一 尾声", utf16Book.chapters().get(2).title());

        Path corruptedUtf8 = directory.resolve("损坏UTF8.txt");
        ByteArrayOutputStream badUtf8 = new ByteArrayOutputStream();
        badUtf8.write("第一章 开始\n这是一段很长的中文正常内容，".repeat(10).getBytes(StandardCharsets.UTF_8));
        badUtf8.write(0xFF);
        Files.write(corruptedUtf8, badUtf8.toByteArray());
        Book recoveredUtf8 = new TxtBookParser().parse(corruptedUtf8);
        assertTrue(recoveredUtf8.chapters().getFirst().content().contains("这是一段很长的中文正常内容"));

        Path corruptedGb = directory.resolve("损坏GB.txt");
        ByteArrayOutputStream badGb = new ByteArrayOutputStream();
        badGb.write("第一章\n中文内容测试。".repeat(5).getBytes(Charset.forName("GB18030")));
        badGb.write(0xFF);
        Files.write(corruptedGb, badGb.toByteArray());
        Book recoveredGb = new TxtBookParser().parse(corruptedGb);
        assertTrue(recoveredGb.chapters().getFirst().content().contains("中文内容测试"));
    }
}

