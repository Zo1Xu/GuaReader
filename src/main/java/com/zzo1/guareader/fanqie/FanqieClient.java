package com.zzo1.guareader.fanqie;

import com.google.gson.JsonObject;
import com.intellij.util.io.HttpRequests;

import java.awt.Font;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static com.zzo1.guareader.fanqie.FanqiePageParser.*;

public final class FanqieClient {
    public static final String BASE = "https://fanqienovel.com";
    private static final int MAX_RESPONSE = 12 * 1024 * 1024;
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private final Transport transport;
    private final Map<URI, Font> fonts = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<URI, Font> eldest) {
            return size() > 8;
        }
    };

    public FanqieClient() {
        this(FanqieClient::request);
    }

    public FanqieClient(Transport transport) {
        this.transport = transport;
    }

    @FunctionalInterface
    public interface Transport {
        byte[] get(URI uri, String cookie) throws IOException;
    }

    public FanqieBook getBook(String id) throws IOException {
        requireId(id);
        return book(html("/page/" + id, ""), id);
    }

    public FanqieChapter getChapter(String id, String cookie) throws IOException {
        return getChapter(id, () -> cookie);
    }

    public FanqieChapter getChapter(String id, java.util.function.Supplier<String> credentials) throws IOException {
        requireId(id);
        String page = html("/reader/" + id, "");
        JsonObject data = chapterData(page, id);
        if (locked(data)) {
            String cookie = credentials.get();
            if (cookie != null && !cookie.isBlank()) {
                page = html("/reader/" + id, cookie);
                data = chapterData(page, id);
            }
        }
        if (locked(data)) {
            throw new IOException("官网仅提供试读或当前账号无阅读权限。可在“番茄”菜单导入有权限的官网 Cookie 后重试。");
        }
        String content = text(string(data, "content"));
        if (content.isBlank()) throw new IOException("官网没有返回正文，请重试或在官网检查该章节。");
        Font font = null;
        if (content.codePoints().anyMatch(FanqieFont::usesPrivateGlyph)) {
            URI fontUri = fontUrl(page);
            if (fontUri == null) throw new IOException("未找到本章专用字体，暂时无法显示正文。");
            synchronized (fonts) {
                font = fonts.get(fontUri);
            }
            if (font == null) {
                // CDN requests never receive account credentials.
                font = FanqieFont.decode(transport.get(fontUri, ""));
                synchronized (fonts) {
                    fonts.put(fontUri, font);
                }
            }
            Font checkedFont = font;
            if (content.codePoints().anyMatch(code -> FanqieFont.usesPrivateGlyph(code) && !checkedFont.canDisplay(code))) {
                throw new IOException("本章字体缺少字形，请重试。");
            }
        }
        return new FanqieChapter(id, string(data, "bookId"), string(data, "bookName"),
                string(data, "title"), content, neighbor(string(data, "preItemId"), id),
                neighbor(string(data, "nextItemId"), id), font);
    }

    public void validateCookie(String cookie) throws IOException {
        JsonObject result = strictJson(html("/api/user/info/v2", cookie)).getAsJsonObject();
        if (!"0".equals(string(result, "code")) || string(object(result, "data"), "id").isBlank()) {
            throw new IOException("Cookie 已失效或账号未登录。");
        }
    }

    public static String normalizeCookie(String value) {
        String cookie = value == null ? "" : value.strip().replaceFirst("(?i)^cookie\\s*:\\s*", "");
        if (cookie.isBlank() || cookie.indexOf('\r') >= 0 || cookie.indexOf('\n') >= 0
                || cookie.length() > 16384 || cookie.chars().anyMatch(ch -> ch < 32 || ch == 127)) {
            throw new IllegalArgumentException("Cookie 不能为空，且必须为单行 Cookie 请求头内容。");
        }
        return cookie;
    }

    private String html(String path, String cookie) throws IOException {
        return new String(transport.get(URI.create(BASE + path), cookie), StandardCharsets.UTF_8);
    }

    private static String neighbor(String id, String current) {
        return FanqieInput.validId(id) && !id.equals(current) ? id : "";
    }

    private static void requireId(String id) {
        if (!FanqieInput.validId(id)) throw new IllegalArgumentException("无效的番茄 ID。");
    }

    private static byte[] request(URI uri, String cookie) throws IOException {
        boolean official = BASE.equals(uri.getScheme() + "://" + uri.getHost())
                && uri.getUserInfo() == null && uri.getPort() == -1;
        if (!official && !isTrustedFont(uri)) throw new IOException("不受支持的番茄请求地址。");
        return HttpRequests.request(uri.toString())
                .userAgent(USER_AGENT).connectTimeout(15000).readTimeout(20000).redirectLimit(1)
                .tuner(connection -> {
                    if (connection instanceof java.net.HttpURLConnection http) http.setInstanceFollowRedirects(false);
                    connection.setRequestProperty("Referer", BASE + "/");
                    connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
                    if (official && cookie != null && !cookie.isBlank()) connection.setRequestProperty("Cookie", cookie);
                })
                .connect(request -> {
                    try (var stream = request.getInputStream()) {
                        byte[] bytes = stream.readNBytes(MAX_RESPONSE + 1);
                        if (bytes.length > MAX_RESPONSE) throw new IOException("官网响应过大。");
                        return bytes;
                    }
                });
    }
}