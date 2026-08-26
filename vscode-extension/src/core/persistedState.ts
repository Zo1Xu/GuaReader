export interface StoredBook {
  readonly id: string;
  readonly title: string;
  readonly sourcePath: string;
  readonly pageIndex: number;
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
      lastOpenedEpochMilli: typeof entry.lastOpenedEpochMilli === 'number' && Number.isFinite(entry.lastOpenedEpochMilli)
        ? entry.lastOpenedEpochMilli
        : 0,
    }));
  return {
    activeBookId: typeof value.activeBookId === 'string' ? value.activeBookId : '',
    books,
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

function activeBookTimestamp(state: PersistedState): number {
  return state.books.find((book) => book.id === state.activeBookId)?.lastOpenedEpochMilli ?? -1;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null;
}
