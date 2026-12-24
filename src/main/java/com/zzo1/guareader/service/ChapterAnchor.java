package com.zzo1.guareader.service;

public record ChapterAnchor(int chapterIndex, String title, int firstPageNumber) {
    @Override
    public String toString() {
        return title + "  ·  P" + firstPageNumber;
    }
}
