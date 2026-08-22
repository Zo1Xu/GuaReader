package com.zzo1.guareader.ui.inlay;

import org.junit.jupiter.api.Test;

import java.awt.Font;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CommentStyleResolverTest {
    private static final CommentStyleResolver.Delimiters FALLBACK =
            new CommentStyleResolver.Delimiters("// ", "");

    @Test
    void recognizesLineAndDocumentationCommentFormats() {
        assertEquals(
                new CommentStyleResolver.Delimiters("// ", ""),
                CommentStyleResolver.inferDelimiters("    // 当前行注释", FALLBACK)
        );
        assertEquals(
                new CommentStyleResolver.Delimiters(" * ", ""),
                CommentStyleResolver.inferDelimiters("     * @return value", FALLBACK)
        );
    }

    @Test
    void recognizesBlockCommentFormats() {
        assertEquals(
                new CommentStyleResolver.Delimiters("<!-- ", " -->"),
                CommentStyleResolver.inferDelimiters("  <!-- XML comment -->", FALLBACK)
        );
        assertEquals(
                new CommentStyleResolver.Delimiters("/* ", " */"),
                CommentStyleResolver.inferDelimiters(" /* CSS comment */", FALLBACK)
        );
    }

    @Test
    void inheritedFontStyleDoesNotBecomeBoldItalic() {
        assertEquals(Font.ITALIC, CommentStyleResolver.resolvedFontStyle(-1, Font.ITALIC));
        assertEquals(Font.PLAIN, CommentStyleResolver.resolvedFontStyle(-1, -1));
    }
}
