package com.zzo1.guareader.service;

public record LibraryItem(String id, String title, String sourcePath, int pageIndex) {
    @Override
    public String toString() {
        return title;
    }
}

