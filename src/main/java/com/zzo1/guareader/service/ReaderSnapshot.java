package com.zzo1.guareader.service;

public record ReaderSnapshot(
        boolean hasBook,
        boolean decoyMode,
        String bookTitle,
        String chapterTitle,
        String content,
        int pageNumber,
        int pageCount,
        double progress,
        String errorMessage,
        java.awt.Font contentFont
) {
    public ReaderSnapshot(boolean hasBook, boolean decoyMode, String bookTitle, String chapterTitle,
                          String content, int pageNumber, int pageCount, double progress, String errorMessage) {
        this(hasBook, decoyMode, bookTitle, chapterTitle, content, pageNumber, pageCount, progress, errorMessage, null);
    }

    public static ReaderSnapshot empty(String errorMessage, boolean decoyMode) {
        return new ReaderSnapshot(
                false,
                decoyMode,
                "尚未导入电子书",
                "",
                "点击 Open 导入 TXT/EPUB，或点击“番茄”打开在线小说",
                0,
                0,
                0,
                errorMessage
        );
    }
}

