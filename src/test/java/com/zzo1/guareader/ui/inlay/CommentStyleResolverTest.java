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
                new CommentStyleResolver.CommentPresentation(
                        new CommentStyleResolver.Delimiters("//  ", ""),
                        4
                ),
                CommentStyleResolver.inferPresentation("    //  当前行注释", FALLBACK)
        );
        assertEquals(
                new CommentStyleResolver.CommentPresentation(
                        new CommentStyleResolver.Delimiters("* ", ""),
                        5
                ),
                CommentStyleResolver.inferPresentation("     * @return value", FALLBACK)
        );
    }

    @Test
    void recognizesBlockCommentFormats() {
        assertEquals(
                new CommentStyleResolver.CommentPresentation(
                        new CommentStyleResolver.Delimiters("<!-- ", " -->"),
                        2
                ),
                CommentStyleResolver.inferPresentation("  <!-- XML comment -->", FALLBACK)
        );
        assertEquals(
                new CommentStyleResolver.CommentPresentation(
                        new CommentStyleResolver.Delimiters("/* ", " */"),
                        1
                ),
                CommentStyleResolver.inferPresentation(" /* CSS comment */", FALLBACK)
        );
    }

    @Test
    void usesBlockBodyAfterOpenerAndCompleteBlockCommentAfterCloser() {
        assertEquals(
                new CommentStyleResolver.CommentPresentation(
                        new CommentStyleResolver.Delimiters("* ", ""),
                        5
                ),
                CommentStyleResolver.inferPresentation("    /* block begins", FALLBACK)
        );
        assertEquals(
                new CommentStyleResolver.CommentPresentation(
                        new CommentStyleResolver.Delimiters("* ", ""),
                        5
                ),
                CommentStyleResolver.inferPresentation("    /** documentation begins", FALLBACK)
        );
        assertEquals(
                new CommentStyleResolver.CommentPresentation(
                        new CommentStyleResolver.Delimiters("/* ", " */"),
                        4
                ),
                CommentStyleResolver.inferPresentation("    */", FALLBACK)
        );
    }

    @Test
    void ignoresCommentMarkersInsideStrings() {
        assertEquals(
                new CommentStyleResolver.CommentPresentation(FALLBACK, -1),
                CommentStyleResolver.inferPresentation(
                        "String url = \"https://github.com/596927332/GuaReader\";",
                        FALLBACK
                )
        );
    }

    @Test
    void inheritedFontStyleDoesNotBecomeBoldItalic() {
        assertEquals(Font.ITALIC, CommentStyleResolver.resolvedFontStyle(-1, Font.ITALIC));
        assertEquals(Font.PLAIN, CommentStyleResolver.resolvedFontStyle(-1, -1));
    }
}
