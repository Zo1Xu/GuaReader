package com.zzo1.guareader.model;

public record BookPage(
        int chapterIndex,
        int startOffset,
        int endOffset,
        String chapterTitle,
        String content
) {
}

