package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EpubBookParserTest {
    @TempDir
    Path directory;

    @Test
    void followsOpfSpineAndExtractsXhtmlText() throws Exception {
        Path epub = directory.resolve("sample.epub");
        Map<String, String> entries = new LinkedHashMap<>();
        entries.put("META-INF/container.xml", """
                <?xml version="1.0"?>
                <container xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>
                """);
        entries.put("OEBPS/content.opf", """
                <?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>雨夜故事</dc:title></metadata>
                  <manifest>
                    <item id="c1" href="text/chapter1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c2" href="text/chapter2.xhtml" media-type="application/xhtml+xml"/>
                  </manifest>
                  <spine><itemref idref="c2"/><itemref idref="c1"/></spine>
                </package>
                """);
        entries.put("OEBPS/text/chapter1.xhtml", "<html><body><h1>第一章</h1><p>第一段文字。</p></body></html>");
        entries.put("OEBPS/text/chapter2.xhtml", "<html><body><h1>第二章</h1><p>第二段文字。</p></body></html>");
        writeZip(epub, entries);

        Book book = new EpubBookParser().parse(epub);

        assertEquals("雨夜故事", book.title());
        assertEquals(2, book.chapters().size());
        assertEquals("第二章", book.chapters().getFirst().title());
        assertTrue(book.chapters().getFirst().content().contains("第二段文字"));
    }

    @Test
    void excludesHeadTitleAndPreservesInlineChineseContinuity() {
        String html = """
                <html>
                  <head><title>不应该出现在正文的标题</title><style>p{color:red;}</style></head>
                  <body>
                    <h1>第一章 &mdash; 序幕</h1>
                    <p><span>你</span><span>好</span><ruby>世界<rt>shijie</rt></ruby>。</p>
                    <p><em>Hello</em> <strong>world</strong>&hellip;</p>
                    <script>alert(1)</script>
                  </body>
                </html>
                """;
        EpubBookParser.HtmlText extracted = EpubBookParser.extractHtml(html);

        assertEquals("第一章 — 序幕", extracted.title());
        assertFalse(extracted.text().contains("不应该出现在正文的标题"));
        assertFalse(extracted.text().contains("shijie"));
        assertFalse(extracted.text().contains("alert"));
        assertTrue(extracted.text().contains("你好世界。"));
        assertTrue(extracted.text().contains("Hello world…"));
    }

    @Test
    void rejectsZipPathTraversalOutsideArchiveRoot() {
        assertThrows(BookParseException.class, () -> EpubBookParser.normalizeZipPath("../../outside.xhtml"));
    }

    private static void writeZip(Path path, Map<String, String> entries) throws Exception {
        try (OutputStream output = Files.newOutputStream(path); ZipOutputStream zip = new ZipOutputStream(output)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
    }
}

