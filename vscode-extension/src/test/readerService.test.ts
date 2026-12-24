import assert from 'node:assert/strict';
import { mkdtemp, rm, writeFile } from 'node:fs/promises';
import Module from 'node:module';
import { tmpdir } from 'node:os';
import path from 'node:path';
import test from 'node:test';
import type * as vscode from 'vscode';
import { paginate } from '../core/paginator';
import { parseBook } from '../core/parsers';

const STATE_KEY = 'guaReader.state.v2';
const settings = new Map<string, unknown>();

// ReaderService only needs events and configuration from the editor, so a small stand-in is enough.
const vscodeStub = {
  EventEmitter: class {
    private readonly listeners: Array<() => void> = [];
    readonly event = (listener: () => void): void => { this.listeners.push(listener); };
    fire(): void { this.listeners.forEach((listener) => listener()); }
    dispose(): void { this.listeners.length = 0; }
  },
  workspace: {
    getConfiguration: () => ({ get: (key: string, fallback: unknown) => settings.get(key) ?? fallback }),
  },
};
const loader = Module as unknown as { _load(request: string, ...rest: unknown[]): unknown };
const originalLoad = loader._load;
loader._load = function load(request: string, ...rest: unknown[]): unknown {
  return request === 'vscode' ? vscodeStub : originalLoad.call(this, request, ...rest);
};
const { ReaderService } = require('../readerService') as typeof import('../readerService');
loader._load = originalLoad;

test('keeps every book at its text when pagination changes', async (context) => {
  const directory = await temporaryDirectory(context);
  const first = await distinctBook(directory, 'first.txt');
  const second = await distinctBook(directory, 'second.txt');
  const service = new ReaderService(extensionContext(new Map()));

  await service.importBook(second);
  assert.equal(await service.goToPage(20), true);
  const secondText = service.snapshot().content[0];
  const firstId = (await service.importBook(first)).id;
  assert.equal(await service.goToPage(11), true);
  const firstText = service.snapshot().content[0];

  settings.set('linesPerPage', 7);
  await service.configurationChanged();
  assert.ok(service.snapshot().content.includes(firstText));
  await service.importBook(second);
  assert.ok(service.snapshot().content.includes(secondText), 'An inactive book must not drift');

  settings.set('linesPerPage', 3);
  await service.configurationChanged();
  assert.equal(service.snapshot().pageNumber, 20, 'Trying another setting must not move the position');
  await service.activateById(firstId);
  assert.equal(service.snapshot().pageNumber, 11);
  service.dispose();
});

test('keeps the text when pagination settings differ after a restart', async (context) => {
  const directory = await temporaryDirectory(context);
  const source = await distinctBook(directory, 'restart.txt');
  const storage = new Map<string, unknown>();
  const before = new ReaderService(extensionContext(storage));
  await before.importBook(source);
  await before.goToPage(20);
  const expected = before.snapshot().content[0];
  await before.flush();

  settings.set('linesPerPage', 7);
  const after = new ReaderService(extensionContext(storage));
  await after.initialize();

  assert.ok(after.snapshot().content.includes(expected));
});

test('converts page indexes saved before positions were recorded', async (context) => {
  const directory = await temporaryDirectory(context);
  const source = await distinctBook(directory, 'legacy.txt');
  const book = await parseBook(source);
  const oldLayout = { linesPerPage: 3, minimumCharactersPerLine: 28, maximumCharactersPerLine: 42 };
  const expected = paginate(book, oldLayout)[19].content[0];
  const storage = new Map<string, unknown>([[STATE_KEY, {
    activeBookId: '',
    books: [{ id: book.id, title: book.title, sourcePath: source, pageIndex: 19, lastOpenedEpochMilli: 1 }],
  }]]);
  await new ReaderService(extensionContext(storage)).initialize();

  // The settings change before the old book is opened for the first time.
  settings.set('linesPerPage', 7);
  const service = new ReaderService(extensionContext(storage));
  await service.initialize();
  assert.equal(await service.activateById(book.id), true);

  assert.ok(service.snapshot().content.includes(expected));
});

async function temporaryDirectory(context: test.TestContext): Promise<string> {
  const directory = await mkdtemp(path.join(tmpdir(), 'gua-reader-'));
  settings.clear();
  context.after(() => rm(directory, { recursive: true, force: true }));
  return directory;
}

/** Every character occurs once, so a single character identifies a place in the text. */
async function distinctBook(directory: string, name: string): Promise<string> {
  const text = Array.from({ length: 6_000 }, (_, index) => String.fromCharCode(0x4e00 + index)).join('');
  const source = path.join(directory, name);
  await writeFile(source, text, 'utf8');
  return source;
}

function extensionContext(storage: Map<string, unknown>): vscode.ExtensionContext {
  const memento = (values: Map<string, unknown>) => ({
    get: (key: string, fallback?: unknown) => values.get(key) ?? fallback,
    // Like the real store, keep a serialized copy instead of the live object.
    update: async (key: string, value: unknown) => { values.set(key, JSON.parse(JSON.stringify(value))); },
  });
  return {
    globalState: memento(storage),
    workspaceState: memento(new Map()),
  } as unknown as vscode.ExtensionContext;
}
