package com.zzo1.guareader.fanqie;

import java.awt.Font;

public record FanqieChapter(
        String id, String bookId, String bookTitle, String title, String content,
        String previousId, String nextId, Font font
) {
    public FanqieChapter withNeighbors(String previous, String next) {
        return new FanqieChapter(id, bookId, bookTitle, title, content, previous, next, font);
    }
}