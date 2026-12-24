import * as vscode from 'vscode';
import { InlineReader } from './inlineReader';
import { ReaderService } from './readerService';
import { ReaderViewProvider } from './readerViewProvider';

let activeInlineReader: InlineReader | undefined;
let activeReaderService: ReaderService | undefined;

export async function activate(context: vscode.ExtensionContext): Promise<void> {
  const service = new ReaderService(context);
  await service.initialize();
  const extensionVersion = typeof context.extension.packageJSON?.version === 'string'
    ? context.extension.packageJSON.version
    : '0.3.0';
  const viewProvider = new ReaderViewProvider(service, extensionVersion);
  const inlineReader = new InlineReader(service, context.globalState);
  activeInlineReader = inlineReader;
  activeReaderService = service;

  context.subscriptions.push(
    service,
    viewProvider,
    inlineReader,
    vscode.window.registerWebviewViewProvider(ReaderViewProvider.viewType, viewProvider, {
      webviewOptions: { retainContextWhenHidden: true },
    }),
    vscode.languages.registerCodeLensProvider({ language: '*' }, inlineReader),
    vscode.languages.registerInlayHintsProvider({ language: '*' }, inlineReader),
    command('guaReader.importBook', async () => {
      const selected = await vscode.window.showOpenDialog({
        canSelectFiles: true,
        canSelectFolders: false,
        canSelectMany: false,
        filters: { 'E-books': ['txt', 'epub'] },
        title: '导入 TXT 或 EPUB 电子书',
      });
      if (!selected?.[0]) {
        return;
      }
      const book = await service.importBook(selected[0].fsPath);
      await vscode.window.showInformationMessage(`已打开《${book.title}》`);
      await showReader();
    }),
    command('guaReader.openLibrary', async () => {
      const books = service.library();
      if (books.length === 0) {
        await vscode.window.showInformationMessage('最近阅读列表为空，请先导入 TXT 或 EPUB。');
        return;
      }
      const picked = await vscode.window.showQuickPick(
        books.map((book) => ({ label: book.title, description: book.sourcePath, id: book.id })),
        { placeHolder: '选择一本最近阅读的电子书', matchOnDescription: true },
      );
      if (picked && await service.activateById(picked.id)) {
        await showReader();
      }
    }),
    command('guaReader.previousPage', () => service.previousPage()),
    command('guaReader.nextPage', () => service.nextPage()),
    command('guaReader.goToPage', (requestedPage) => goToPage(service, requestedPage)),
    command('guaReader.toggleInline', () => inlineReader.toggleAtActiveEditor()),
    command('guaReader.chooseInlineMode', () => inlineReader.chooseAtActiveEditor()),
    command('guaReader.closeInline', () => inlineReader.close()),
    command('guaReader.showReader', showReader),
    command('guaReader.openEditorView', () => viewProvider.openEditorView()),
    command('guaReader.toggleDecoy', () => service.toggleDecoyMode()),
    command('guaReader.openSettings', () => vscode.commands.executeCommand(
      'workbench.action.openSettings',
      '@ext:zzo1.gua-reader-vscode',
    )),
    vscode.workspace.onDidChangeConfiguration((event) => {
      if (event.affectsConfiguration('guaReader')) {
        void service.configurationChanged();
      }
    }),
  );
}

export async function deactivate(): Promise<void> {
  const inlineReader = activeInlineReader;
  const service = activeReaderService;
  activeInlineReader = undefined;
  activeReaderService = undefined;
  await inlineReader?.shutdown();
  await service?.flush();
}

function command(commandId: string, callback: (...args: unknown[]) => unknown): vscode.Disposable {
  return vscode.commands.registerCommand(commandId, async (...args: unknown[]) => {
    try {
      return await callback(...args);
    } catch (error) {
      const message = error instanceof Error ? error.message : String(error);
      await vscode.window.showErrorMessage(`GuaReader：${message}`);
      return undefined;
    }
  });
}

async function showReader(): Promise<void> {
  await vscode.commands.executeCommand('workbench.view.extension.guaReaderPanel');
}

async function goToPage(service: ReaderService, requestedPage: unknown): Promise<boolean> {
  const snapshot = service.snapshot();
  if (!snapshot.hasBook) {
    await vscode.window.showInformationMessage('请先导入 TXT 或 EPUB 电子书。');
    return false;
  }

  let pageNumber: number;
  if (typeof requestedPage === 'number') {
    pageNumber = requestedPage;
  } else {
    const currentPage = String(snapshot.pageNumber);
    const input = await vscode.window.showInputBox({
      title: 'GuaReader：跳转页码',
      prompt: `输入页码（1-${snapshot.pageCount}）`,
      value: currentPage,
      valueSelection: [0, currentPage.length],
      validateInput: (value) => validatePageNumber(value, snapshot.pageCount),
    });
    if (input === undefined) {
      return false;
    }
    pageNumber = Number(input.trim());
  }

  if (!Number.isInteger(pageNumber) || pageNumber < 1 || pageNumber > snapshot.pageCount) {
    await vscode.window.showWarningMessage(`页码必须是 1-${snapshot.pageCount} 之间的整数。`);
    return false;
  }
  return service.goToPage(pageNumber);
}

function validatePageNumber(value: string, pageCount: number): string | undefined {
  const candidate = value.trim();
  if (!/^\d+$/.test(candidate)) {
    return `请输入 1-${pageCount} 之间的整数页码`;
  }
  const pageNumber = Number(candidate);
  return pageNumber >= 1 && pageNumber <= pageCount
    ? undefined
    : `页码范围是 1-${pageCount}`;
}
