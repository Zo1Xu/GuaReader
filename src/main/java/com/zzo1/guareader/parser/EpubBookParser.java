package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.Chapter;

import javax.swing.text.MutableAttributeSet;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class EpubBookParser implements BookParser {
    private static final Set<String> BLOCK_TAGS = Set.of(
            "address", "article", "aside", "blockquote", "br", "div", "dl", "dt", "dd",
            "figcaption", "figure", "footer", "h1", "h2", "h3", "h4", "h5", "h6",
            "header", "hr", "li", "main", "nav", "ol", "p", "pre", "section", "table",
            "tr", "ul"
    );

    @Override
    public boolean supports(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".epub");
    }

    @Override
    public Book parse(Path path) throws BookParseException {
        try (ZipFile archive = new ZipFile(path.toFile(), StandardCharsets.UTF_8)) {
            String packagePath = findPackagePath(archive);
            PackageDocument document = readPackageDocument(archive, packagePath);
            List<Chapter> chapters = readChapters(archive, packagePath, document);
            if (chapters.isEmpty()) {
                throw new BookParseException("EPUB 的阅读顺序中没有可显示的 XHTML 文字");
            }

            String fallback = removeExtension(path.getFileName().toString());
            String title = document.title() == null || document.title().isBlank()
                    ? fallback
                    : document.title().strip();
            return new Book(BookIds.forPath(path), title, path, chapters);
        } catch (BookParseException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BookParseException("无法解析 EPUB：" + exception.getMessage(), exception);
        }
    }

    private static String findPackagePath(ZipFile archive) throws Exception {
        ZipEntry container = archive.getEntry("META-INF/container.xml");
        if (container != null) {
            try (InputStream input = archive.getInputStream(container)) {
                XMLStreamReader reader = secureXmlFactory().createXMLStreamReader(input);
                try {
                    while (reader.hasNext()) {
                        if (reader.next() == XMLStreamConstants.START_ELEMENT
                                && reader.getLocalName().equals("rootfile")) {
                            String fullPath = reader.getAttributeValue(null, "full-path");
                            if (fullPath != null && !fullPath.isBlank()) {
                                return normalizeZipPath(fullPath);
                            }
                        }
                    }
                } finally {
                    reader.close();
                }
            }
        }

        return archive.stream()
                .map(ZipEntry::getName)
                .filter(name -> name.toLowerCase(Locale.ROOT).endsWith(".opf"))
                .findFirst()
                .map(EpubBookParser::normalizeZipPath)
                .orElseThrow(() -> new BookParseException("EPUB 中找不到 OPF package 文档"));
    }

    private static PackageDocument readPackageDocument(ZipFile archive, String packagePath) throws Exception {
        ZipEntry entry = archive.getEntry(packagePath);
        if (entry == null) {
            throw new BookParseException("EPUB 引用的 OPF 不存在：" + packagePath);
        }

        Map<String, ManifestItem> manifest = new LinkedHashMap<>();
        List<String> spine = new ArrayList<>();
        String title = null;
        try (InputStream input = archive.getInputStream(entry)) {
            XMLStreamReader reader = secureXmlFactory().createXMLStreamReader(input);
            try {
                while (reader.hasNext()) {
                    int event = reader.next();
                    if (event != XMLStreamConstants.START_ELEMENT) {
                        continue;
                    }
                    switch (reader.getLocalName()) {
                        case "title" -> {
                            if (title == null) {
                                title = reader.getElementText();
                            }
                        }
                        case "item" -> {
                            String id = reader.getAttributeValue(null, "id");
                            String href = reader.getAttributeValue(null, "href");
                            String mediaType = reader.getAttributeValue(null, "media-type");
                            if (id != null && href != null) {
                                manifest.put(id, new ManifestItem(id, href, mediaType));
                            }
                        }
                        case "itemref" -> {
                            String idRef = reader.getAttributeValue(null, "idref");
                            if (idRef != null) {
                                spine.add(idRef);
                            }
                        }
                        default -> {
                        }
                    }
                }
            } finally {
                reader.close();
            }
        }
        return new PackageDocument(title, manifest, spine);
    }

    private static List<Chapter> readChapters(
            ZipFile archive,
            String packagePath,
            PackageDocument document
    ) throws IOException, BookParseException {
        List<ManifestItem> ordered = new ArrayList<>();
        for (String id : document.spine()) {
            ManifestItem item = document.manifest().get(id);
            if (item != null && item.isHtml()) {
                ordered.add(item);
            }
        }
        if (ordered.isEmpty()) {
            document.manifest().values().stream().filter(ManifestItem::isHtml).forEach(ordered::add);
        }

        List<Chapter> chapters = new ArrayList<>();
        for (ManifestItem item : ordered) {
            String entryPath = resolveRelativeZipPath(packagePath, item.href());
            ZipEntry entry = archive.getEntry(entryPath);
            if (entry == null) {
                continue;
            }
            try (Reader input = new InputStreamReader(archive.getInputStream(entry), StandardCharsets.UTF_8)) {
                HtmlText html = extractHtml(input);
                if (!html.text().isBlank()) {
                    String chapterTitle = html.title().isBlank()
                            ? removeExtension(Path.of(entryPath).getFileName().toString())
                            : html.title();
                    chapters.add(new Chapter(chapterTitle, html.text()));
                }
            }
        }
        return chapters;
    }

    private static HtmlText extractHtml(Reader input) throws IOException {
        StringBuilder text = new StringBuilder();
        StringBuilder heading = new StringBuilder();
        final int[] ignoredDepth = {0};
        final boolean[] inHeading = {false};
        final boolean[] capturedHeading = {false};

        new ParserDelegator().parse(input, new HTMLEditorKit.ParserCallback() {
            @Override
            public void handleStartTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
                String name = tag.toString().toLowerCase(Locale.ROOT);
                if (name.equals("script") || name.equals("style")) {
                    ignoredDepth[0]++;
                }
                if (!capturedHeading[0] && (name.equals("h1") || name.equals("h2") || name.equals("h3"))) {
                    inHeading[0] = true;
                }
                if (BLOCK_TAGS.contains(name)) {
                    appendNewline(text);
                }
            }

            @Override
            public void handleEndTag(HTML.Tag tag, int position) {
                String name = tag.toString().toLowerCase(Locale.ROOT);
                if (name.equals("script") || name.equals("style")) {
                    ignoredDepth[0] = Math.max(0, ignoredDepth[0] - 1);
                }
                if (inHeading[0] && (name.equals("h1") || name.equals("h2") || name.equals("h3"))) {
                    inHeading[0] = false;
                    capturedHeading[0] = !heading.isEmpty();
                }
                if (BLOCK_TAGS.contains(name)) {
                    appendNewline(text);
                }
            }

            @Override
            public void handleSimpleTag(HTML.Tag tag, MutableAttributeSet attributes, int position) {
                if (BLOCK_TAGS.contains(tag.toString().toLowerCase(Locale.ROOT))) {
                    appendNewline(text);
                }
            }

            @Override
            public void handleText(char[] data, int position) {
                if (ignoredDepth[0] > 0) {
                    return;
                }
                String value = new String(data).replaceAll("\\s+", " ").strip();
                if (value.isEmpty()) {
                    return;
                }
                if (inHeading[0] && !capturedHeading[0]) {
                    appendText(heading, value);
                    return;
                }
                appendText(text, value);
            }
        }, true);

        String normalized = text.toString()
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
        return new HtmlText(heading.toString().strip(), normalized);
    }

    private static void appendText(StringBuilder target, String value) {
        if (!target.isEmpty()) {
            char last = target.charAt(target.length() - 1);
            if (!Character.isWhitespace(last)) {
                target.append(' ');
            }
        }
        target.append(value);
    }

    private static void appendNewline(StringBuilder target) {
        while (!target.isEmpty() && target.charAt(target.length() - 1) == ' ') {
            target.setLength(target.length() - 1);
        }
        if (!target.isEmpty() && target.charAt(target.length() - 1) != '\n') {
            target.append('\n');
        }
    }

    private static XMLInputFactory secureXmlFactory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        setPropertyIfSupported(factory, XMLInputFactory.SUPPORT_DTD, false);
        setPropertyIfSupported(factory, "javax.xml.stream.isSupportingExternalEntities", false);
        return factory;
    }

    private static void setPropertyIfSupported(XMLInputFactory factory, String property, Object value) {
        try {
            factory.setProperty(property, value);
        } catch (IllegalArgumentException ignored) {
            // The JDK implementation supports these flags. Alternate implementations may not.
        }
    }

    private static String resolveRelativeZipPath(String packagePath, String href) throws BookParseException {
        String withoutFragment = href.split("[#?]", 2)[0];
        String decoded = URLDecoder.decode(withoutFragment.replace("+", "%2B"), StandardCharsets.UTF_8);
        int slash = packagePath.lastIndexOf('/');
        String parent = slash < 0 ? "" : packagePath.substring(0, slash + 1);
        return normalizeZipPath(parent + decoded);
    }

    private static String normalizeZipPath(String raw) {
        String cleaned = raw.replace('\\', '/');
        Deque<String> parts = new ArrayDeque<>();
        for (String part : cleaned.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (!parts.isEmpty()) {
                    parts.removeLast();
                }
                continue;
            }
            parts.addLast(part);
        }
        return String.join("/", parts);
    }

    private static String removeExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private record ManifestItem(String id, String href, String mediaType) {
        private boolean isHtml() {
            String type = Objects.requireNonNullElse(mediaType, "").toLowerCase(Locale.ROOT);
            String path = href.toLowerCase(Locale.ROOT);
            return type.contains("html") || path.endsWith(".xhtml") || path.endsWith(".html") || path.endsWith(".htm");
        }
    }

    private record PackageDocument(String title, Map<String, ManifestItem> manifest, List<String> spine) {
    }

    private record HtmlText(String title, String text) {
    }
}
