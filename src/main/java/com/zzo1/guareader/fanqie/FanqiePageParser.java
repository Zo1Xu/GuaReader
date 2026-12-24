package com.zzo1.guareader.fanqie;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Based on fanqieReader's website-state model. Never evaluates website JavaScript. */
public final class FanqiePageParser {
    private static final Pattern STATE = Pattern.compile("window\\.__INITIAL_STATE__\\s*=\\s*(\\{)");
    private static final Pattern FONT_RULE = Pattern.compile("@font-face\\s*\\{([^}]+)}");
    private static final Pattern FONT_URL = Pattern.compile("url\\(['\"]?(https:[^)'\"\\s]+\\.woff2(?:\\?[^)'\"\\s]*)?)['\"]?\\)");
    private static final Pattern FONT_WEIGHT_REGULAR = Pattern.compile(
            "font-weight\\s*:\\s*(?:400|normal)\\b", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern FONT_WEIGHT_ANY = Pattern.compile("font-weight\\s*:", Pattern.CASE_INSENSITIVE);
    private static final Pattern READER_BOX_CLASS = Pattern.compile(
            "class\\s*=\\s*(['\"])([^'\"]*\\bmuye-reader-box\\b[^'\"]*)\\1"
    );

    private FanqiePageParser() {
    }

    public static JsonObject initialState(String html) throws IOException {
        Matcher marker = STATE.matcher(html);
        if (!marker.find()) throw new IOException("官网页面结构已变化：未找到阅读数据。");
        int start = marker.start(1);
        int depth = 0;
        boolean quoted = false;
        boolean escaped = false;
        StringBuilder json = new StringBuilder();
        for (int i = start; i < html.length(); i++) {
            char ch = html.charAt(i);
            if (!quoted && html.startsWith("undefined", i)
                    && (i == start || !Character.isJavaIdentifierPart(html.charAt(i - 1)))
                    && (i + 9 == html.length() || !Character.isJavaIdentifierPart(html.charAt(i + 9)))) {
                json.append("null");
                i += 8;
                continue;
            }
            json.append(ch);
            if (quoted) {
                if (escaped) escaped = false;
                else if (ch == '\\') escaped = true;
                else if (ch == '"') quoted = false;
            } else if (ch == '"') quoted = true;
            else if (ch == '{') depth++;
            else if (ch == '}' && --depth == 0) return strictJson(json.toString()).getAsJsonObject();
        }
        throw new IOException("官网阅读数据不完整，请重试。");
    }

    public static JsonElement strictJson(String json) throws IOException {
        try (JsonReader reader = new JsonReader(new StringReader(json))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement value = readValue(reader, 0);
            if (reader.peek() != JsonToken.END_DOCUMENT) throw new IOException("多余的 JSON 内容");
            return value;
        } catch (RuntimeException exception) {
            throw new IOException("官网返回的数据无法解析。", exception);
        }
    }

    private static JsonElement readValue(JsonReader reader, int depth) throws IOException {
        if (depth > 100) throw new IOException("官网阅读数据嵌套过深。");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject object = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) object.add(reader.nextName(), readValue(reader, depth + 1));
                reader.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                JsonArray array = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) array.add(readValue(reader, depth + 1));
                reader.endArray();
                yield array;
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            case NUMBER -> new JsonPrimitive(new BigDecimal(reader.nextString()));
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> { reader.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IOException("官网返回的数据无法解析。");
        };
    }

    public static FanqieBook book(String html, String requestedId) throws IOException {
        JsonObject page = object(initialState(html), "page");
        if (!requestedId.equals(string(page, "bookId")) || string(page, "bookName").isBlank()) {
            throw new IOException("书籍详情不存在或已下架。");
        }
        List<FanqieBook.ChapterItem> chapters = new ArrayList<>();
        JsonArray volumes = array(page, "chapterListWithVolume");
        JsonArray names = array(page, "volumeNameList");
        for (int i = 0; i < volumes.size(); i++) {
            String volume = i < names.size() && names.get(i).isJsonPrimitive()
                    ? names.get(i).getAsString() : "第 " + (i + 1) + " 卷";
            if (!volumes.get(i).isJsonArray()) continue;
            for (JsonElement element : volumes.get(i).getAsJsonArray()) {
                if (!element.isJsonObject()) continue;
                JsonObject row = element.getAsJsonObject();
                String id = string(row, "itemId");
                if (FanqieInput.validId(id)) {
                    chapters.add(new FanqieBook.ChapterItem(id, string(row, "title"), volume, locked(row)));
                }
            }
        }
        return new FanqieBook(requestedId, string(page, "bookName"), string(page, "authorName"), chapters);
    }

    public static JsonObject chapterData(String html, String requestedId) throws IOException {
        JsonObject data = object(object(initialState(html), "reader"), "chapterData");
        if (!requestedId.equals(string(data, "itemId")) || !FanqieInput.validId(string(data, "bookId"))) {
            throw new IOException("章节不存在或已下架。");
        }
        return data;
    }

    public static String text(String html) {
        var document = Jsoup.parseBodyFragment(html);
        document.select("script,style,iframe,object").remove();
        document.select("br").forEach(element -> element.replaceWith(new org.jsoup.nodes.TextNode("\n")));
        document.select("p,div").forEach(element -> element.after("\n"));
        return document.body().wholeText().replace('\u00a0', ' ').strip();
    }

    public static URI fontUrl(String html) throws IOException {
        String family = extractFontFamily(html);
        if (family == null) return null;
        Matcher rules = FONT_RULE.matcher(html);
        Pattern familyRule = Pattern.compile("font-family\\s*:\\s*['\"]?" + Pattern.quote(family) + "['\"]?\\s*;");
        URI fallbackWithoutWeight = null;
        boolean untrustedWithoutWeight = false;
        while (rules.find()) {
            String rule = rules.group(1);
            if (!familyRule.matcher(rule).find()) continue;
            boolean regularWeight = FONT_WEIGHT_REGULAR.matcher(rule).find();
            boolean omitsWeight = !regularWeight && !FONT_WEIGHT_ANY.matcher(rule).find();
            if (!regularWeight && !omitsWeight) continue;
            Matcher url = FONT_URL.matcher(rule);
            if (!url.find()) continue;
            URI uri = parseTrustedFontUri(url.group(1));
            if (regularWeight) {
                if (uri != null) return uri;
                throw new IOException("官网字体地址不受支持。");
            }
            if (uri != null && fallbackWithoutWeight == null) {
                fallbackWithoutWeight = uri;
            } else if (uri == null) {
                untrustedWithoutWeight = true;
            }
        }
        if (fallbackWithoutWeight != null) return fallbackWithoutWeight;
        if (untrustedWithoutWeight) throw new IOException("官网字体地址不受支持。");
        return null;
    }

    private static String extractFontFamily(String html) {
        String family = null;
        Matcher fast = READER_BOX_CLASS.matcher(html);
        while (fast.find()) {
            for (String className : fast.group(2).strip().split("\\s+")) {
                if (className.startsWith("font-") && className.length() > 5) {
                    family = className.substring(5);
                }
            }
        }
        if (family != null) return family;
        for (Element element : Jsoup.parse(html).select(".muye-reader-box")) {
            for (String className : element.classNames()) {
                if (className.startsWith("font-") && className.length() > 5) {
                    family = className.substring(5);
                }
            }
        }
        return family;
    }

    private static URI parseTrustedFontUri(String raw) {
        try {
            URI uri = URI.create(raw);
            return isTrustedFont(uri) ? uri : null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static boolean isTrustedFont(URI uri) {
        String host = uri.getHost();
        return "https".equals(uri.getScheme()) && uri.getUserInfo() == null && uri.getPort() == -1
                && host != null && (host.equals("fanqienovel.com") || host.endsWith(".byteimg.com")
                || host.endsWith(".bytetos.com") || host.endsWith(".bytedance.com") || host.endsWith(".pstatp.com"));
    }

    public static boolean locked(JsonObject data) {
        for (String name : List.of("isChapterLock", "needPay", "isPaidPublication", "isPaidStory")) {
            String value = string(data, name);
            if (value.equals("1") || value.equals("true")) return true;
        }
        return false;
    }

    public static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    public static JsonObject object(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }
}