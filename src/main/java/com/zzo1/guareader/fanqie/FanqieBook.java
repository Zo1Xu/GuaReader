package com.zzo1.guareader.fanqie;

import java.util.List;

public record FanqieBook(String id, String title, String author, List<ChapterItem> chapters) {
    public FanqieBook {
        chapters = List.copyOf(chapters);
    }

    public record ChapterItem(String id, String title, String volume, boolean locked) {
        @Override
        public String toString() {
            return volume + " · " + title + (locked ? "（官网受限）" : "");
        }
    }
}