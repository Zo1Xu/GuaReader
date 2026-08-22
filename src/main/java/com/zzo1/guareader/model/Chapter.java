package com.zzo1.guareader.model;

import java.util.Objects;

public record Chapter(String title, String content) {
    public Chapter {
        title = Objects.requireNonNullElse(title, "正文").strip();
        content = Objects.requireNonNullElse(content, "").strip();
        if (title.isEmpty()) {
            title = "正文";
        }
    }
}

