package com.zzo1.guareader.service;

import com.zzo1.guareader.fanqie.FanqieChapter;
import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.Chapter;
import org.junit.jupiter.api.Test;

import java.awt.Font;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FanqieReadingStateTest {
    private static final Font FONT = new Font(Font.DIALOG, Font.PLAIN, 14);

    @Test
    void sharesPageAndFontAcrossTerminalAndInlay() {
        var reader = new ReaderProjectService(null);
        reader.activateFanqie(chapter("1234567890123"), 0);
        assertEquals(reader.snapshot(), reader.inlaySnapshot());
        assertSame(FONT, reader.snapshot().contentFont());
        long pendingRevision = reader.contentRevision();
        reader.nextInlayPage();
        assertTrue(reader.contentRevision() > pendingRevision);
        assertEquals(2, reader.snapshot().pageNumber());
        assertEquals(reader.snapshot(), reader.inlaySnapshot());
        assertTrue(reader.goToPage(4));
        assertEquals(4, reader.inlaySnapshot().pageNumber());
    }

    @Test
    void restoresChapterAndPageWithoutPersistingBodyOrFont() {
        var reader = new ReaderProjectService(null);
        var chapter = chapter("1234567890123");
        reader.activateFanqie(chapter, 0);
        reader.goToPage(5);
        var persisted = reader.getState();
        assertEquals(chapter.id(), persisted.books.getFirst().fanqieChapterId);
        assertEquals("https://fanqienovel.com/page/" + chapter.bookId(), persisted.books.getFirst().sourcePath);

        var reopened = new ReaderProjectService(null);
        reopened.loadState(persisted);
        assertFalse(reopened.snapshot().hasBook()); // No local parser is called for a URL.
        reopened.previousPage(); // A keypress while restoring must not reset the saved page.
        assertEquals(4, reopened.getState().books.getFirst().pageIndex);
        assertEquals(chapter.id(), reopened.savedFanqieChapter(chapter.bookId()));
        reopened.activateFanqie(chapter, ReaderProjectService.RESTORE_PAGE);
        assertEquals(5, reopened.snapshot().pageNumber());
    }

    @Test
    void chapterChangesResetPagesAndReverseNavigationLandsOnLastPage() {
        var reader = new ReaderProjectService(null);
        reader.activateFanqie(chapter("1234567890123"), 0);
        reader.goToPage(5);
        reader.activateFanqie(chapter("1234567890124"), ReaderProjectService.RESTORE_PAGE);
        assertEquals(1, reader.snapshot().pageNumber());
        reader.activateFanqie(chapter("1234567890123"), ReaderProjectService.LAST_PAGE);
        assertEquals(reader.snapshot().pageCount(), reader.snapshot().pageNumber());
        assertEquals(1, reader.library().size());
    }

    @Test
    void localImportRemovesOnlineFontAndInvalidatesPendingChapterResult() {
        var reader = new ReaderProjectService(null);
        reader.activateFanqie(chapter("1234567890123"), 0);
        long revision = reader.contentRevision();
        reader.activate(new Book("local", "本地", Path.of("local.txt"), List.of(new Chapter("一", "本地内容"))));
        assertTrue(reader.contentRevision() > revision);
        assertNull(reader.snapshot().contentFont());
        assertNull(reader.fanqieChapter());
        assertEquals("本地内容", reader.inlaySnapshot().content());
    }

    @Test
    void requestFailureRetainsCurrentPageAndPanicRemainsShared() {
        var reader = new ReaderProjectService(null);
        reader.activateFanqie(chapter("1234567890123"), 0);
        reader.goToPage(3);
        reader.setOnlineMessage("连接失败");
        assertEquals(3, reader.snapshot().pageNumber());
        assertEquals("连接失败", reader.snapshot().errorMessage());
        reader.toggleDecoyMode();
        assertTrue(reader.inlaySnapshot().decoyMode());
        assertEquals(reader.snapshot(), reader.inlaySnapshot());
    }

    @Test
    void restoresTheSameTextAfterPaginationChangesWhileAnotherBookIsOpen() {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 3_000; index++) {
            text.append((char) ('\u4E00' + index));
        }
        var chapter = new FanqieChapter("1234567890123", "7665193065501445145", "测试书", "测试章",
                text.toString(), "", "", FONT);
        var reader = new ReaderProjectService(null);
        reader.activateFanqie(chapter, 0);
        reader.goToPage(12);
        String expected = reader.snapshot().content().substring(0, 1);
        reader.activate(new Book("local", "本地", Path.of("local.txt"), List.of(new Chapter("一", "本地内容"))));
        var current = reader.appearance();
        reader.applySettings(new ReaderAppearance(current.followIdeTheme(), current.fontFamily(), current.fontSize(),
                current.foregroundHex(), current.backgroundHex(), current.bold(), current.italic(), 7,
                current.inlayMinCharsPerLine(), current.inlayMaxCharsPerLine()));

        reader.activateFanqie(chapter, ReaderProjectService.RESTORE_PAGE);

        assertTrue(reader.snapshot().content().contains(expected));
    }

    private static FanqieChapter chapter(String id) {
        return new FanqieChapter(id, "7665193065501445145", "测试书", "测试章",
                "天地玄黄\uE000\uE001宇宙洪荒日月盈昃辰宿列张寒来暑往秋收冬藏".repeat(40),
                "", "", FONT);
    }
}