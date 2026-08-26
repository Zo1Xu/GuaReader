import assert from 'node:assert/strict';
import test from 'node:test';
import { mergePersistedStates, sanitizePersistedState } from '../core/persistedState';

test('sanitizes malformed persisted page indexes', () => {
  const state = sanitizePersistedState({
    activeBookId: 'book',
    books: [{ id: 'book', sourcePath: 'book.txt', pageIndex: -7, lastOpenedEpochMilli: 12 }],
  });

  assert.equal(state.books[0].pageIndex, 0);
  assert.equal(state.books[0].title, '未命名');
});

test('migrates workspace progress when no global state exists', () => {
  const state = mergePersistedStates(undefined, {
    activeBookId: 'legacy',
    books: [{
      id: 'legacy',
      title: '旧工作区书籍',
      sourcePath: 'legacy.txt',
      pageIndex: 42,
      lastOpenedEpochMilli: 100,
    }],
  });

  assert.equal(state.activeBookId, 'legacy');
  assert.equal(state.books[0].pageIndex, 42);
});

test('keeps newer global progress while importing unique legacy books', () => {
  const state = mergePersistedStates({
    activeBookId: 'shared',
    books: [{
      id: 'shared',
      title: '当前书籍',
      sourcePath: 'shared.txt',
      pageIndex: 80,
      lastOpenedEpochMilli: 200,
    }],
  }, {
    activeBookId: 'legacy-only',
    books: [
      {
        id: 'shared',
        title: '旧进度',
        sourcePath: 'shared.txt',
        pageIndex: 20,
        lastOpenedEpochMilli: 100,
      },
      {
        id: 'legacy-only',
        title: '另一工作区书籍',
        sourcePath: 'legacy-only.txt',
        pageIndex: 9,
        lastOpenedEpochMilli: 150,
      },
    ],
  });

  assert.equal(state.activeBookId, 'shared');
  assert.equal(state.books.find((book) => book.id === 'shared')?.pageIndex, 80);
  assert.equal(state.books.find((book) => book.id === 'legacy-only')?.pageIndex, 9);
});
