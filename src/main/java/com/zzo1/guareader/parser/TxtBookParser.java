package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.Chapter;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TxtBookParser implements BookParser {
    private static final Charset GB_18030 = Charset.forName("GB18030");
    private static final Pattern CHAPTER_HEADING = Pattern.compile(
            "(?mi)^[\\t ]*((?:第[0-9零〇一二三四五六七八九十百千万两]+[章节卷回部篇]|Chapter\\s+(?:[0-9]+|[IVXLCDM]+))[^\\r\\n]*)$"
    );

    @Override
    public boolean supports(Path path) {
        return extension(path).equals("txt");
    }

    @Override
    public Book parse(Path path) throws BookParseException {
        try {
            String text = decode(Files.readAllBytes(path)).replace("\r\n", "\n").replace('\r', '\n');
            text = text.replace("\u0000", "").strip();
            if (text.isEmpty()) {
                throw new BookParseException("TXT 文件没有可显示的文字");
            }
            String fileName = path.getFileName().toString();
            String title = fileName.substring(0, fileName.length() - 4);
            return new Book(BookIds.forPath(path), title, path, splitChapters(text));
        } catch (BookParseException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new BookParseException("无法读取 TXT 文件：" + exception.getMessage(), exception);
        }
    }

    private static String decode(byte[] bytes) throws CharacterCodingException {
        int offset = bytes.length >= 3
                && bytes[0] == (byte) 0xEF
                && bytes[1] == (byte) 0xBB
                && bytes[2] == (byte) 0xBF ? 3 : 0;
        ByteBuffer data = ByteBuffer.wrap(bytes, offset, bytes.length - offset);
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(data)
                    .toString();
        } catch (CharacterCodingException notUtf8) {
            data.rewind();
            return GB_18030.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(data)
                    .toString();
        }
    }

    private static List<Chapter> splitChapters(String text) {
        Matcher matcher = CHAPTER_HEADING.matcher(text);
        List<Heading> headings = new ArrayList<>();
        while (matcher.find()) {
            headings.add(new Heading(matcher.start(), matcher.end(), matcher.group(1).strip()));
        }
        if (headings.isEmpty()) {
            return List.of(new Chapter("正文", text));
        }

        List<Chapter> chapters = new ArrayList<>();
        String preface = text.substring(0, headings.getFirst().start()).strip();
        if (!preface.isEmpty()) {
            chapters.add(new Chapter("序章", preface));
        }
        for (int index = 0; index < headings.size(); index++) {
            Heading heading = headings.get(index);
            int end = index + 1 < headings.size() ? headings.get(index + 1).start() : text.length();
            chapters.add(new Chapter(heading.title(), text.substring(heading.end(), end)));
        }
        return chapters;
    }

    private static String extension(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private record Heading(int start, int end, String title) {
    }
}
