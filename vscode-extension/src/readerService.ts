import * as vscode from 'vscode';
import { Book, BookPage, PaginationOptions, TextPosition, clamp } from './core/model';
import { paginate, matchingPageIndex } from './core/paginator';
import { parseBook } from './core/parsers';
import {
  mergePersistedStates,
  PersistedState,
  rememberPageLayout,
  StoredBook,
} from './core/persistedState';

const GLOBAL_STATE_KEY = 'guaReader.state.v2';
const LEGACY_WORKSPACE_STATE_KEY = 'guaReader.state.v1';
const WORKSPACE_MIGRATION_KEY = 'guaReader.state.v2.migrated';
const PERSIST_DEBOUNCE_MS = 500;

export type { StoredBook } from './core/persistedState';

export interface ReaderAppearance {
  readonly followTheme: boolean;
  readonly fontFamily: string;
  readonly fontSize: number;
  readonly foreground: string;
  readonly background: string;
  readonly bold: boolean;
  readonly italic: boolean;
  readonly linesPerPage: number;
  readonly minimumCharactersPerLine: number;
  readonly maximumCharactersPerLine: number;
}

export interface ReaderSnapshot {
  readonly hasBook: boolean;
  readonly decoyMode: boolean;
  readonly bookTitle: string;
  readonly chapterTitle: string;
  readonly content: string;
  readonly pageNumber: number;
  readonly pageCount: number;
  readonly progress: number;
  readonly errorMessage?: string;
}

export class ReaderService implements vscode.Disposable {
  private readonly changedEmitter = new vscode.EventEmitter<void>();
  readonly onDidChange = this.changedEmitter.event;

  private state: PersistedState;
  private activeBook: Book | undefined;
  private pages: readonly BookPage[] = [];
  private loadError: string | undefined;
  private decoyMode = false;
  private needsWorkspaceMigration: boolean;
  private persistTimer: ReturnType<typeof setTimeout> | undefined;
  private dirty = false;
  private persistChain: Promise<void> = Promise.resolve();

  constructor(private readonly context: vscode.ExtensionContext) {
    const globalState = context.globalState.get<unknown>(GLOBAL_STATE_KEY);
    this.needsWorkspaceMigration = !context.workspaceState.get<boolean>(WORKSPACE_MIGRATION_KEY, false);
    const legacyState = this.needsWorkspaceMigration
      ? context.workspaceState.get<unknown>(LEGACY_WORKSPACE_STATE_KEY)
      : undefined;
    const merged = mergePersistedStates(globalState, legacyState);
    this.state = rememberPageLayout(merged, this.paginationOptions());
    this.dirty = this.state !== merged;
  }

  async initialize(): Promise<void> {
    if (this.needsWorkspaceMigration) {
      this.dirty = true;
      await this.flush();
      await this.context.workspaceState.update(WORKSPACE_MIGRATION_KEY, true);
      this.needsWorkspaceMigration = false;
    }
    await this.ensureActiveLoaded();
    await this.flush();
  }

  async importBook(sourcePath: string): Promise<Book> {
    const parsed = await parseBook(sourcePath);
    await this.activateParsedBook(parsed);
    return parsed;
  }

  async activateById(id: string): Promise<boolean> {
    const entry = this.state.books.find((candidate) => candidate.id === id);
    if (!entry) {
      return false;
    }
    try {
      const parsed = await parseBook(entry.sourcePath);
      await this.activateParsedBook(parsed);
      return true;
    } catch (error) {
      this.loadError = `无法重新打开《${entry.title || '未命名'}》：${errorMessage(error)}`;
      this.changedEmitter.fire();
      return false;
    }
  }

  async nextPage(): Promise<boolean> {
    const entry = this.activeEntry();
    if (!entry || entry.pageIndex >= this.pages.length - 1) {
      return false;
    }
    this.moveToPage(entry, entry.pageIndex + 1);
    this.fireAndSchedulePersist();
    return true;
  }

  async previousPage(): Promise<boolean> {
    const entry = this.activeEntry();
    if (!entry || entry.pageIndex <= 0) {
      return false;
    }
    this.moveToPage(entry, entry.pageIndex - 1);
    this.fireAndSchedulePersist();
    return true;
  }

  async goToPage(pageNumber: number): Promise<boolean> {
    const entry = this.activeEntry();
    if (!entry || !Number.isInteger(pageNumber) || pageNumber < 1 || pageNumber > this.pages.length) {
      return false;
    }
    const pageIndex = pageNumber - 1;
    if (entry.pageIndex !== pageIndex) {
      this.moveToPage(entry, pageIndex);
      this.fireAndSchedulePersist();
    }
    return true;
  }

  async configurationChanged(): Promise<void> {
    if (this.activeBook) {
      const entry = this.activeEntry();
      if (entry) {
        this.showBook(this.activeBook, entry);
        await this.flush();
      }
    }
    this.changedEmitter.fire();
  }

  toggleDecoyMode(): boolean {
    this.decoyMode = !this.decoyMode;
    this.changedEmitter.fire();
    return this.decoyMode;
  }

  snapshot(): ReaderSnapshot {
    if (!this.activeBook || this.pages.length === 0) {
      return {
        hasBook: false,
        decoyMode: this.decoyMode,
        bookTitle: '尚未导入电子书',
        chapterTitle: '',
        content: '点击 Open 导入 TXT 或 EPUB',
        pageNumber: 0,
        pageCount: 0,
        progress: 0,
        errorMessage: this.loadError,
      };
    }
    const entry = this.activeEntry();
    const pageIndex = clamp(entry?.pageIndex ?? 0, 0, this.pages.length - 1);
    const page = this.pages[pageIndex];
    return {
      hasBook: true,
      decoyMode: this.decoyMode,
      bookTitle: this.activeBook.title,
      chapterTitle: page.chapterTitle,
      content: page.content,
      pageNumber: pageIndex + 1,
      pageCount: this.pages.length,
      progress: ((pageIndex + 1) * 100) / this.pages.length,
      errorMessage: this.loadError,
    };
  }

  library(): readonly StoredBook[] {
    return [...this.state.books].sort((left, right) => right.lastOpenedEpochMilli - left.lastOpenedEpochMilli);
  }

  appearance(): ReaderAppearance {
    const configuration = vscode.workspace.getConfiguration('guaReader');
    const minimum = clamp(Math.trunc(configuration.get<number>('minimumCharactersPerLine', 28)), 8, 120);
    const maximum = clamp(Math.trunc(configuration.get<number>('maximumCharactersPerLine', 42)), minimum, 120);
    return {
      followTheme: configuration.get<boolean>('followTheme', true),
      fontFamily: configuration.get<string>('fontFamily', 'JetBrains Mono').trim() || 'JetBrains Mono',
      fontSize: clamp(Math.trunc(configuration.get<number>('fontSize', 14)), 9, 36),
      foreground: normalizeColor(configuration.get<string>('foreground', '#A9B7C6'), '#A9B7C6'),
      background: normalizeColor(configuration.get<string>('background', '#1E1F22'), '#1E1F22'),
      bold: configuration.get<boolean>('bold', false),
      italic: configuration.get<boolean>('italic', false),
      linesPerPage: clamp(Math.trunc(configuration.get<number>('linesPerPage', 3)), 1, 8),
      minimumCharactersPerLine: minimum,
      maximumCharactersPerLine: maximum,
    };
  }

  async flush(): Promise<void> {
    if (this.persistTimer !== undefined) {
      clearTimeout(this.persistTimer);
      this.persistTimer = undefined;
    }
    if (this.dirty) {
      this.dirty = false;
      const snapshot = this.state;
      this.persistChain = this.persistChain.then(
        () => Promise.resolve(this.context.globalState.update(GLOBAL_STATE_KEY, snapshot)),
        () => Promise.resolve(this.context.globalState.update(GLOBAL_STATE_KEY, snapshot)),
      );
    }
    await this.persistChain;
  }

  dispose(): void {
    void this.flush();
    this.changedEmitter.dispose();
  }

  private async activateParsedBook(book: Book): Promise<void> {
    const previous = this.state.books.find((candidate) => candidate.id === book.id);
    const entry: StoredBook = {
      id: book.id,
      title: book.title,
      sourcePath: book.sourcePath,
      pageIndex: previous?.pageIndex ?? 0,
      position: previous?.position,
      pageLayout: previous?.pageLayout,
      lastOpenedEpochMilli: Date.now(),
    };
    const books = this.state.books.filter((candidate) => candidate.id !== book.id);
    books.push(entry);
    this.state = { activeBookId: book.id, books };
    this.showBook(book, entry);
    this.loadError = undefined;
    await this.persistAndFire();
  }

  private async ensureActiveLoaded(): Promise<void> {
    if (!this.state.activeBookId) {
      return;
    }
    const entry = this.activeEntry();
    if (!entry) {
      return;
    }
    try {
      this.showBook(await parseBook(entry.sourcePath), entry);
      this.loadError = undefined;
    } catch (error) {
      this.activeBook = undefined;
      this.pages = [];
      this.loadError = `源文件不可用：${errorMessage(error)}`;
    }
  }

  private paginationOptions(): PaginationOptions {
    const appearance = this.appearance();
    return {
      minimumCharactersPerLine: appearance.minimumCharactersPerLine,
      maximumCharactersPerLine: appearance.maximumCharactersPerLine,
      linesPerPage: appearance.linesPerPage,
    };
  }

  private activeEntry(): StoredBook | undefined {
    return this.state.books.find((candidate) => candidate.id === this.state.activeBookId);
  }

  /** Shows the page that contains the saved text position. The position itself only moves when the reader does. */
  private showBook(book: Book, entry: StoredBook): void {
    const layout = this.paginationOptions();
    this.activeBook = book;
    this.pages = paginate(book, layout);
    const { pageLayout, ...stored } = entry;
    const position = entry.position ?? this.positionSavedByNumber(book, entry.pageIndex, pageLayout ?? layout);
    const pageIndex = matchingPageIndex(this.pages, position);
    if (entry.position !== position || entry.pageIndex !== pageIndex) {
      this.replaceEntry({ ...stored, position, pageIndex });
      this.dirty = true;
    }
  }

  /** Finds the text behind a page number that was saved before positions were recorded. */
  private positionSavedByNumber(book: Book, pageIndex: number, layout: PaginationOptions): TextPosition {
    const pages = pageIndex === 0 ? this.pages : paginate(book, layout);
    return startOf(pages[clamp(pageIndex, 0, pages.length - 1)]);
  }

  private moveToPage(entry: StoredBook, pageIndex: number): void {
    this.replaceEntry({
      ...entry,
      pageIndex,
      position: startOf(this.pages[pageIndex]),
      lastOpenedEpochMilli: Date.now(),
    });
  }

  private replaceEntry(updated: StoredBook): void {
    this.state = {
      ...this.state,
      books: this.state.books.map((entry) => entry.id === updated.id ? updated : entry),
    };
  }

  private fireAndSchedulePersist(): void {
    this.dirty = true;
    this.changedEmitter.fire();
    if (this.persistTimer !== undefined) {
      clearTimeout(this.persistTimer);
    }
    this.persistTimer = setTimeout(() => {
      this.persistTimer = undefined;
      void this.flush();
    }, PERSIST_DEBOUNCE_MS);
  }

  private async persistAndFire(): Promise<void> {
    this.dirty = true;
    this.changedEmitter.fire();
    await this.flush();
  }
}

function startOf(page: BookPage): TextPosition {
  return { chapterIndex: page.chapterIndex, startOffset: page.startOffset };
}

function normalizeColor(value: string, fallback: string): string {
  const candidate = value.trim().toUpperCase();
  return /^#[0-9A-F]{6}$/.test(candidate) ? candidate : fallback;
}

function errorMessage(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}
