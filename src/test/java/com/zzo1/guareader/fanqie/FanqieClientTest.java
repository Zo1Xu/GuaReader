package com.zzo1.guareader.fanqie;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class FanqieClientTest {
    static final String BOOK = "7665193065501445145";
    static final String ITEM = "7670031790517518872";

    @Test
    void acceptsOfficialLinksButRejectsLookalikeHostsAndCredentials() {
        assertEquals(new FanqieInput(false, BOOK), FanqieInput.parse(BOOK));
        assertEquals(new FanqieInput(true, ITEM), FanqieInput.parse("https://fanqienovel.com/reader/" + ITEM + "?x=1"));
        assertEquals(new FanqieInput(false, BOOK), FanqieInput.parse("https://www.fanqienovel.com/page/" + BOOK + "?from=分享 链接"));
        assertEquals(new FanqieInput(true, ITEM), FanqieInput.parse("https://m.fanqienovel.com/reader/" + ITEM + "#top"));
        for (String value : List.of("https://evil.test/fanqienovel.com/page/" + BOOK,
                "https://fanqienovel.com.evil.test/page/" + BOOK, "https://x@fanqienovel.com/page/" + BOOK,
                "https://evil.test?@fanqienovel.com/page/" + BOOK,
                "https://fanqienovel.com:123/page/" + BOOK, "javascript:alert(1)", "123", "0".repeat(19))) {
            assertThrows(IllegalArgumentException.class, () -> FanqieInput.parse(value));
        }
    }

    @Test
    void parsesUndefinedWithoutChangingQuotedContentOrRunningExpressions() throws IOException {
        var state = FanqiePageParser.initialState("""
                <script>window.__INITIAL_STATE__={"missing":undefined,"array":[undefined],
                "text":"undefined } \\"quoted\\""};</script>
                """);
        assertTrue(state.get("missing").isJsonNull());
        assertEquals("undefined } \"quoted\"", state.get("text").getAsString());
        for (String expression : List.of("undefined()", "NaN", "(()=>0)()", "undefinedValue", "0undefined", "'a'")) {
            assertThrows(IOException.class, () -> FanqiePageParser.initialState(
                    "window.__INITIAL_STATE__={\"v\":" + expression + "};"));
        }
        assertThrows(IOException.class, () -> FanqiePageParser.initialState("window.__INITIAL_STATE__={"));
    }

    @Test
    void parsesVolumesAndPreservesLargeIdsAsStrings() throws IOException {
        String html = "window.__INITIAL_STATE__={\"page\":{\"bookId\":\"" + BOOK
                + "\",\"bookName\":\"测试\",\"volumeNameList\":[\"卷一\"],\"chapterListWithVolume\":["
                + "[{\"itemId\":\"" + ITEM + "\",\"title\":\"第一章\",\"needPay\":\"1\"}]]}}";
        FanqieBook book = FanqiePageParser.book(html, BOOK);
        assertEquals(ITEM, book.chapters().getFirst().id());
        assertEquals("卷一", book.chapters().getFirst().volume());
        assertTrue(book.chapters().getFirst().locked());
        assertThrows(IOException.class, () -> FanqiePageParser.book(html, "1234567890123"));
    }

    @Test
    void stripsExecutableMarkupAndDecodesEntitiesToPlainText() {
        String text = FanqiePageParser.text("<p>正文&amp;&#xE000;<br>换行</p><script>bad()</script>"
                + "<img src=x onerror=bad()><p>&lt;b&gt;文字&lt;/b&gt;</p>");
        assertTrue(text.contains("正文&\uE000\n换行"));
        assertTrue(text.contains("<b>文字</b>"));
        assertFalse(text.contains("bad()"));
        assertFalse(text.contains("<img"));
    }

    @Test
    void selectsTheCorrectFontAndRejectsUnknownFontOrigins() throws IOException {
        String html = "<style>@font-face{font-family:wrong;src:url(https://evil.test/a.woff2);font-weight:400;}"
                + "@font-face{font-family:reader_font;src:url('https://p6-novel.byteimg.com/a.woff2');font-weight:400;}"
                + "</style><div class=\"muye-reader-box font-reader_font\"></div>";
        assertEquals("https://p6-novel.byteimg.com/a.woff2", FanqiePageParser.fontUrl(html).toString());
        String normalWeight = html.replace("font-weight:400;", "font-weight:normal;");
        assertEquals("https://p6-novel.byteimg.com/a.woff2", FanqiePageParser.fontUrl(normalWeight).toString());
        String omittedWeight = "<style>@font-face{font-family:reader_font;src:url('https://p6-novel.byteimg.com/b.woff2');}</style>"
                + "<div class=\"muye-reader-box font-reader_font\"></div>";
        assertEquals("https://p6-novel.byteimg.com/b.woff2", FanqiePageParser.fontUrl(omittedWeight).toString());
        assertThrows(IOException.class, () -> FanqiePageParser.fontUrl(html.replace("p6-novel.byteimg.com", "evil.test")));
        assertFalse(FanqiePageParser.isTrustedFont(URI.create("https://byteimg.com.evil.test/a.woff2")));
    }

    @Test
    void guestReadsNeverAccessCredentialsAndNormalizesNeighborSentinels() throws IOException {
        FanqieClient client = new FanqieClient((uri, cookie) -> {
            assertTrue(cookie.isEmpty());
            return page(false, "<p>正常文字</p>", "0", ITEM).getBytes(StandardCharsets.UTF_8);
        });
        FanqieChapter chapter = client.getChapter(ITEM, () -> { fail("Guest should not access Password Safe"); return ""; });
        assertEquals("正常文字", chapter.content());
        assertEquals("", chapter.previousId());
        assertEquals("", chapter.nextId());
        assertNull(chapter.font());
    }

    @Test
    void restrictedChapterRetriesWithAccountOnceAndNeverReturnsPreview() throws IOException {
        List<String> cookies = new ArrayList<>();
        FanqieClient client = new FanqieClient((uri, cookie) -> {
            cookies.add(cookie);
            return page(cookie.isEmpty(), "<p>账号可读内容</p>", "", "").getBytes(StandardCharsets.UTF_8);
        });
        assertEquals("账号可读内容", client.getChapter(ITEM, "sessionid=test").content());
        assertEquals(List.of("", "sessionid=test"), cookies);

        AtomicInteger calls = new AtomicInteger();
        FanqieClient restricted = new FanqieClient((uri, cookie) -> {
            calls.incrementAndGet();
            return page(true, "<p>只有试读</p>", "", "").getBytes(StandardCharsets.UTF_8);
        });
        assertThrows(IOException.class, () -> restricted.getChapter(ITEM, "sessionid=test"));
        assertEquals(2, calls.get());
    }

    @Test
    void requiresUsableFontInsteadOfDisplayingGarbledText() {
        FanqieClient client = new FanqieClient((uri, cookie) ->
                page(false, "<p>\uE000</p>", "", "").getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> client.getChapter(ITEM, ""));
        assertThrows(IOException.class, () -> FanqieFont.decode(new byte[100]));
    }

    @Test
    void rejectsMultilineCredentialsAndRecognizesEveryRestrictionFlag() {
        assertEquals("sessionid=test", FanqieClient.normalizeCookie("Cookie: sessionid=test"));
        assertThrows(IllegalArgumentException.class, () -> FanqieClient.normalizeCookie("a=1\r\nInjected: x"));
        for (String flag : List.of("isChapterLock", "needPay", "isPaidStory", "isPaidPublication")) {
            JsonObject object = new JsonObject();
            object.addProperty(flag, "1");
            assertTrue(FanqiePageParser.locked(object));
        }
    }


    @Test
    void accountCookieIsNeverForwardedToTheFontCdn() {
        List<String> sent = new ArrayList<>();
        FanqieClient client = new FanqieClient((uri, cookie) -> {
            sent.add(cookie);
            if (!uri.getHost().equals("fanqienovel.com")) return new byte[48];
            String font = "<style>@font-face{font-family:sample;src:url(https://lf6-awef.bytetos.com/a.woff2);font-weight:400;}</style>"
                    + "<div class=\"muye-reader-box font-sample\"></div>";
            return (font + page(cookie.isEmpty(), "<p>\uE000</p>", "", "")).getBytes(StandardCharsets.UTF_8);
        });
        assertThrows(IOException.class, () -> client.getChapter(ITEM, "sessionid=test"));
        assertEquals(List.of("", "sessionid=test", ""), sent);
    }
    static String page(boolean locked, String content, String previous, String next) {
        JsonObject data = new JsonObject();
        data.addProperty("itemId", ITEM);
        data.addProperty("bookId", BOOK);
        data.addProperty("bookName", "示例书");
        data.addProperty("title", "示例章节");
        data.addProperty("content", content);
        data.addProperty("isChapterLock", locked);
        data.addProperty("preItemId", previous);
        data.addProperty("nextItemId", next);
        JsonObject reader = new JsonObject();
        reader.add("chapterData", data);
        JsonObject state = new JsonObject();
        state.add("reader", reader);
        return "window.__INITIAL_STATE__=" + state + ";";
    }
}