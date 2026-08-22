package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class BookParserRegistry {
    private final List<BookParser> parsers;

    public BookParserRegistry() {
        this(List.of(new TxtBookParser(), new EpubBookParser()));
    }

    BookParserRegistry(List<BookParser> parsers) {
        this.parsers = List.copyOf(parsers);
    }

    public Book parse(Path source) throws BookParseException {
        Path path = source.toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) {
            throw new BookParseException("文件不存在或不是普通文件：" + path);
        }
        return parsers.stream()
                .filter(parser -> parser.supports(path))
                .findFirst()
                .orElseThrow(() -> new BookParseException("仅支持 .txt 和 .epub 文件"))
                .parse(path);
    }
}

