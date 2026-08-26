package com.zzo1.guareader.service;

import com.intellij.openapi.components.PersistentStateComponentWithModificationTracker;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.project.Project;
import com.intellij.util.xmlb.XmlSerializerUtil;
import com.zzo1.guareader.model.Book;
import com.zzo1.guareader.model.BookPage;
import com.zzo1.guareader.model.BookPaginator;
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
import java.util.concurrent.atomic.AtomicLong;

@Service(Service.Level.PROJECT)
@State(name = "GuaReaderProjectState", storages = @Storage(StoragePathMacros.WORKSPACE_FILE))
public final class ReaderProjectService implements PersistentStateComponentWithModificationTracker<ReaderProjectService.ReaderState> {
    private final Project project;
    private final BookParserRegistry parserRegistry = new BookParserRegistry();
    private final CopyOnWriteArrayList<ReaderListener> listeners = new CopyOnWriteArrayList<>();
    private final AtomicLong stateModificationCount = new AtomicLong();

    private ReaderState state = new ReaderState();
    private Book activeBook;
    private List<BookPage> pages = List.of();
    private String loadError;
    private boolean decoyMode;

    public ReaderProjectService(Project project) {
        this.project = project;
    }

    public static ReaderProjectService getInstance(Project project) {
        return project.getService(ReaderProjectService.class);
    }

    @Override
    public @NotNull ReaderState getState() {
        return state;
    }

    @Override
    public long getStateModificationCount() {
        return stateModificationCount.get();
    }

    @Override
    public void loadState(@NotNull ReaderState loaded) {
        ReaderState sanitized = new ReaderState();
        XmlSerializerUtil.copyBean(loaded, sanitized);
        sanitized.pageSize = Math.clamp(sanitized.pageSize, BookPaginator.MIN_PAGE_SIZE, BookPaginator.MAX_PAGE_SIZE);
        sanitized.fontSize = Math.clamp(sanitized.fontSize, 9, 36);
        sanitized.inlayMaxLines = Math.clamp(sanitized.inlayMaxLines, 1, 8);
        sanitized.inlayMinCharsPerLine = Math.clamp(sanitized.inlayMinCharsPerLine, 8, 120);
        sanitized.inlayMaxCharsPerLine = Math.clamp(
                sanitized.inlayMaxCharsPerLine,
                sanitized.inlayMinCharsPerLine,
                120
        );
        if (sanitized.books == null) {
            sanitized.books = new ArrayList<>();
        }
        state = sanitized;
        activeBook = null;
        pages = List.of();
        loadError = null;
    }

    public synchronized Book importBook(Path path) throws BookParseException {
        Book parsed = parserRegistry.parse(path);
        activate(parsed);
        return parsed;
    }

    public synchronized void activate(Book book) {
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
        loadError = null;
        markStateChanged();
        fireChanged();
    }

    public synchronized boolean activateById(String id) {
        BookEntry entry = findEntry(id);
        if (entry == null || entry.sourcePath == null || entry.sourcePath.isBlank()) {
            return false;
        }
        try {
            Book parsed = parserRegistry.parse(Path.of(entry.sourcePath));
            state.activeBookId = id;
            activate(parsed);
            return true;
        } catch (Exception exception) {
            loadError = "无法重新打开《" + Objects.requireNonNullElse(entry.title, "未命名") + "》：" + exception.getMessage();
            fireChanged();
            return false;
        }
    }

    public synchronized void nextPage() {
        ensureActiveLoaded();
        BookEntry entry = activeEntry();
        if (entry != null && entry.pageIndex < pages.size() - 1) {
            setSharedPageIndex(entry, entry.pageIndex + 1);
            markStateChanged();
            fireChanged();
        }
    }

    public synchronized void previousPage() {
        ensureActiveLoaded();
        BookEntry entry = activeEntry();
        if (entry != null && entry.pageIndex > 0) {
            setSharedPageIndex(entry, entry.pageIndex - 1);
            markStateChanged();
            fireChanged();
        }
    }

    public synchronized boolean goToPage(int pageNumber) {
        ensureActiveLoaded();
        BookEntry entry = activeEntry();
        if (entry == null || pageNumber < 1 || pageNumber > pages.size()) {
            return false;
        }
        int pageIndex = pageNumber - 1;
        if (entry.pageIndex != pageIndex) {
            setSharedPageIndex(entry, pageIndex);
            markStateChanged();
            fireChanged();
        }
        return true;
    }

    public synchronized void nextInlayPage() {
        nextPage();
    }

    public synchronized void previousInlayPage() {
        previousPage();
    }

    public synchronized ReaderSnapshot snapshot() {
        ensureActiveLoaded();
        if (activeBook == null || pages.isEmpty()) {
            return ReaderSnapshot.empty(loadError, decoyMode);
        }

        BookEntry entry = activeEntry();
        int pageIndex = entry == null ? 0 : Math.clamp(entry.pageIndex, 0, pages.size() - 1);
        return snapshotFrom(pages, pageIndex);
    }

    public synchronized ReaderSnapshot inlaySnapshot() {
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
                loadError
        );
    }

    public synchronized List<LibraryItem> library() {
        return state.books.stream()
                .filter(item -> item.id != null && item.sourcePath != null)
                .sorted(Comparator.comparingLong((BookEntry item) -> item.lastOpenedEpochMilli).reversed())
                .map(item -> new LibraryItem(item.id, Objects.requireNonNullElse(item.title, "未命名"), item.sourcePath, item.pageIndex))
                .toList();
    }

    public synchronized ReaderAppearance appearance() {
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

    public synchronized void applySettings(ReaderAppearance appearance) {
        ensureActiveLoaded();
        BookEntry entry = activeEntry();
        BookPage currentPage = entry == null || pages.isEmpty()
                ? null
                : pages.get(Math.clamp(entry.pageIndex, 0, pages.size() - 1));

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
                int newIndex = currentPage == null ? 0 : matchingPageIndex(pages, currentPage);
                setSharedPageIndex(entry, newIndex);
            }
        }
        markStateChanged();
        fireChanged();
    }

    public synchronized void toggleDecoyMode() {
        decoyMode = !decoyMode;
        fireChanged();
    }

    public synchronized boolean isDecoyMode() {
        return decoyMode;
    }

    public void addListener(ReaderListener listener) {
        listeners.addIfAbsent(listener);
    }

    public void removeListener(ReaderListener listener) {
        listeners.remove(listener);
    }

    private void ensureActiveLoaded() {
        if (activeBook != null || state.activeBookId == null || state.activeBookId.isBlank()) {
            return;
        }
        BookEntry entry = activeEntry();
        if (entry == null || entry.sourcePath == null || entry.sourcePath.isBlank()) {
            return;
        }
        try {
            activeBook = parserRegistry.parse(Path.of(entry.sourcePath));
            initializeSharedPages(activeBook, entry);
            loadError = null;
            markStateChanged();
        } catch (Exception exception) {
            loadError = "源文件不可用：" + exception.getMessage();
        }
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
        pages = paginateShared(book);
        int sharedIndex;
        if (entry.sharedPaginationMigrated) {
            sharedIndex = Math.clamp(entry.pageIndex, 0, pages.size() - 1);
        } else if (entry.inlayPageIndex > 0) {
            // 0.1.6 and 0.1.7 already persisted an exact index into this small-page paginator.
            sharedIndex = Math.clamp(entry.inlayPageIndex, 0, pages.size() - 1);
        } else if (entry.pageIndex > 0) {
            // Older versions only persisted the large terminal page. Map it once by source offset.
            List<BookPage> legacyPages = BookPaginator.paginate(book, state.pageSize);
            BookPage legacyPage = legacyPages.get(Math.clamp(entry.pageIndex, 0, legacyPages.size() - 1));
            sharedIndex = matchingPageIndex(pages, legacyPage);
        } else {
            sharedIndex = 0;
        }
        entry.sharedPaginationMigrated = true;
        setSharedPageIndex(entry, sharedIndex);
    }

    private void setSharedPageIndex(BookEntry entry, int requestedIndex) {
        int index = pages.isEmpty() ? 0 : Math.clamp(requestedIndex, 0, pages.size() - 1);
        entry.pageIndex = index;
        // Retained for backward-compatible XML state. Both fields now always represent the same shared page.
        entry.inlayPageIndex = index;
    }

    private static int matchingPageIndex(List<BookPage> candidates, BookPage target) {
        if (candidates.isEmpty()) {
            return 0;
        }
        int nearest = 0;
        for (int index = 0; index < candidates.size(); index++) {
            BookPage candidate = candidates.get(index);
            if (candidate.chapterIndex() < target.chapterIndex()) {
                nearest = index;
                continue;
            }
            if (candidate.chapterIndex() > target.chapterIndex()) {
                break;
            }
            if (candidate.startOffset() <= target.startOffset()) {
                nearest = index;
            }
            if (candidate.endOffset() > target.startOffset()) {
                return index;
            }
        }
        return nearest;
    }

    private void markStateChanged() {
        stateModificationCount.incrementAndGet();
        if (project != null && !project.isDisposed()) {
            project.scheduleSave();
        }
    }

    private void fireChanged() {
        for (ReaderListener listener : listeners) {
            listener.readerChanged();
        }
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
        public int pageIndex;
        public int inlayPageIndex;
        public boolean sharedPaginationMigrated;
        public long lastOpenedEpochMilli;
    }
}
