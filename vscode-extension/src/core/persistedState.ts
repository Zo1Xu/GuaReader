import { PaginationOptions, TextPosition } from './model';

export interface StoredBook {
  readonly id: string;
  readonly title: string;
  readonly sourcePath: string;
  readonly pageIndex: number;
  /** Start of the page last navigated to; missing in state written before positions were recorded. */
  readonly position?: TextPosition;
  /** Layout behind `pageIndex`, kept only while `position` is missing. */
  readonly pageLayout?: PaginationOptions;
  readonly lastOpenedEpochMilli: number;
}

export interface PersistedState {
  readonly activeBookId: string;
  readonly books: readonly StoredBook[];
}

export function sanitizePersistedState(value: unknown): PersistedState {
  if (!isRecord(value) || !Array.isArray(value.books)) {
    return { activeBookId: '', books: [] };
  }
  const books = value.books
    .filter((entry): entry is Record<string, unknown> => isRecord(entry)
      && typeof entry.id === 'string'
      && typeof entry.sourcePath === 'string')
    .map((entry) => ({
      id: entry.id as string,
      title: typeof entry.title === 'string' && entry.title.trim() ? entry.title : '未命名',
      sourcePath: entry.sourcePath as string,
      pageIndex: typeof entry.pageIndex === 'number' && Number.isFinite(entry.pageIndex)
        ? Math.max(0, Math.trunc(entry.pageIndex))
        : 0,
      ...sanitizePosition(entry),
      lastOpenedEpochMilli: typeof entry.lastOpenedEpochMilli === 'number' && Number.isFinite(entry.lastOpenedEpochMilli)
        ? entry.lastOpenedEpochMilli
        : 0,
    }));
  return {
    activeBookId: typeof value.activeBookId === 'string' ? value.activeBookId : '',
    books,
  };
}

/**
 * Notes the layout for books that only have a page number. The settings may change before such a book
 * is opened, and its page number could no longer be turned into a text position.
 */
export function rememberPageLayout(state: PersistedState, layout: PaginationOptions): PersistedState {
  if (state.books.every((book) => book.position || book.pageLayout)) {
    return state;
  }
  return {
    ...state,
    books: state.books.map((book) => book.position || book.pageLayout ? book : { ...book, pageLayout: layout }),
  };
}

/** Merges one workspace's 0.2.x state into the profile-wide 0.3.x state. */
export function mergePersistedStates(primaryValue: unknown, legacyValue: unknown): PersistedState {
  const primary = sanitizePersistedState(primaryValue);
  const legacy = sanitizePersistedState(legacyValue);
  const booksById = new Map<string, StoredBook>();
  for (const book of legacy.books) {
    booksById.set(book.id, book);
  }
  for (const book of primary.books) {
    const existing = booksById.get(book.id);
    if (!existing || book.lastOpenedEpochMilli >= existing.lastOpenedEpochMilli) {
      booksById.set(book.id, book);
    }
  }

  const books = [...booksById.values()];
  const primaryOpened = activeBookTimestamp(primary);
  const legacyOpened = activeBookTimestamp(legacy);
  let activeBookId = legacyOpened > primaryOpened ? legacy.activeBookId : primary.activeBookId;
  if (!booksById.has(activeBookId)) {
    activeBookId = books.reduce(
      (latestId, book) => book.lastOpenedEpochMilli > (booksById.get(latestId)?.lastOpenedEpochMilli ?? -1)
        ? book.id
        : latestId,
      '',
    );
  }
  return { activeBookId, books };
}

function sanitizePosition(entry: Record<string, unknown>): Pick<StoredBook, 'position' | 'pageLayout'> {
  const { position, pageLayout } = entry;
  if (isRecord(position) && isIndex(position.chapterIndex) && isIndex(position.startOffset)) {
    return { position: { chapterIndex: position.chapterIndex, startOffset: position.startOffset } };
  }
  if (isRecord(pageLayout)
    && isIndex(pageLayout.minimumCharactersPerLine)
    && isIndex(pageLayout.maximumCharactersPerLine)
    && isIndex(pageLayout.linesPerPage)) {
    return {
      pageLayout: {
        minimumCharactersPerLine: pageLayout.minimumCharactersPerLine,
        maximumCharactersPerLine: pageLayout.maximumCharactersPerLine,
        linesPerPage: pageLayout.linesPerPage,
      },
    };
  }
  return {};
}

function isIndex(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0;
}

function activeBookTimestamp(state: PersistedState): number {
  return state.books.find((book) => book.id === state.activeBookId)?.lastOpenedEpochMilli ?? -1;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}
