package com.zzo1.guareader.service;

import com.intellij.openapi.util.JDOMUtil;
import com.intellij.util.xmlb.XmlSerializer;
import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.BookPage;
import com.zzo1.guareader.model.Chapter;
import com.zzo1.guareader.model.InlayPaginator;
import org.jdom.Element;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReaderProjectServiceTest {
    @Test
    void terminalAndInlayNavigateTheSameSharedPages() {
        Book book = sampleBook();
        List<BookPage> expected = InlayPaginator.paginate(book, 8, 12, 2);
        ReaderProjectService service = new ReaderProjectService(null);
        service.applySettings(new ReaderAppearance(
                true,
                "JetBrains Mono",
                14,
                "#A9B7C6",
                "#1E1F22",
                false,
                false,
                2,
                8,
                12
        ));
        service.activate(book);

        assertEquals(expected.get(0).content(), service.snapshot().content());
        assertEquals(service.snapshot(), service.inlaySnapshot());

        service.nextPage();
        assertEquals(expected.get(1).content(), service.snapshot().content());
        assertEquals(service.snapshot(), service.inlaySnapshot());

        service.nextInlayPage();
        assertEquals(expected.get(2).content(), service.snapshot().content());
        assertEquals(service.snapshot(), service.inlaySnapshot());

        service.previousInlayPage();
        assertEquals(expected.get(1).content(), service.snapshot().content());
    }

    @Test
    void migratesTheExistingSmallPageIndexWithoutResettingProgress() {
        Book book = sampleBook();
        ReaderProjectService.ReaderState loaded = new ReaderProjectService.ReaderState();
        loaded.activeBookId = book.id();
        loaded.inlayMaxLines = 2;
        loaded.inlayMinCharsPerLine = 8;
        loaded.inlayMaxCharsPerLine = 12;
        ReaderProjectService.BookEntry entry = new ReaderProjectService.BookEntry();
        entry.id = book.id();
        entry.sourcePath = book.sourcePath().toString();
        entry.pageIndex = 1;
        entry.inlayPageIndex = 5;
        loaded.books.add(entry);

        ReaderProjectService service = new ReaderProjectService(null);
        service.loadState(loaded);
        service.activate(book);

        assertEquals(6, service.snapshot().pageNumber());
        assertEquals(5, service.getState().books.getFirst().pageIndex);
        assertEquals(5, service.getState().books.getFirst().inlayPageIndex);
        assertTrue(service.getState().books.getFirst().sharedPaginationMigrated);
    }

    @Test
    void jumpsToOneBasedPageAndRejectsOutOfRangeValues() {
        Book book = sampleBook();
        ReaderProjectService service = new ReaderProjectService(null);
        service.activate(book);
        int pageCount = service.snapshot().pageCount();

        assertTrue(service.goToPage(pageCount));
        assertEquals(pageCount, service.snapshot().pageNumber());

        assertFalse(service.goToPage(0));
        assertFalse(service.goToPage(pageCount + 1));
        assertEquals(pageCount, service.snapshot().pageNumber());
    }

    @Test
    void marksPersistentStateAsModifiedWhenProgressChanges() {
        ReaderProjectService service = new ReaderProjectService(null);
        service.activate(sampleBook());
        long afterActivation = service.getStateModificationCount();

        service.nextPage();

        assertTrue(service.getStateModificationCount() > afterActivation);
    }

    @Test
    void sanitizesNullFieldsInLoadedStateWithoutThrowing() {
        ReaderProjectService.ReaderState loaded = new ReaderProjectService.ReaderState();
        loaded.activeBookId = null;
        ReaderProjectService.BookEntry broken = new ReaderProjectService.BookEntry();
        broken.id = "broken";
        broken.title = null;
        broken.sourcePath = "missing.txt";
        broken.fanqieBookId = null;
        broken.fanqieChapterId = null;
        broken.pageIndex = -10;
        loaded.books.add(broken);

        ReaderProjectService service = new ReaderProjectService(null);
        service.loadState(loaded);

        assertFalse(service.snapshot().hasBook());
        assertFalse(service.activateById("broken"));
        assertEquals(0, service.getState().books.getFirst().pageIndex);
    }

    @Test
    void notifiesListenersOutsideStateLockToPreventDeadlocks() throws Exception {
        ReaderProjectService service = new ReaderProjectService(null);
        service.activate(sampleBook());

        ExecutorService probe = Executors.newSingleThreadExecutor();
        CountDownLatch insideListener = new CountDownLatch(1);
        CountDownLatch probeSucceeded = new CountDownLatch(1);
        try {
            service.addListener(() -> {
                insideListener.countDown();
                Future<ReaderSnapshot> otherThreadRead = probe.submit(service::snapshot);
                try {
                    otherThreadRead.get(3, TimeUnit.SECONDS);
                    probeSucceeded.countDown();
                } catch (Exception ignored) {
                }
            });

            service.nextPage();

            assertTrue(insideListener.await(3, TimeUnit.SECONDS));
            assertTrue(probeSucceeded.await(3, TimeUnit.SECONDS), "Listener must not run while holding ReaderProjectService lock");
        } finally {
            probe.shutdownNow();
        }
    }

    @Test
    void exposesLocalChapterAnchorsRemovesItemsAndCapsLibrarySize() {
        ReaderProjectService service = new ReaderProjectService(null);
        Book multiChapter = new Book(
                "multi-chapter",
                "多章书籍",
                Path.of("multi-chapter.txt"),
                List.of(
                        new Chapter("第一章 初遇", "天地玄黄宇宙洪荒日月盈昃辰宿列张寒来暑往秋收冬藏".repeat(6)),
                        new Chapter("第二章 重逢", "云腾致雨露结为霜金生丽水玉出昆冈剑号巨阙珠称夜光".repeat(6))
                )
        );
        service.activate(multiChapter);

        List<ChapterAnchor> chapters = service.chapters();
        assertEquals(2, chapters.size());
        assertEquals("第一章 初遇", chapters.get(0).title());
        assertEquals(1, chapters.get(0).firstPageNumber());
        assertEquals("第二章 重逢", chapters.get(1).title());
        assertTrue(chapters.get(1).firstPageNumber() > 1);

        assertTrue(service.goToPage(chapters.get(1).firstPageNumber()));
        assertEquals("第二章 重逢", service.snapshot().chapterTitle());

        assertTrue(service.removeLibraryItem("multi-chapter"));
        assertFalse(service.snapshot().hasBook());
        assertTrue(service.library().isEmpty());

        for (int i = 0; i < 55; i++) {
            service.activate(new Book(
                    "book-" + i,
                    "书" + i,
                    Path.of("book-" + i + ".txt"),
                    List.of(new Chapter("正文", "内容" + i))
            ));
        }
        assertEquals(50, service.library().size());
        assertEquals("书54", service.snapshot().bookTitle());
    }

    @Test
    void reportsMissingSourceOnceAndRetriesOnlyWhenReopened(@TempDir Path directory) throws Exception {
        Path source = directory.resolve("moved.txt");
        ReaderProjectService.BookEntry entry = new ReaderProjectService.BookEntry();
        entry.id = "moved";
        entry.title = "被移走的书";
        entry.sourcePath = source.toString();
        ReaderProjectService.ReaderState loaded = new ReaderProjectService.ReaderState();
        loaded.activeBookId = entry.id;
        loaded.books.add(entry);

        Deque<Runnable> pendingLoads = new ArrayDeque<>();
        ReaderProjectService service = new ReaderProjectService(null, pendingLoads::add);
        service.loadState(loaded);
        // Every view reacts to a change by taking a new snapshot.
        service.addListener(service::snapshot);

        service.snapshot();
        assertEquals(1, pendingLoads.size());
        pendingLoads.remove().run();

        assertTrue(pendingLoads.isEmpty(), "A failed load must not be restarted by rendering its error");
        assertTrue(service.snapshot().errorMessage().startsWith("源文件不可用"), service.snapshot().errorMessage());
        assertTrue(pendingLoads.isEmpty());

        Files.writeString(source, "找回来的正文");
        assertTrue(service.activateById(entry.id));
        assertEquals(1, pendingLoads.size());
        pendingLoads.remove().run();
        assertEquals("找回来的正文", service.snapshot().content());
        assertTrue(pendingLoads.isEmpty());
    }

    @Test
    void reportsMalformedSourcePathInsteadOfThrowingWhileRendering() {
        ReaderProjectService.BookEntry entry = new ReaderProjectService.BookEntry();
        entry.id = "malformed";
        entry.sourcePath = "bad\0path.txt";
        ReaderProjectService.ReaderState loaded = new ReaderProjectService.ReaderState();
        loaded.activeBookId = entry.id;
        loaded.books.add(entry);

        Deque<Runnable> pendingLoads = new ArrayDeque<>();
        ReaderProjectService service = new ReaderProjectService(null, pendingLoads::add);
        service.loadState(loaded);

        service.snapshot();
        pendingLoads.remove().run();
        assertTrue(service.snapshot().errorMessage().startsWith("源文件不可用"));
        assertTrue(pendingLoads.isEmpty());
    }

    @Test
    void handsOutPersistentStateThatLaterChangesDoNotTouch() {
        ReaderProjectService service = new ReaderProjectService(null);
        service.activate(distinctBook("first"));
        service.activate(distinctBook("second"));
        setLinesPerPage(service, 4);
        service.goToPage(5);

        ReaderProjectService.ReaderState saved = service.getState();
        int opened = 0;
        // The IDE serializes the state on its own thread while the reader keeps changing it.
        for (ReaderProjectService.BookEntry ignored : saved.books) {
            service.activate(distinctBook("opened-while-saving-" + opened++));
        }
        service.activate(distinctBook("second"));
        service.goToPage(9);
        setLinesPerPage(service, 7);

        assertEquals(2, saved.books.size());
        assertEquals("second", saved.activeBookId);
        assertEquals(4, saved.inlayMaxLines);
        assertEquals(4, saved.books.getLast().pageIndex);
        assertEquals(4, service.getState().books.size());
        assertEquals(7, service.getState().inlayMaxLines);
    }

    @Test
    void survivesTheRoundTripThroughTheStateFile() {
        ReaderProjectService service = new ReaderProjectService(null);
        service.activate(distinctBook("first"));
        service.goToPage(12);
        setLinesPerPage(service, 7);
        Element saved = XmlSerializer.serialize(service.getState());

        ReaderProjectService restarted = new ReaderProjectService(null);
        restarted.loadState(XmlSerializer.deserialize(saved, ReaderProjectService.ReaderState.class));

        assertEquals(JDOMUtil.write(saved), JDOMUtil.write(XmlSerializer.serialize(restarted.getState())));
        restarted.activate(distinctBook("first"));
        setLinesPerPage(restarted, 3);
        assertEquals(12, restarted.snapshot().pageNumber());
    }

    @Test
    void keepsEveryBookAtItsTextWhenPaginationChanges() {
        Book first = distinctBook("first");
        Book second = distinctBook("second");
        ReaderProjectService service = new ReaderProjectService(null);
        service.activate(second);
        assertTrue(service.goToPage(20));
        String secondText = firstCharacter(service);
        service.activate(first);
        assertTrue(service.goToPage(11));
        String firstText = firstCharacter(service);

        setLinesPerPage(service, 7);
        assertTrue(service.snapshot().content().contains(firstText));
        service.activate(second);
        assertTrue(service.snapshot().content().contains(secondText), "An inactive book must not drift");

        setLinesPerPage(service, 3);
        assertEquals(20, service.snapshot().pageNumber(), "Trying another setting must not move the position");
        service.activate(first);
        assertEquals(11, service.snapshot().pageNumber());
    }

    @Test
    void convertsPageIndexesSavedBeforePositionsWereRecorded() {
        Book book = distinctBook("legacy");
        ReaderProjectService.ReaderState loaded = new ReaderProjectService.ReaderState();
        ReaderProjectService.BookEntry entry = new ReaderProjectService.BookEntry();
        entry.id = book.id();
        entry.sourcePath = book.sourcePath().toString();
        entry.pageIndex = 19;
        entry.inlayPageIndex = 19;
        entry.sharedPaginationMigrated = true;
        loaded.books.add(entry);
        String expected = InlayPaginator.paginate(book, 28, 42, 3).get(19).content().substring(0, 1);

        ReaderProjectService service = new ReaderProjectService(null);
        service.loadState(loaded);
        // The settings change before the old book is opened for the first time.
        setLinesPerPage(service, 7);
        ReaderProjectService restarted = new ReaderProjectService(null);
        restarted.loadState(service.getState());
        restarted.activate(book);

        assertTrue(restarted.snapshot().content().contains(expected));
    }

    private static void setLinesPerPage(ReaderProjectService service, int lines) {
        ReaderAppearance current = service.appearance();
        service.applySettings(new ReaderAppearance(
                current.followIdeTheme(),
                current.fontFamily(),
                current.fontSize(),
                current.foregroundHex(),
                current.backgroundHex(),
                current.bold(),
                current.italic(),
                lines,
                current.inlayMinCharsPerLine(),
                current.inlayMaxCharsPerLine()
        ));
    }

    private static String firstCharacter(ReaderProjectService service) {
        return service.snapshot().content().substring(0, 1);
    }

    /** Every character occurs once, so a single character identifies a place in the text. */
    private static Book distinctBook(String id) {
        StringBuilder opening = new StringBuilder();
        StringBuilder rest = new StringBuilder();
        for (int index = 0; index < 900; index++) {
            opening.append((char) ('\u4E00' + index));
        }
        for (int index = 900; index < 6_000; index++) {
            rest.append((char) ('\u4E00' + index));
        }
        return new Book(id, id, Path.of(id + ".txt"), List.of(
                new Chapter("一", opening.toString()),
                new Chapter("二", rest.toString())
        ));
    }

    private static Book sampleBook() {
        return new Book(
                "shared-pagination",
                "共享分页",
                Path.of("shared-pagination.txt"),
                List.of(new Chapter("正文", "天地玄黄宇宙洪荒日月盈昃辰宿列张寒来暑往秋收冬藏".repeat(30)))
        );
    }
}
