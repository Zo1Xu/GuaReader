package com.zzo1.guareader.fanqie;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record FanqieInput(boolean chapter, String id) {
    private static final Pattern PATH = Pattern.compile("/(page|reader)/([1-9][0-9]{9,24})/?");
    private static final Set<String> OFFICIAL_HOSTS = Set.of(
            "fanqienovel.com",
            "www.fanqienovel.com",
            "m.fanqienovel.com"
    );

    public static boolean validId(String id) {
        return id != null && id.matches("[1-9][0-9]{9,24}");
    }

    public static FanqieInput parse(String value) {
        String input = value == null ? "" : value.strip();
        if (validId(input)) return new FanqieInput(false, input);
        try {
            String withoutQuery = stripQueryAndFragment(input);
            URI uri = URI.create(withoutQuery);
            String host = uri.getHost();
            Matcher path = PATH.matcher(uri.getPath());
            if (("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && host != null && OFFICIAL_HOSTS.contains(host.toLowerCase(Locale.ROOT))
                    && uri.getUserInfo() == null && uri.getPort() == -1 && path.matches()) {
                return new FanqieInput(path.group(1).equals("reader"), path.group(2));
            }
        } catch (IllegalArgumentException | NullPointerException ignored) {
        }
        throw new IllegalArgumentException("请输入番茄书籍 ID，或 fanqienovel.com/page/、/reader/ 链接。");
    }

    private static String stripQueryAndFragment(String raw) {
        int end = raw.length();
        int query = raw.indexOf('?');
        if (query >= 0) end = Math.min(end, query);
        int fragment = raw.indexOf('#');
        if (fragment >= 0) end = Math.min(end, fragment);
        return raw.substring(0, end);
    }
}