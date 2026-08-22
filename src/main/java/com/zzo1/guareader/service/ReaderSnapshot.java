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
        String errorMessage
) {
    public static ReaderSnapshot empty(String errorMessage, boolean decoyMode) {
        return new ReaderSnapshot(
                false,
                decoyMode,
                "尚未导入电子书",
                "",
                "点击 Open 导入 TXT 或 EPUB",
                0,
                0,
                0,
                errorMessage
        );
    }
}

