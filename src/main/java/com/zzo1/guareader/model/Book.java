package com.zzo1.guareader.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public record Book(String id, String title, Path sourcePath, List<Chapter> chapters) {
    public Book {
        id = Objects.requireNonNull(id, "id");
        title = Objects.requireNonNullElse(title, "未命名").strip();
        sourcePath = Objects.requireNonNull(sourcePath, "sourcePath").toAbsolutePath().normalize();
        chapters = List.copyOf(Objects.requireNonNull(chapters, "chapters"));
        if (title.isEmpty()) {
            title = "未命名";
        }
        if (chapters.isEmpty()) {
            throw new IllegalArgumentException("An e-book must contain at least one chapter");
        }
    }
}

