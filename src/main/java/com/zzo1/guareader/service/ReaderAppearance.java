package com.zzo1.guareader.service;

import java.util.Objects;

public record ReaderAppearance(
        boolean followIdeTheme,
        String fontFamily,
        int fontSize,
        String foregroundHex,
        String backgroundHex,
        boolean bold,
        boolean italic,
        int inlayMaxLines,
        int inlayMinCharsPerLine,
        int inlayMaxCharsPerLine
) {
    public ReaderAppearance {
        fontFamily = Objects.requireNonNullElse(fontFamily, "JetBrains Mono").strip();
        foregroundHex = normalizeColor(foregroundHex, "#A9B7C6");
        backgroundHex = normalizeColor(backgroundHex, "#1E1F22");
        fontSize = Math.clamp(fontSize, 9, 36);
        inlayMaxLines = Math.clamp(inlayMaxLines, 1, 8);
        inlayMinCharsPerLine = Math.clamp(inlayMinCharsPerLine, 8, 120);
        inlayMaxCharsPerLine = Math.clamp(inlayMaxCharsPerLine, inlayMinCharsPerLine, 120);
        if (fontFamily.isEmpty()) {
            fontFamily = "JetBrains Mono";
        }
    }

    private static String normalizeColor(String value, String fallback) {
        String candidate = Objects.requireNonNullElse(value, fallback).strip().toUpperCase();
        if (!candidate.startsWith("#")) {
            candidate = "#" + candidate;
        }
        return candidate.matches("#[0-9A-F]{6}") ? candidate : fallback;
    }
}
