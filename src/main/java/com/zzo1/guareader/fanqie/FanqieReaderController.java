package com.zzo1.guareader.fanqie;

import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.zzo1.guareader.service.ReaderProjectService;

import java.io.IOException;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.Supplier;

@Service(Service.Level.PROJECT)
public final class FanqieReaderController implements Disposable {
    private static final CredentialAttributes CREDENTIALS = new CredentialAttributes("GuaReader Fanqie Website");
    private final Project project;
    private final Supplier<ReaderProjectService> readerSupplier;
    private final FanqieClient client;
    private final ExecutorService chapterExecutor;
    private final ExecutorService auxiliaryExecutor;
    private final Consumer<Runnable> uiDispatcher;
    private final CredentialStore credentials;
    private final Object taskLock = new Object();
    private final AtomicLong chapterGeneration = new AtomicLong();
    private final AtomicLong catalogGeneration = new AtomicLong();
    private final Map<String, FanqieBook> books = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, FanqieBook> eldest) {
            return size() > 4;
        }
    };
    private final Map<String, FanqieChapter> chapters = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, FanqieChapter> eldest) {
            return size() > 5;
        }
    };
    private final Set<String> prefetching = new HashSet<>();
    private Future<?> chapterPending;
    private Future<?> catalogPending;
    private volatile boolean disposed;
    private volatile boolean loading;

    public FanqieReaderController(Project project) {
        this(
                project,
                () -> ReaderProjectService.getInstance(project),
                new FanqieClient(),
                AppExecutorUtil.createBoundedApplicationPoolExecutor("GuaReader Fanqie Chapter", 1),
                AppExecutorUtil.createBoundedApplicationPoolExecutor("GuaReader Fanqie Auxiliary", 1),
                runnable -> ApplicationManager.getApplication().invokeLater(runnable),
                new CredentialStore() {
                    @Override
                    public String get() {
                        return PasswordSafe.getInstance().getPassword(CREDENTIALS);
                    }

                    @Override
                    public void set(String value) {
                        PasswordSafe.getInstance().setPassword(CREDENTIALS, value);
                    }
                }
        );
    }

    FanqieReaderController(
            Project project,
            Supplier<ReaderProjectService> readerSupplier,
            FanqieClient client,
            ExecutorService chapterExecutor,
            ExecutorService auxiliaryExecutor,
            Consumer<Runnable> uiDispatcher,
            CredentialStore credentials
    ) {
        this.project = project;
        this.readerSupplier = readerSupplier;
        this.client = client;
        this.chapterExecutor = chapterExecutor;
        this.auxiliaryExecutor = auxiliaryExecutor;
        this.uiDispatcher = uiDispatcher;
        this.credentials = credentials;
    }

    public static FanqieReaderController getInstance(Project project) {
        return project.getService(FanqieReaderController.class);
    }

    public boolean isLoading() {
        return loading;
    }

    public void open(String input) {
        FanqieInput parsed = FanqieInput.parse(input);
        ReaderProjectService reader = readerSupplier.get();
        submitChapter(() -> {
            String id = parsed.id();
            if (!parsed.chapter()) {
                FanqieBook book = book(id, true);
                if (book.chapters().isEmpty()) throw new IOException("这本书没有可读取的目录。");
                String saved = reader.savedFanqieChapter(id);
                id = book.chapters().stream().anyMatch(row -> row.id().equals(saved))
                        ? saved : book.chapters().getFirst().id();
            }
            return chapter(id, false);
        }, chapter -> reader.activateFanqie(chapter, ReaderProjectService.RESTORE_PAGE));
    }

    public void openChapter(String id, int page) {
        ReaderProjectService reader = readerSupplier.get();
        submitChapter(() -> chapter(id, false), chapter -> reader.activateFanqie(chapter, page));
    }

    public void reloadChapter(String id, int page) {
        synchronized (chapters) {
            chapters.remove(id);
        }
        ReaderProjectService reader = readerSupplier.get();
        submitChapter(() -> chapter(id, true), chapter -> reader.activateFanqie(chapter, page));
    }

    public void prefetch(String id) {
        if (!FanqieInput.validId(id) || isInactive()) return;
        synchronized (chapters) {
            if (chapters.containsKey(id) || !prefetching.add(id)) return;
        }
        synchronized (taskLock) {
            if (isInactive()) {
                synchronized (chapters) {
                    prefetching.remove(id);
                }
                return;
            }
            try {
                auxiliaryExecutor.submit(() -> {
                    try {
                        chapter(id, false);
                    } catch (Throwable ignored) {
                        // Prefetch is best-effort and must never surface errors or block active reading.
                    } finally {
                        synchronized (chapters) {
                            prefetching.remove(id);
                        }
                    }
                });
            } catch (RejectedExecutionException ignored) {
                synchronized (chapters) {
                    prefetching.remove(id);
                }
            }
        }
    }

    public void navigate(String id, int page) {
        // Auto-repeat at a page boundary must not queue duplicate chapter requests.
        if (!loading && FanqieInput.validId(id)) openChapter(id, page);
    }

    public void catalog(String bookId, Consumer<FanqieBook> callback) {
        submitCatalog(() -> book(bookId, true), callback);
    }

    public void saveCookie(String value) {
        String cookie = FanqieClient.normalizeCookie(value);
        readerSupplier.get().setOnlineMessage("正在验证番茄登录状态…");
        submitAuxiliary(() -> {
            client.validateCookie(cookie);
            credentials.set(cookie);
            return "官网登录状态已保存。请重新打开受限章节。";
        }, message -> readerSupplier.get().setOnlineMessage(message));
    }

    public void clearCookie() {
        synchronized (chapters) {
            chapters.clear();
        }
        submitAuxiliary(() -> {
            credentials.set(null);
            return "已清除番茄登录状态。";
        }, message -> readerSupplier.get().setOnlineMessage(message));
    }

    private FanqieBook book(String id, boolean refresh) throws IOException {
        if (!refresh) {
            synchronized (books) {
                FanqieBook cached = books.get(id);
                if (cached != null) return cached;
            }
        }
        FanqieBook book = client.getBook(id);
        synchronized (books) {
            books.put(id, book);
        }
        return book;
    }

    private FanqieChapter chapter(String id, boolean forceRefresh) throws IOException {
        if (!forceRefresh) {
            synchronized (chapters) {
                FanqieChapter cached = chapters.get(id);
                if (cached != null) return cached;
            }
        }
        FanqieChapter chapter = client.getChapter(id, credentials::get);
        chapter = enrichNeighbors(chapter);
        synchronized (chapters) {
            chapters.put(id, chapter);
        }
        return chapter;
    }

    private FanqieChapter enrichNeighbors(FanqieChapter chapter) {
        FanqieBook book;
        synchronized (books) {
            book = books.get(chapter.bookId());
        }
        if (book == null && chapter.previousId().isBlank() && chapter.nextId().isBlank()) {
            try {
                book = book(chapter.bookId(), false);
            } catch (IOException ignored) {
                // Reading remains usable when only the directory request fails.
                return chapter;
            }
        }
        if (book == null) {
            return chapter;
        }
        for (int i = 0; i < book.chapters().size(); i++) {
            if (book.chapters().get(i).id().equals(chapter.id())) {
                return chapter.withNeighbors(
                        i == 0 ? "" : book.chapters().get(i - 1).id(),
                        i + 1 == book.chapters().size() ? "" : book.chapters().get(i + 1).id()
                );
            }
        }
        return chapter;
    }

    private <T> void submitChapter(IoTask<T> operation, Consumer<T> callback) {
        ReaderProjectService reader = readerSupplier.get();
        long revision = reader.contentRevision();
        long ticket;
        synchronized (taskLock) {
            if (isInactive()) return;
            ticket = chapterGeneration.incrementAndGet();
            if (chapterPending != null) chapterPending.cancel(true);
            loading = true;
            try {
                chapterPending = chapterExecutor.submit(() -> runChapterTask(operation, callback, reader, revision, ticket));
            } catch (RejectedExecutionException ignored) {
                clearLoading(ticket);
                return;
            }
        }
        reader.setOnlineMessage("正在连接番茄小说…");
    }

    private <T> void runChapterTask(
            IoTask<T> operation,
            Consumer<T> callback,
            ReaderProjectService reader,
            long revision,
            long ticket
    ) {
        boolean handedToUi = false;
        try {
            T result = operation.run();
            handedToUi = dispatchUi(() -> {
                if (isInactive() || ticket != chapterGeneration.get()) return;
                clearLoading(ticket);
                if (reader.contentRevision() != revision) return;
                reader.setOnlineMessage(null);
                callback.accept(result);
            });
        } catch (Throwable throwable) {
            String message = safeErrorMessage(throwable);
            handedToUi = dispatchUi(() -> {
                if (isInactive() || ticket != chapterGeneration.get()) return;
                clearLoading(ticket);
                if (reader.contentRevision() != revision) return;
                reader.setOnlineMessage(message);
            });
            if (throwable instanceof Error error) {
                throw error;
            }
        } finally {
            if (!handedToUi) {
                clearLoading(ticket);
            }
        }
    }

    private <T> void submitCatalog(IoTask<T> operation, Consumer<T> callback) {
        ReaderProjectService reader = readerSupplier.get();
        long ticket;
        synchronized (taskLock) {
            if (isInactive()) return;
            ticket = catalogGeneration.incrementAndGet();
            if (catalogPending != null) catalogPending.cancel(true);
            try {
                catalogPending = auxiliaryExecutor.submit(() -> {
                    try {
                        T result = operation.run();
                        dispatchUi(() -> {
                            if (isInactive() || ticket != catalogGeneration.get()) return;
                            reader.setOnlineMessage(null);
                            callback.accept(result);
                        });
                    } catch (Throwable throwable) {
                        String message = safeErrorMessage(throwable);
                        dispatchUi(() -> {
                            if (isInactive() || ticket != catalogGeneration.get()) return;
                            reader.setOnlineMessage(message);
                        });
                        if (throwable instanceof Error error) {
                            throw error;
                        }
                    }
                });
            } catch (RejectedExecutionException ignored) {
                return;
            }
        }
        reader.setOnlineMessage("正在获取章节目录…");
    }

    private <T> void submitAuxiliary(IoTask<T> operation, Consumer<T> callback) {
        ReaderProjectService reader = readerSupplier.get();
        synchronized (taskLock) {
            if (isInactive()) return;
            try {
                auxiliaryExecutor.submit(() -> {
                    try {
                        T result = operation.run();
                        dispatchUi(() -> {
                            if (isInactive()) return;
                            callback.accept(result);
                        });
                    } catch (Throwable throwable) {
                        String message = safeErrorMessage(throwable);
                        dispatchUi(() -> {
                            if (isInactive()) return;
                            reader.setOnlineMessage(message);
                        });
                        if (throwable instanceof Error error) {
                            throw error;
                        }
                    }
                });
            } catch (RejectedExecutionException ignored) {
            }
        }
    }

    private boolean dispatchUi(Runnable runnable) {
        if (isInactive()) return false;
        try {
            uiDispatcher.accept(runnable);
            return true;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void clearLoading(long ticket) {
        synchronized (taskLock) {
            if (ticket == chapterGeneration.get()) {
                loading = false;
            }
        }
    }

    private boolean isInactive() {
        return disposed || (project != null && project.isDisposed());
    }

    private static String safeErrorMessage(Throwable throwable) {
        // Do not expose HTTP diagnostics, headers or secrets in UI/logs.
        String message = throwable instanceof IOException ? throwable.getMessage() : "读取失败，请稍后重试。";
        if (message == null || message.contains("http") || message.contains("Cookie:")) {
            return "官网请求失败，请检查网络或稍后重试。";
        }
        return message;
    }

    @Override
    public void dispose() {
        synchronized (taskLock) {
            disposed = true;
            loading = false;
            chapterGeneration.incrementAndGet();
            catalogGeneration.incrementAndGet();
            if (chapterPending != null) chapterPending.cancel(true);
            if (catalogPending != null) catalogPending.cancel(true);
            chapterExecutor.shutdownNow();
            auxiliaryExecutor.shutdownNow();
        }
        synchronized (books) {
            books.clear();
        }
        synchronized (chapters) {
            chapters.clear();
            prefetching.clear();
        }
    }

    interface CredentialStore {
        String get();

        void set(String value);
    }

    @FunctionalInterface
    private interface IoTask<T> {
        T run() throws Exception;
    }
}