package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.Chapter;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.parser.Parser;
import org.jsoup.parser.Tag;
import org.jsoup.parser.TagSet;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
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
    private static final int MAX_ENTRY_SIZE = 64 * 1024 * 1024;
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
            byte[] bytes = readEntryBytes(archive, container);
            try (InputStream input = new ByteArrayInputStream(bytes)) {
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

        String opf = archive.stream()
                .map(ZipEntry::getName)
                .filter(name -> name.toLowerCase(Locale.ROOT).endsWith(".opf"))
                .findFirst()
                .orElseThrow(() -> new BookParseException("EPUB 中找不到 OPF package 文档"));
        return normalizeZipPath(opf);
    }

    private static PackageDocument readPackageDocument(ZipFile archive, String packagePath) throws Exception {
        ZipEntry entry = archive.getEntry(packagePath);
        if (entry == null) {
            throw new BookParseException("EPUB 引用的 OPF 不存在：" + packagePath);
        }

        Map<String, ManifestItem> manifest = new LinkedHashMap<>();
        List<String> spine = new ArrayList<>();
        String title = null;
        byte[] bytes = readEntryBytes(archive, entry);
        try (InputStream input = new ByteArrayInputStream(bytes)) {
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
            String rawHtml = decodeHtmlBytes(readEntryBytes(archive, entry));
            HtmlText html = extractHtml(rawHtml);
            if (!html.text().isBlank()) {
                String chapterTitle = html.title().isBlank()
                        ? removeExtension(Path.of(entryPath).getFileName().toString())
                        : html.title();
                chapters.add(new Chapter(chapterTitle, html.text()));
            }
        }
        return chapters;
    }

    private static byte[] readEntryBytes(ZipFile archive, ZipEntry entry) throws IOException, BookParseException {
        if (entry.getSize() > MAX_ENTRY_SIZE) {
            throw new BookParseException("EPUB 条目解压后过大：" + entry.getName());
        }
        try (InputStream input = archive.getInputStream(entry)) {
            byte[] bytes = input.readNBytes(MAX_ENTRY_SIZE + 1);
            if (bytes.length > MAX_ENTRY_SIZE) {
                throw new BookParseException("EPUB 条目解压后过大：" + entry.getName());
            }
            return bytes;
        }
    }

    private static String decodeHtmlBytes(byte[] bytes) {
        if (bytes.length >= 3
                && bytes[0] == (byte) 0xEF
                && bytes[1] == (byte) 0xBB
                && bytes[2] == (byte) 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        if (bytes.length >= 2 && bytes[0] == (byte) 0xFF && bytes[1] == (byte) 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 2 && bytes[0] == (byte) 0xFE && bytes[1] == (byte) 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static HtmlText extractHtml(String rawHtml) {
        // Chapters are XHTML, where any element may close itself. Plain HTML rules would leave <script/> or <h1/>
        // open and swallow the text that follows.
        TagSet xhtmlTags = TagSet.Html().onNewTag(tag -> tag.set(Tag.SelfClose));
        Document document = Jsoup.parse(rawHtml, "", Parser.htmlParser().tagSet(xhtmlTags));
        Element body = document.body();
        body.select("script, style, noscript, svg, rt, rp").remove();

        String heading = "";
        Element headingElement = body.selectFirst("h1, h2, h3");
        if (headingElement != null) {
            heading = headingElement.text().replace('\u00A0', ' ').replaceAll("\\s+", " ").strip();
            headingElement.remove();
        }

        StringBuilder text = new StringBuilder();
        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof Element element) {
                    if (BLOCK_TAGS.contains(element.normalName())) {
                        appendNewline(text);
                    }
                } else if (node instanceof TextNode textNode) {
                    appendHtmlText(text, textNode.getWholeText());
                }
            }

            @Override
            public void tail(Node node, int depth) {
                if (node instanceof Element element && BLOCK_TAGS.contains(element.normalName())) {
                    appendNewline(text);
                }
            }
        }, body);

        String normalized = text.toString()
                .replaceAll("[ \\t]+\\n", "\n")
                .replaceAll("\\n{3,}", "\n\n")
                .strip();
        return new HtmlText(heading, normalized);
    }

    private static void appendHtmlText(StringBuilder target, String raw) {
        boolean pendingSpace = false;
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch == '\u00A0' || ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r' || ch == '\f') {
                pendingSpace = true;
            } else {
                if (pendingSpace && !target.isEmpty()) {
                    char last = target.charAt(target.length() - 1);
                    if (last != '\n' && last != ' ') {
                        target.append(' ');
                    }
                }
                pendingSpace = false;
                target.append(ch);
            }
        }
        if (pendingSpace && !target.isEmpty()) {
            char last = target.charAt(target.length() - 1);
            if (last != '\n' && last != ' ') {
                target.append(' ');
            }
        }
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

    static String normalizeZipPath(String raw) throws BookParseException {
        String cleaned = raw.replace('\\', '/');
        Deque<String> parts = new ArrayDeque<>();
        for (String part : cleaned.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    throw new BookParseException("EPUB 路径越界：" + raw);
                }
                parts.removeLast();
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

    record HtmlText(String title, String text) {
    }
}
