package com.zzo1.guareader.service;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponentWithModificationTracker;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.xmlb.XmlSerializerUtil;
import com.zzo1.guareader.fanqie.FanqieChapter;
import com.zzo1.guareader.fanqie.FanqieInput;
import com.zzo1.guareader.fanqie.FanqieReaderController;
import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.BookPage;
import com.zzo1.guareader.model.BookPaginator;
import com.zzo1.guareader.model.Chapter;
import com.zzo1.guareader.model.InlayPaginator;
import com.zzo1.guareader.parser.BookParseException;
import com.zzo1.guareader.parser.BookParserRegistry;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

@Service(Service.Level.PROJECT)
@State(name = "GuaReaderProjectState", storages = @Storage(StoragePathMacros.WORKSPACE_FILE))
public final class ReaderProjectService implements PersistentStateComponentWithModificationTracker<ReaderProjectService.ReaderState>, Disposable {
    private static final long SAVE_DEBOUNCE_MILLIS = 1_500L;
    private static final int MAX_LIBRARY_ITEMS = 50;

    private final Project project;
    private final @Nullable Executor localLoadExecutor;
    private final BookParserRegistry parserRegistry = new BookParserRegistry();
    private final CopyOnWriteArrayList<ReaderListener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong stateModificationCount = new AtomicLong();
    private final Object stateLock = new Object();

    private ReaderState state = new ReaderState();
    private Book activeBook;
    private List<BookPage> pages = List.of();
    private String loadError;
    private boolean decoyMode;
    private FanqieChapter onlineChapter;
    private long contentRevision;
    private boolean onlineRestoreRequested;
    private String localLoadInFlightId;
    private String localLoadFailedId;
    private ScheduledFuture<?> pendingSave;
    private volatile boolean disposed;
    public static final int RESTORE_PAGE = -2;
    public static final int LAST_PAGE = -1;

    public ReaderProjectService(Project project) {
        this(project, null);
    }

    /** An explicit executor makes local books load asynchronously without a running IDE application. */
    ReaderProjectService(Project project, @Nullable Executor localLoadExecutor) {
        this.project = project;
        this.localLoadExecutor = localLoadExecutor;
    }

    public static ReaderProjectService getInstance(Project project) {
        return project.getService(ReaderProjectService.class);
    }

    @Override
    public @NotNull ReaderState getState() {
        // The IDE serializes the result on its own thread after this lock is released, so it needs its own copy.
        synchronized (stateLock) {
            ReaderState copy = new ReaderState();
            XmlSerializerUtil.copyBean(state, copy);
            copy.books = new ArrayList<>(state.books.size());
            for (BookEntry entry : state.books) {
                BookEntry entryCopy = new BookEntry();
                XmlSerializerUtil.copyBean(entry, entryCopy);
                copy.books.add(entryCopy);
            }
            return copy;
        }
    }

    @Override
    public long getStateModificationCount() {
        return stateModificationCount.get();
    }

    @Override
    public void loadState(@NotNull ReaderState loaded) {
        synchronized (stateLock) {
            ReaderState sanitized = new ReaderState();
            XmlSerializerUtil.copyBean(loaded, sanitized);
            sanitized.activeBookId = Objects.requireNonNullElse(sanitized.activeBookId, "");
            sanitized.fontFamily = Objects.requireNonNullElse(sanitized.fontFamily, "JetBrains Mono");
            sanitized.foregroundHex = Objects.requireNonNullElse(sanitized.foregroundHex, "#A9B7C6");
            sanitized.backgroundHex = Objects.requireNonNullElse(sanitized.backgroundHex, "#1E1F22");
            sanitized.pageSize = Math.clamp(sanitized.pageSize, BookPaginator.MIN_PAGE_SIZE, BookPaginator.MAX_PAGE_SIZE);
            sanitized.fontSize = Math.clamp(sanitized.fontSize, 9, 36);
            sanitized.inlayMaxLines = Math.clamp(sanitized.inlayMaxLines, 1, 8);
            sanitized.inlayMinCharsPerLine = Math.clamp(sanitized.inlayMinCharsPerLine, 8, 120);
            sanitized.inlayMaxCharsPerLine = Math.clamp(
                    sanitized.inlayMaxCharsPerLine,
                    sanitized.inlayMinCharsPerLine,
                    120
            );
            ArrayList<BookEntry> sanitizedBooks = new ArrayList<>();
            if (sanitized.books != null) {
                for (BookEntry raw : sanitized.books) {
                    if (raw == null) {
                        continue;
                    }
                    raw.id = Objects.requireNonNullElse(raw.id, "");
                    raw.title = Objects.requireNonNullElse(raw.title, "");
                    raw.sourcePath = Objects.requireNonNullElse(raw.sourcePath, "");
                    raw.fanqieBookId = Objects.requireNonNullElse(raw.fanqieBookId, "");
                    raw.fanqieChapterId = Objects.requireNonNullElse(raw.fanqieChapterId, "");
                    raw.pageIndex = Math.max(0, raw.pageIndex);
                    raw.inlayPageIndex = Math.max(0, raw.inlayPageIndex);
                    if (raw.chapterIndex < 0 || raw.textOffset < 0) {
                        raw.chapterIndex = -1;
                        raw.textOffset = -1;
                        if (raw.pageLines <= 0) {
                            // Only a page number was saved. Keep the layout it belongs to, because the settings
                            // may change before this book is opened and its position can be looked up.
                            raw.pageLines = sanitized.inlayMaxLines;
                            raw.pageMinChars = sanitized.inlayMinCharsPerLine;
                            raw.pageMaxChars = sanitized.inlayMaxCharsPerLine;
                        }
                    }
                    sanitizedBooks.add(raw);
                }
            }
            sanitized.books = sanitizedBooks;
            state = sanitized;
            onlineChapter = null;
            onlineRestoreRequested = false;
            localLoadInFlightId = null;
            localLoadFailedId = null;
            contentRevision++;
            activeBook = null;
            pages = List.of();
            loadError = null;
        }
    }

    public Book importBook(Path path) throws BookParseException {
        Book parsed = parserRegistry.parse(path);
        activate(parsed);
        return parsed;
    }

    public void activate(Book book) {
        synchronized (stateLock) {
            onlineChapter = null;
            onlineRestoreRequested = false;
            localLoadInFlightId = null;
            contentRevision++;
            BookEntry entry = findEntry(book.id());
            if (entry == null) {
                entry = new BookEntry();
                entry.id = book.id();
                entry.pageIndex = 0;
                entry.sharedPaginationMigrated = true;
                state.books.add(entry);
            }
            entry.title = book.title();
            entry.sourcePath = book.sourcePath().toString();
            entry.lastOpenedEpochMilli = System.currentTimeMillis();
            state.activeBookId = book.id();
            activeBook = book;
            initializeSharedPages(book, entry);
            trimLibraryLocked();
            loadError = null;
            markStateChangedLocked(true);
        }
        fireChanged();
    }

    public boolean activateById(String id) {
        String fanqieChapterId = null;
        LocalLoadTask asyncLocalTask = null;
        String syncSourcePath = null;
        String syncTitle = null;

        synchronized (stateLock) {
            BookEntry entry = findEntry(id);
            if (entry == null || entry.sourcePath == null || entry.sourcePath.isBlank()) {
                return false;
            }
            if (isFanqieEntry(entry)) {
                if (project == null || !FanqieInput.validId(entry.fanqieChapterId)) {
                    return false;
                }
                fanqieChapterId = entry.fanqieChapterId;
            } else if (shouldLoadLocalAsync()) {
                onlineChapter = null;
                onlineRestoreRequested = false;
                activeBook = null;
                pages = List.of();
                state.activeBookId = id;
                contentRevision++;
                markStateChangedLocked(false);
                asyncLocalTask = prepareLocalLoadLocked(entry);
            } else {
                syncSourcePath = entry.sourcePath;
                syncTitle = Objects.requireNonNullElse(entry.title, "未命名");
            }
        }

        if (fanqieChapterId != null) {
            FanqieReaderController.getInstance(project).openChapter(fanqieChapterId, RESTORE_PAGE);
            return true;
        }
        if (asyncLocalTask != null) {
            fireChanged();
            launchLocalLoad(asyncLocalTask);
            return true;
        }
        try {
            Book parsed = parserRegistry.parse(Path.of(syncSourcePath));
            activate(parsed);
            return true;
        } catch (Exception exception) {
            synchronized (stateLock) {
                loadError = "无法重新打开《" + syncTitle + "》：" + exception.getMessage();
            }
            fireChanged();
            return false;
        }
    }

    public long contentRevision() {
        synchronized (stateLock) {
            return contentRevision;
        }
    }

    public FanqieChapter fanqieChapter() {
        synchronized (stateLock) {
            return onlineChapter;
        }
    }

    public String savedFanqieChapter(String bookId) {
        synchronized (stateLock) {
            BookEntry entry = findEntry("fanqie:" + bookId);
            return entry == null || entry.fanqieChapterId == null ? "" : entry.fanqieChapterId;
        }
    }

    public void setOnlineMessage(String message) {
        synchronized (stateLock) {
            loadError = message;
        }
        fireChanged();
    }

    /** Only the currently requested chapter is held in memory. Page numbers are chapter-local. */
    public void activateFanqie(FanqieChapter chapter, int requestedPage) {
        String prefetchNextId;
        synchronized (stateLock) {
            String id = "fanqie:" + chapter.bookId();
            BookEntry entry = findEntry(id);
            if (entry == null) {
                entry = new BookEntry();
                entry.id = id;
                entry.sharedPaginationMigrated = true;
                state.books.add(entry);
            }
            boolean sameChapter = chapter.id().equals(entry.fanqieChapterId);
            entry.title = chapter.bookTitle();
            entry.sourcePath = "https://fanqienovel.com/page/" + chapter.bookId();
            entry.fanqieBookId = chapter.bookId();
            entry.fanqieChapterId = chapter.id();
            entry.lastOpenedEpochMilli = System.currentTimeMillis();
            onlineChapter = chapter;
            localLoadInFlightId = null;
            // This path is only an in-memory identifier; online entries never go through local parsers.
            activeBook = new Book(id, chapter.bookTitle(), Path.of("fanqie-" + chapter.bookId()),
                    List.of(new Chapter(chapter.title(), chapter.content())));
            state.activeBookId = id;
            pages = paginateShared(activeBook);
            if (requestedPage == RESTORE_PAGE && sameChapter) {
                restorePosition(activeBook, entry);
            } else {
                setSharedPageIndex(entry, requestedPage == LAST_PAGE ? pages.size() - 1 : requestedPage);
            }
            trimLibraryLocked();
            loadError = null;
            onlineRestoreRequested = true;
            contentRevision++;
            markStateChangedLocked(true);
            prefetchNextId = prefetchCandidateLocked(entry);
        }
        fireChanged();
        triggerPrefetch(prefetchNextId);
    }

    public void nextPage() {
        boolean changed = false;
        String navigateNextId = null;
        String prefetchNextId = null;
        PendingLoad pendingLoad;
        synchronized (stateLock) {
            pendingLoad = ensureActiveLoadedLocked();
            BookEntry entry = activeEntry();
            if (entry != null && entry.pageIndex < pages.size() - 1) {
                setSharedPageIndex(entry, entry.pageIndex + 1);
                markStateChangedLocked(false);
                changed = true;
                prefetchNextId = prefetchCandidateLocked(entry);
            } else if (onlineChapter != null && project != null) {
                navigateNextId = onlineChapter.nextId();
            }
        }
        dispatchPendingLoad(pendingLoad);
        if (changed) {
            fireChanged();
            triggerPrefetch(prefetchNextId);
        } else if (navigateNextId != null) {
            FanqieReaderController.getInstance(project).navigate(navigateNextId, 0);
        }
    }

    public void previousPage() {
        boolean changed = false;
        String navigatePreviousId = null;
        PendingLoad pendingLoad;
        synchronized (stateLock) {
            pendingLoad = ensureActiveLoadedLocked();
            BookEntry entry = activeEntry();
            if (entry != null && !pages.isEmpty() && entry.pageIndex > 0) {
                setSharedPageIndex(entry, entry.pageIndex - 1);
                markStateChangedLocked(false);
                changed = true;
            } else if (onlineChapter != null && project != null) {
                navigatePreviousId = onlineChapter.previousId();
            }
        }
        dispatchPendingLoad(pendingLoad);
        if (changed) {
            fireChanged();
        } else if (navigatePreviousId != null) {
            FanqieReaderController.getInstance(project).navigate(navigatePreviousId, LAST_PAGE);
        }
    }

    public boolean goToPage(int pageNumber) {
        boolean changed = false;
        boolean valid;
        String prefetchNextId = null;
        PendingLoad pendingLoad;
        synchronized (stateLock) {
            pendingLoad = ensureActiveLoadedLocked();
            BookEntry entry = activeEntry();
            if (entry == null || pageNumber < 1 || pageNumber > pages.size()) {
                valid = false;
            } else {
                valid = true;
                int pageIndex = pageNumber - 1;
                if (entry.pageIndex != pageIndex) {
                    setSharedPageIndex(entry, pageIndex);
                    markStateChangedLocked(false);
                    changed = true;
                    prefetchNextId = prefetchCandidateLocked(entry);
                }
            }
        }
        dispatchPendingLoad(pendingLoad);
        if (changed) {
            fireChanged();
            triggerPrefetch(prefetchNextId);
        }
        return valid;
    }

    public void nextInlayPage() {
        nextPage();
    }

    public void previousInlayPage() {
        previousPage();
    }

    public ReaderSnapshot snapshot() {
        ReaderSnapshot result;
        PendingLoad pendingLoad;
        synchronized (stateLock) {
            pendingLoad = ensureActiveLoadedLocked();
            if (activeBook == null || pages.isEmpty()) {
                result = ReaderSnapshot.empty(loadError, decoyMode);
            } else {
                BookEntry entry = activeEntry();
                int pageIndex = entry == null ? 0 : Math.clamp(entry.pageIndex, 0, pages.size() - 1);
                result = snapshotFrom(pages, pageIndex);
            }
        }
        dispatchPendingLoad(pendingLoad);
        return result;
    }

    public ReaderSnapshot inlaySnapshot() {
        return snapshot();
    }

    private ReaderSnapshot snapshotFrom(List<BookPage> sourcePages, int pageIndex) {
        BookPage page = sourcePages.get(pageIndex);
        double progress = ((pageIndex + 1) * 100.0) / sourcePages.size();
        return new ReaderSnapshot(
                true,
                decoyMode,
                activeBook.title(),
                page.chapterTitle(),
                page.content(),
                pageIndex + 1,
                sourcePages.size(),
                progress,
                loadError,
                onlineChapter == null ? null : onlineChapter.font()
        );
    }

    public List<LibraryItem> library() {
        synchronized (stateLock) {
            return state.books.stream()
                    .filter(item -> item.id != null && !item.id.isBlank() && item.sourcePath != null)
                    .sorted(Comparator.comparingLong((BookEntry item) -> item.lastOpenedEpochMilli).reversed())
                    .map(item -> new LibraryItem(item.id, Objects.requireNonNullElse(item.title, "未命名"), item.sourcePath, item.pageIndex))
                    .toList();
        }
    }

    public List<ChapterAnchor> chapters() {
        PendingLoad pendingLoad;
        List<ChapterAnchor> anchors;
        synchronized (stateLock) {
            pendingLoad = ensureActiveLoadedLocked();
            if (activeBook == null || pages.isEmpty() || onlineChapter != null) {
                anchors = List.of();
            } else {
                List<ChapterAnchor> result = new ArrayList<>();
                int lastChapter = -1;
                for (int i = 0; i < pages.size(); i++) {
                    BookPage page = pages.get(i);
                    if (page.chapterIndex() != lastChapter) {
                        lastChapter = page.chapterIndex();
                        result.add(new ChapterAnchor(page.chapterIndex(), page.chapterTitle(), i + 1));
                    }
                }
                anchors = List.copyOf(result);
            }
        }
        dispatchPendingLoad(pendingLoad);
        return anchors;
    }

    public boolean removeLibraryItem(String id) {
        boolean removed;
        synchronized (stateLock) {
            if (id == null || id.isBlank()) {
                return false;
            }
            removed = state.books.removeIf(item -> id.equals(item.id));
            if (removed) {
                if (id.equals(state.activeBookId)) {
                    state.activeBookId = "";
                    activeBook = null;
                    pages = List.of();
                    onlineChapter = null;
                    onlineRestoreRequested = false;
                    localLoadInFlightId = null;
                    loadError = null;
                    contentRevision++;
                }
                markStateChangedLocked(true);
            }
        }
        if (removed) {
            fireChanged();
        }
        return removed;
    }

    public ReaderAppearance appearance() {
        synchronized (stateLock) {
            return new ReaderAppearance(
                    state.followIdeTheme,
                    state.fontFamily,
                    state.fontSize,
                    state.foregroundHex,
                    state.backgroundHex,
                    state.bold,
                    state.italic,
                    state.inlayMaxLines,
                    state.inlayMinCharsPerLine,
                    state.inlayMaxCharsPerLine
            );
        }
    }

    public void applySettings(ReaderAppearance appearance) {
        PendingLoad pendingLoad;
        synchronized (stateLock) {
            pendingLoad = ensureActiveLoadedLocked();
            BookEntry entry = activeEntry();

            state.followIdeTheme = appearance.followIdeTheme();
            state.fontFamily = appearance.fontFamily();
            state.fontSize = appearance.fontSize();
            state.foregroundHex = appearance.foregroundHex();
            state.backgroundHex = appearance.backgroundHex();
            state.bold = appearance.bold();
            state.italic = appearance.italic();
            state.inlayMaxLines = appearance.inlayMaxLines();
            state.inlayMinCharsPerLine = appearance.inlayMinCharsPerLine();
            state.inlayMaxCharsPerLine = appearance.inlayMaxCharsPerLine();

            if (activeBook != null) {
                pages = paginateShared(activeBook);
                if (entry != null) {
                    restorePosition(activeBook, entry);
                }
            }
            markStateChangedLocked(true);
        }
        dispatchPendingLoad(pendingLoad);
        fireChanged();
    }

    public void toggleDecoyMode() {
        synchronized (stateLock) {
            decoyMode = !decoyMode;
        }
        fireChanged();
    }

    public boolean isDecoyMode() {
        synchronized (stateLock) {
            return decoyMode;
        }
    }

    public void addListener(ReaderListener listener) {
        listeners.addIfAbsent(listener);
    }

    public void removeListener(ReaderListener listener) {
        listeners.remove(listener);
    }

    @Override
    public void dispose() {
        synchronized (stateLock) {
            disposed = true;
            if (pendingSave != null) {
                pendingSave.cancel(false);
                pendingSave = null;
            }
        }
    }

    private @Nullable PendingLoad ensureActiveLoadedLocked() {
        if (activeBook != null || state.activeBookId == null || state.activeBookId.isBlank()) {
            return null;
        }
        BookEntry entry = activeEntry();
        if (entry == null || entry.sourcePath == null || entry.sourcePath.isBlank()) {
            return null;
        }
        if (isFanqieEntry(entry)) {
            if (!onlineRestoreRequested && project != null && FanqieInput.validId(entry.fanqieChapterId)) {
                onlineRestoreRequested = true;
                return new PendingLoad(new OnlineRestoreTask(entry.id, entry.fanqieChapterId), null);
            }
            return null;
        }
        if (entry.id.equals(localLoadFailedId)) {
            // Rendering takes a snapshot, so retrying here would turn one failure into an endless loop.
            // Reopening the book from the library starts a new attempt.
            return null;
        }
        if (shouldLoadLocalAsync()) {
            if (entry.id.equals(localLoadInFlightId)) {
                return null;
            }
            return new PendingLoad(null, prepareLocalLoadLocked(entry));
        }
        try {
            activeBook = parserRegistry.parse(Path.of(entry.sourcePath));
            initializeSharedPages(activeBook, entry);
            loadError = null;
            markStateChangedLocked(false);
        } catch (Exception exception) {
            localLoadFailedId = entry.id;
            loadError = "源文件不可用：" + exception.getMessage();
        }
        return null;
    }

    private LocalLoadTask prepareLocalLoadLocked(BookEntry entry) {
        localLoadInFlightId = entry.id;
        localLoadFailedId = null;
        String title = Objects.requireNonNullElse(entry.title, "未命名");
        loadError = "正在加载《" + title + "》…";
        return new LocalLoadTask(
                entry.id,
                title,
                entry.sourcePath,
                contentRevision,
                state.inlayMinCharsPerLine,
                state.inlayMaxCharsPerLine,
                state.inlayMaxLines
        );
    }

    private void dispatchPendingLoad(@Nullable PendingLoad pendingLoad) {
        if (pendingLoad == null || disposed) {
            return;
        }
        if (pendingLoad.onlineRestore() != null && project != null) {
            OnlineRestoreTask task = pendingLoad.onlineRestore();
            Application app = ApplicationManager.getApplication();
            if (app != null) {
                // Launch later: rendering a snapshot must never block the IDE with a network request.
                app.invokeLater(() -> {
                    boolean shouldOpen;
                    synchronized (stateLock) {
                        shouldOpen = !disposed && !project.isDisposed()
                                && activeBook == null
                                && task.entryId().equals(state.activeBookId);
                    }
                    if (shouldOpen) {
                        FanqieReaderController.getInstance(project).openChapter(task.chapterId(), RESTORE_PAGE);
                    }
                });
            }
        }
        if (pendingLoad.localLoad() != null) {
            launchLocalLoad(pendingLoad.localLoad());
        }
    }

    private void launchLocalLoad(LocalLoadTask task) {
        if (disposed || (project != null && project.isDisposed())) {
            return;
        }
        Executor executor = localLoadExecutor != null ? localLoadExecutor : AppExecutorUtil.getAppExecutorService();
        executor.execute(() -> {
            try {
                Book parsed = parserRegistry.parse(Path.of(task.sourcePath()));
                List<BookPage> prePaginated = InlayPaginator.paginate(
                        parsed,
                        task.minChars(),
                        task.maxChars(),
                        task.maxLines()
                );
                boolean updated = false;
                synchronized (stateLock) {
                    if (task.entryId().equals(localLoadInFlightId)) {
                        localLoadInFlightId = null;
                    }
                    if (!disposed
                            && (project == null || !project.isDisposed())
                            && contentRevision == task.revision()
                            && task.entryId().equals(state.activeBookId)) {
                        BookEntry entry = findEntry(task.entryId());
                        if (entry != null) {
                            activeBook = parsed;
                            boolean paginationUnchanged = state.inlayMinCharsPerLine == task.minChars()
                                    && state.inlayMaxCharsPerLine == task.maxChars()
                                    && state.inlayMaxLines == task.maxLines();
                            initializeSharedPages(parsed, entry, paginationUnchanged ? prePaginated : null);
                            loadError = null;
                            markStateChangedLocked(false);
                            updated = true;
                        }
                    }
                }
                if (updated) {
                    fireChanged();
                }
            } catch (Exception exception) {
                boolean updated = false;
                synchronized (stateLock) {
                    if (task.entryId().equals(localLoadInFlightId)) {
                        localLoadInFlightId = null;
                    }
                    if (!disposed
                            && (project == null || !project.isDisposed())
                            && contentRevision == task.revision()
                            && task.entryId().equals(state.activeBookId)) {
                        localLoadFailedId = task.entryId();
                        loadError = "源文件不可用：" + exception.getMessage();
                        updated = true;
                    }
                }
                if (updated) {
                    fireChanged();
                }
            }
        });
    }

    private boolean shouldLoadLocalAsync() {
        if (localLoadExecutor != null) {
            return true;
        }
        if (project == null) {
            return false;
        }
        Application app = ApplicationManager.getApplication();
        return app != null && app.isDispatchThread();
    }

    private static boolean isFanqieEntry(BookEntry entry) {
        return entry.fanqieBookId != null && !entry.fanqieBookId.isBlank();
    }

    private @Nullable BookEntry activeEntry() {
        return findEntry(state.activeBookId);
    }

    private @Nullable BookEntry findEntry(String id) {
        if (id == null || state.books == null) {
            return null;
        }
        return state.books.stream().filter(item -> id.equals(item.id)).findFirst().orElse(null);
    }

    private List<BookPage> paginateShared(Book book) {
        return InlayPaginator.paginate(
                book,
                state.inlayMinCharsPerLine,
                state.inlayMaxCharsPerLine,
                state.inlayMaxLines
        );
    }

    private void initializeSharedPages(Book book, BookEntry entry) {
        initializeSharedPages(book, entry, null);
    }

    private void initializeSharedPages(Book book, BookEntry entry, @Nullable List<BookPage> precomputed) {
        pages = precomputed != null ? precomputed : paginateShared(book);
        restorePosition(book, entry);
    }

    /** Shows the page that contains the saved text position. The position itself only moves when the reader does. */
    private void restorePosition(Book book, BookEntry entry) {
        if (entry.textOffset < 0) {
            recordPosition(entry, pageSavedByNumber(book, entry));
        }
        entry.sharedPaginationMigrated = true;
        showPage(entry, matchingPageIndex(pages, entry.chapterIndex, entry.textOffset));
    }

    /** Finds the page meant by an entry that was saved before text positions were recorded. */
    private BookPage pageSavedByNumber(Book book, BookEntry entry) {
        List<BookPage> source;
        int index;
        if (!entry.sharedPaginationMigrated && entry.inlayPageIndex == 0 && entry.pageIndex > 0) {
            // The oldest versions only persisted the large terminal page.
            source = BookPaginator.paginate(book, state.pageSize);
            index = entry.pageIndex;
        } else {
            // 0.1.6 and 0.1.7 persisted the small page in the inlay field, later versions in both.
            index = entry.sharedPaginationMigrated ? entry.pageIndex : entry.inlayPageIndex;
            boolean currentLayout = entry.pageLines <= 0
                    || entry.pageLines == state.inlayMaxLines
                    && entry.pageMinChars == state.inlayMinCharsPerLine
                    && entry.pageMaxChars == state.inlayMaxCharsPerLine;
            source = index == 0 || currentLayout
                    ? pages
                    : InlayPaginator.paginate(book, entry.pageMinChars, entry.pageMaxChars, entry.pageLines);
        }
        return source.get(Math.clamp(index, 0, source.size() - 1));
    }

    private static void recordPosition(BookEntry entry, BookPage page) {
        entry.chapterIndex = page.chapterIndex();
        entry.textOffset = page.startOffset();
        entry.pageLines = 0;
        entry.pageMinChars = 0;
        entry.pageMaxChars = 0;
    }

    private void setSharedPageIndex(BookEntry entry, int requestedIndex) {
        int index = Math.clamp(requestedIndex, 0, pages.size() - 1);
        recordPosition(entry, pages.get(index));
        showPage(entry, index);
    }

    private void showPage(BookEntry entry, int index) {
        if (entry.pageIndex != index) {
            contentRevision++;
            loadError = null;
        }
        entry.pageIndex = index;
        // Retained for backward-compatible XML state. Both fields now always represent the same shared page.
        entry.inlayPageIndex = index;
    }

    private static int matchingPageIndex(List<BookPage> candidates, int chapterIndex, int textOffset) {
        if (candidates.isEmpty()) {
            return 0;
        }
        int nearest = 0;
        for (int index = 0; index < candidates.size(); index++) {
            BookPage candidate = candidates.get(index);
            if (candidate.chapterIndex() < chapterIndex) {
                nearest = index;
                continue;
            }
            if (candidate.chapterIndex() > chapterIndex) {
                break;
            }
            if (candidate.startOffset() <= textOffset) {
                nearest = index;
            }
            if (candidate.endOffset() > textOffset) {
                return index;
            }
        }
        return nearest;
    }

    private @Nullable String prefetchCandidateLocked(BookEntry entry) {
        if (onlineChapter == null || project == null || pages.isEmpty()) {
            return null;
        }
        if (entry.pageIndex >= Math.max(0, pages.size() - 2) && FanqieInput.validId(onlineChapter.nextId())) {
            return onlineChapter.nextId();
        }
        return null;
    }

    private void triggerPrefetch(@Nullable String nextChapterId) {
        if (nextChapterId != null && project != null && !disposed && !project.isDisposed()) {
            FanqieReaderController.getInstance(project).prefetch(nextChapterId);
        }
    }

    private void trimLibraryLocked() {
        if (state.books.size() <= MAX_LIBRARY_ITEMS) {
            return;
        }
        List<BookEntry> candidates = state.books.stream()
                .filter(entry -> !Objects.equals(entry.id, state.activeBookId))
                .sorted(Comparator.comparingLong(entry -> entry.lastOpenedEpochMilli))
                .toList();
        int excess = state.books.size() - MAX_LIBRARY_ITEMS;
        for (int i = 0; i < excess && i < candidates.size(); i++) {
            state.books.remove(candidates.get(i));
        }
    }

    private void markStateChangedLocked(boolean immediateSave) {
        stateModificationCount.incrementAndGet();
        if (project == null || disposed || project.isDisposed()) {
            return;
        }
        if (pendingSave != null) {
            pendingSave.cancel(false);
            pendingSave = null;
        }
        if (immediateSave) {
            project.scheduleSave();
            return;
        }
        pendingSave = AppExecutorUtil.getAppScheduledExecutorService().schedule(() -> {
            synchronized (stateLock) {
                pendingSave = null;
                if (disposed || project.isDisposed()) {
                    return;
                }
            }
            project.scheduleSave();
        }, SAVE_DEBOUNCE_MILLIS, TimeUnit.MILLISECONDS);
    }

    private void fireChanged() {
        for (ReaderListener listener : listeners) {
            listener.readerChanged();
        }
    }

    private record OnlineRestoreTask(String entryId, String chapterId) {
    }

    private record LocalLoadTask(
            String entryId,
            String title,
            String sourcePath,
            long revision,
            int minChars,
            int maxChars,
            int maxLines
    ) {
    }

    private record PendingLoad(@Nullable OnlineRestoreTask onlineRestore, @Nullable LocalLoadTask localLoad) {
    }

    public static final class ReaderState {
        public ArrayList<BookEntry> books = new ArrayList<>();
        public String activeBookId = "";
        public int pageSize = 900;
        public boolean followIdeTheme = true;
        public String fontFamily = "JetBrains Mono";
        public int fontSize = 14;
        public String foregroundHex = "#A9B7C6";
        public String backgroundHex = "#1E1F22";
        public boolean bold;
        public boolean italic;
        public int inlayMaxLines = 3;
        public int inlayMinCharsPerLine = 28;
        public int inlayMaxCharsPerLine = 42;
    }

    public static final class BookEntry {
        public String id = "";
        public String title = "";
        public String sourcePath = "";
        public String fanqieBookId = "";
        public String fanqieChapterId = "";
        public int pageIndex;
        public int inlayPageIndex;
        /** Start of the page last navigated to. Unlike a page number it survives layout changes; -1 if unknown. */
        public int chapterIndex = -1;
        public int textOffset = -1;
        /** Layout behind {@link #pageIndex}, kept only while the text position is unknown. */
        public int pageLines;
        public int pageMinChars;
        public int pageMaxChars;
        public boolean sharedPaginationMigrated;
        public long lastOpenedEpochMilli;
    }
}
