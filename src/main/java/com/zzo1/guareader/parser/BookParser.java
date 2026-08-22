package com.zzo1.guareader.parser;

import com.zzo1.guareader.model.Book;

import java.nio.file.Path;

public interface BookParser {
    boolean supports(Path path);

    Book parse(Path path) throws BookParseException;
}

