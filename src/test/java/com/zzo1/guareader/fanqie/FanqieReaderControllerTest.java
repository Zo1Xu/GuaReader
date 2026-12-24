package com.zzo1.guareader.fanqie;

import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.Chapter;
import com.zzo1.guareader.service.ReaderProjectService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FanqieReaderControllerTest {
    private static final String BOOK = FanqieClientTest.BOOK;
    private static final String ITEM = FanqieClientTest.ITEM;

    @Test
    void auxiliaryCatalogAndCookieTasksDoNotCancelInFlightChapterLoad() throws Exception {
        CountDownLatch chapterStarted = new CountDownLatch(1);
        CountDownLatch releaseChapter = new CountDownLatch(1);
        CountDownLatch chapterApplied = new CountDownLatch(1);
        CountDownLatch catalogDone = new CountDownLatch(1);
        CountDownLatch cookieDone = new CountDownLatch(1);

        FanqieClient client = new FanqieClient((uri, cookie) -> {
            String path = uri.getPath();
            if (path.startsWith("/reader/")) {
                chapterStarted.countDown();
                try {
                    assertTrue(releaseChapter.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return FanqieClientTest.page(false, "<p>第一章完整正文内容</p>", "", "").getBytes(StandardCharsets.UTF_8);
            }
            if (path.startsWith("/page/")) {
                String html = "window.__INITIAL_STATE__={\"page\":{\"bookId\":\"" + BOOK
                        + "\",\"bookName\":\"测试书\",\"volumeNameList\":[\"卷一\"],\"chapterListWithVolume\":["
                        + "[{\"itemId\":\"" + ITEM + "\",\"title\":\"第一章\"}]]}}";
                return html.getBytes(StandardCharsets.UTF_8);
            }
            if (path.equals("/api/user/info/v2")) {
                return "{\"code\":0,\"data\":{\"id\":\"42\"}}".getBytes(StandardCharsets.UTF_8);
            }
            throw new AssertionError("Unexpected URI: " + uri);
        });

        ReaderProjectService reader = new ReaderProjectService(null);
        reader.addListener(() -> {
            if (reader.fanqieChapter() != null) {
                chapterApplied.countDown();
            }
            String error = reader.snapshot().errorMessage();
            if (error != null && error.contains("官网登录状态已保存")) {
                cookieDone.countDown();
            }
        });

        AtomicReference<String> storedCookie = new AtomicReference<>();
        ExecutorService chapterExec = Executors.newSingleThreadExecutor();
        ExecutorService auxExec = Executors.newSingleThreadExecutor();
        FanqieReaderController controller = new FanqieReaderController(
                null,
                () -> reader,
                client,
                chapterExec,
                auxExec,
                Runnable::run,
                new FanqieReaderController.CredentialStore() {
                    @Override
                    public String get() {
                        return storedCookie.get();
                    }

                    @Override
                    public void set(String value) {
                        storedCookie.set(value);
                    }
                }
        );

        try {
            controller.openChapter(ITEM, 0);
            assertTrue(chapterStarted.await(5, TimeUnit.SECONDS));
            assertTrue(controller.isLoading());

            AtomicReference<FanqieBook> catalogBook = new AtomicReference<>();
            controller.catalog(BOOK, book -> {
                catalogBook.set(book);
                catalogDone.countDown();
            });
            controller.saveCookie("sessionid=abc");

            assertTrue(catalogDone.await(5, TimeUnit.SECONDS));
            assertNotNull(catalogBook.get());
            assertTrue(cookieDone.await(5, TimeUnit.SECONDS));
            assertEquals("sessionid=abc", storedCookie.get());
            assertTrue(controller.isLoading(), "Auxiliary tasks must not disturb chapter loading state");

            releaseChapter.countDown();
            assertTrue(chapterApplied.await(5, TimeUnit.SECONDS));
            assertFalse(controller.isLoading());
            assertEquals("第一章完整正文内容", reader.snapshot().content());
        } finally {
            controller.dispose();
        }
    }

    @Test
    void errorDuringChapterLoadAlwaysResetsLoadingFlag() throws Exception {
        CountDownLatch messageReceived = new CountDownLatch(1);
        FanqieClient client = new FanqieClient((uri, cookie) -> {
            throw new AssertionError("Simulated fatal error");
        });
        ReaderProjectService reader = new ReaderProjectService(null);
        reader.addListener(() -> {
            if ("读取失败，请稍后重试。".equals(reader.snapshot().errorMessage())) {
                messageReceived.countDown();
            }
        });

        FanqieReaderController controller = new FanqieReaderController(
                null,
                () -> reader,
                client,
                Executors.newSingleThreadExecutor(),
                Executors.newSingleThreadExecutor(),
                Runnable::run,
                new FanqieReaderController.CredentialStore() {
                    @Override
                    public String get() {
                        return null;
                    }

                    @Override
                    public void set(String value) {
                    }
                }
        );

        try {
            controller.openChapter(ITEM, 0);
            assertTrue(messageReceived.await(5, TimeUnit.SECONDS));
            assertFalse(controller.isLoading(), "loading must reset even after an Error");
        } finally {
            controller.dispose();
        }
    }

    @Test
    void staleChapterLoadIsDiscardedWhenLocalBookActivates() throws Exception {
        CountDownLatch chapterStarted = new CountDownLatch(1);
        CountDownLatch releaseChapter = new CountDownLatch(1);
        CountDownLatch taskFinished = new CountDownLatch(1);

        FanqieClient client = new FanqieClient((uri, cookie) -> {
            chapterStarted.countDown();
            try {
                assertTrue(releaseChapter.await(5, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return FanqieClientTest.page(false, "<p>过期的在线章节</p>", "", "").getBytes(StandardCharsets.UTF_8);
        });
        ReaderProjectService reader = new ReaderProjectService(null);
        FanqieReaderController controller = new FanqieReaderController(
                null,
                () -> reader,
                client,
                Executors.newSingleThreadExecutor(),
                Executors.newSingleThreadExecutor(),
                runnable -> {
                    runnable.run();
                    taskFinished.countDown();
                },
                new FanqieReaderController.CredentialStore() {
                    @Override
                    public String get() {
                        return null;
                    }

                    @Override
                    public void set(String value) {
                    }
                }
        );

        try {
            controller.openChapter(ITEM, 0);
            assertTrue(chapterStarted.await(5, TimeUnit.SECONDS));
            reader.activate(new Book("local", "本地书", Path.of("local.txt"), List.of(new Chapter("一", "本地正文"))));
            releaseChapter.countDown();
            assertTrue(taskFinished.await(5, TimeUnit.SECONDS));
            assertEquals("本地正文", reader.snapshot().content());
            assertFalse(controller.isLoading());
        } finally {
            controller.dispose();
        }
    }

    @Test
    void cachesChaptersSupportsReloadAndPrefetchesWithoutRedundantCatalogRequests() throws Exception {
        String chapter1 = "7670031790517518872";
        String chapter2 = "7670031790517518873";
        AtomicInteger readerRequests = new AtomicInteger();
        AtomicInteger bookRequests = new AtomicInteger();
        CountDownLatch prefetched = new CountDownLatch(1);

        FanqieClient client = new FanqieClient((uri, cookie) -> {
            String path = uri.getPath();
            if (path.startsWith("/page/")) {
                bookRequests.incrementAndGet();
                throw new AssertionError("Should not fetch catalog synchronously when chapter already has neighbors");
            }
            int call = readerRequests.incrementAndGet();
            if (path.endsWith(chapter1)) {
                return chapterPage(chapter1, "第一章", "内容版本" + call, "", chapter2)
                        .getBytes(StandardCharsets.UTF_8);
            }
            if (path.endsWith(chapter2)) {
                prefetched.countDown();
                return chapterPage(chapter2, "第二章", "第二章预取正文", chapter1, "")
                        .getBytes(StandardCharsets.UTF_8);
            }
            throw new AssertionError("Unexpected URI: " + uri);
        });

        ReaderProjectService reader = new ReaderProjectService(null);
        AtomicReference<CountDownLatch> uiLatch = new AtomicReference<>(new CountDownLatch(1));
        ExecutorService auxExec = Executors.newSingleThreadExecutor();
        FanqieReaderController controller = new FanqieReaderController(
                null,
                () -> reader,
                client,
                Executors.newSingleThreadExecutor(),
                auxExec,
                runnable -> {
                    runnable.run();
                    uiLatch.get().countDown();
                },
                new FanqieReaderController.CredentialStore() {
                    @Override
                    public String get() {
                        return null;
                    }

                    @Override
                    public void set(String value) {
                    }
                }
        );

        try {
            controller.openChapter(chapter1, 0);
            assertTrue(uiLatch.get().await(5, TimeUnit.SECONDS));
            assertEquals("内容版本1", reader.snapshot().content());
            assertEquals(1, readerRequests.get());
            assertEquals(0, bookRequests.get());

            // Reopening chapter1 hits LRU cache without a network request.
            uiLatch.set(new CountDownLatch(1));
            controller.openChapter(chapter1, 0);
            assertTrue(uiLatch.get().await(5, TimeUnit.SECONDS));
            assertEquals("内容版本1", reader.snapshot().content());
            assertEquals(1, readerRequests.get());

            // Silent prefetch warms chapter2 in background; opening chapter2 then needs no extra request.
            controller.prefetch(chapter2);
            assertTrue(prefetched.await(5, TimeUnit.SECONDS));
            auxExec.submit(() -> {}).get(5, TimeUnit.SECONDS);

            uiLatch.set(new CountDownLatch(1));
            controller.openChapter(chapter2, 0);
            assertTrue(uiLatch.get().await(5, TimeUnit.SECONDS));
            assertEquals("第二章预取正文", reader.snapshot().content());
            assertEquals(2, readerRequests.get());

            // reloadChapter bypasses the LRU cache and fetches a fresh copy.
            uiLatch.set(new CountDownLatch(1));
            controller.reloadChapter(chapter1, 0);
            assertTrue(uiLatch.get().await(5, TimeUnit.SECONDS));
            assertEquals("内容版本3", reader.snapshot().content());
            assertEquals(3, readerRequests.get());
        } finally {
            controller.dispose();
        }
    }

    private static String chapterPage(String itemId, String title, String content, String previous, String next) {
        return "window.__INITIAL_STATE__={\"reader\":{\"chapterData\":{"
                + "\"itemId\":\"" + itemId + "\","
                + "\"bookId\":\"" + BOOK + "\","
                + "\"bookName\":\"示例书\","
                + "\"title\":\"" + title + "\","
                + "\"content\":\"<p>" + content + "</p>\","
                + "\"isChapterLock\":false,"
                + "\"preItemId\":\"" + previous + "\","
                + "\"nextItemId\":\"" + next + "\""
                + "}}};";
    }
}
