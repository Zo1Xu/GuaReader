import { randomBytes } from 'node:crypto';
import * as vscode from 'vscode';
import { ReaderAppearance, ReaderService, ReaderSnapshot } from './readerService';

export class ReaderViewProvider implements vscode.WebviewViewProvider, vscode.Disposable {
  static readonly viewType = 'guaReader.readerView';

  private readonly webviews = new Set<vscode.Webview>();
  private readonly viewDisposables = new Map<vscode.Webview, vscode.Disposable[]>();
  private readonly disposables: vscode.Disposable[] = [];
  private editorPanel: vscode.WebviewPanel | undefined;

  constructor(
    private readonly service: ReaderService,
    private readonly extensionVersion: string = '0.4.0',
  ) {
    this.disposables.push(service.onDidChange(() => this.updateAll()));
  }

  resolveWebviewView(view: vscode.WebviewView): void {
    this.attach(view.webview, (listener) => view.onDidDispose(listener));
  }

  openEditorView(): void {
    if (this.editorPanel) {
      this.editorPanel.reveal(vscode.ViewColumn.Beside, true);
      return;
    }
    const panel = vscode.window.createWebviewPanel(
      'guaReader.editorView',
      'Terminal+ Reader',
      { viewColumn: vscode.ViewColumn.Beside, preserveFocus: true },
      { enableScripts: true, retainContextWhenHidden: true },
    );
    this.editorPanel = panel;
    this.attach(panel.webview, (listener) => panel.onDidDispose(() => {
      this.editorPanel = undefined;
      listener();
    }));
  }

  dispose(): void {
    for (const disposable of this.disposables) {
      disposable.dispose();
    }
    for (const attached of this.viewDisposables.values()) {
      for (const disposable of attached) {
        disposable.dispose();
      }
    }
    this.viewDisposables.clear();
    this.webviews.clear();
    this.editorPanel?.dispose();
  }

  private attach(
    webview: vscode.Webview,
    onDidDispose: (listener: () => void) => vscode.Disposable,
  ): void {
    webview.options = { enableScripts: true };
    webview.html = html(webview);
    this.webviews.add(webview);
    const attached: vscode.Disposable[] = [];
    this.viewDisposables.set(webview, attached);
    const messageDisposable = webview.onDidReceiveMessage((message: unknown) => {
      if (!message || typeof message !== 'object' || !('action' in message)) {
        return;
      }
      const value = message as { action?: unknown; pageNumber?: unknown };
      const action = value.action;
      if (action === 'goToPage' && typeof value.pageNumber === 'number') {
        void vscode.commands.executeCommand('guaReader.goToPage', value.pageNumber);
        return;
      }
      const command = actionCommands.get(typeof action === 'string' ? action : '');
      if (command) {
        void vscode.commands.executeCommand(command);
      }
    });
    const disposeDisposable = onDidDispose(() => {
      this.webviews.delete(webview);
      const owned = this.viewDisposables.get(webview);
      this.viewDisposables.delete(webview);
      if (owned) {
        for (const disposable of owned) {
          disposable.dispose();
        }
      }
    });
    attached.push(messageDisposable, disposeDisposable);
    this.update(webview);
  }

  private updateAll(): void {
    for (const webview of this.webviews) {
      this.update(webview);
    }
  }

  private update(webview: vscode.Webview): void {
    const snapshot = this.service.snapshot();
    const appearance = this.service.appearance();
    void webview.postMessage(payload(snapshot, appearance, this.extensionVersion));
  }
}

const actionCommands = new Map<string, string>([
  ['open', 'guaReader.importBook'],
  ['library', 'guaReader.openLibrary'],
  ['previous', 'guaReader.previousPage'],
  ['next', 'guaReader.nextPage'],
  ['inline', 'guaReader.toggleInline'],
  ['inlineMode', 'guaReader.chooseInlineMode'],
  ['editor', 'guaReader.openEditorView'],
  ['panic', 'guaReader.toggleDecoy'],
  ['settings', 'guaReader.openSettings'],
]);

function payload(snapshot: ReaderSnapshot, appearance: ReaderAppearance, version: string): object {
  let transcript: string;
  let session: string;
  let status: string;
  if (snapshot.decoyMode) {
    session = '$ ./gradlew test';
    transcript = '> Task :compileJava\n> Task :processResources\n> Task :classes\n> Task :test\n\nBUILD SUCCESSFUL in 3s\n4 actionable tasks: 4 executed';
    status = 'build finished';
  } else if (!snapshot.hasBook) {
    session = '$ gua-reader --open <book.txt|book.epub>';
    transcript = `GuaReader ${version}\n\n${snapshot.content}${snapshot.errorMessage ? `\n\n[ERROR] ${snapshot.errorMessage}` : ''}\n\n$ _`;
    status = 'no active book';
  } else {
    session = '$ ./gradlew build';
    transcript = `> Task :compileJava\n> Task :processResources\n\n${snapshot.content.trim()}\n\n> Task :classes\nBUILD SUCCESSFUL in 3s\n3 actionable tasks: 3 executed`;
    status = `${snapshot.progress.toFixed(1)}%  ·  ${snapshot.pageNumber} / ${snapshot.pageCount}`;
  }
  return {
    type: 'render',
    transcript,
    session,
    status,
    title: snapshot.bookTitle,
    chapter: snapshot.chapterTitle,
    progress: snapshot.progress,
    pageNumber: snapshot.pageNumber,
    pageCount: snapshot.pageCount,
    decoyMode: snapshot.decoyMode,
    hasBook: snapshot.hasBook,
    appearance,
  };
}

function html(webview: vscode.Webview): string {
  const nonce = randomBytes(16).toString('base64');
  const csp = webview.cspSource;
  return `<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src ${csp} 'nonce-${nonce}'; script-src 'nonce-${nonce}';">
  <style nonce="${nonce}">
    :root { color-scheme: light dark; }
    * { box-sizing: border-box; }
    html, body { height: 100%; overflow: hidden; }
    body {
      margin: 0;
      min-width: 260px;
      display: flex;
      flex-direction: column;
      color: var(--vscode-terminal-foreground, var(--vscode-editor-foreground));
      background: var(--vscode-terminal-background, var(--vscode-editor-background));
      font-family: var(--vscode-editor-font-family, monospace);
      font-size: var(--vscode-editor-font-size, 13px);
    }
    .toolbar {
      flex: 0 0 auto;
      min-height: 36px;
      display: flex;
      align-items: center;
      gap: 4px;
      padding: 4px 8px;
      border-bottom: 1px solid var(--vscode-panel-border, transparent);
      overflow-x: auto;
      overflow-y: hidden;
      background: inherit;
      z-index: 1;
    }
    button {
      color: var(--vscode-button-secondaryForeground);
      background: var(--vscode-button-secondaryBackground);
      border: 0;
      border-radius: 2px;
      padding: 3px 9px;
      white-space: nowrap;
      cursor: pointer;
      font: inherit;
    }
    button:hover { background: var(--vscode-button-secondaryHoverBackground); }
    button:focus-visible { outline: 1px solid var(--vscode-focusBorder); outline-offset: 1px; }
    .inline-split { display: inline-flex; gap: 1px; }
    .inline-split button:first-child { border-radius: 2px 0 0 2px; }
    .inline-split button:last-child { border-radius: 0 2px 2px 0; padding-inline: 6px; }
    .spacer { flex: 1; }
    .terminal {
      flex: 1 1 auto;
      min-height: 0;
      overflow: auto;
      padding: 10px 12px 8px;
    }
    .session, .meta { color: var(--vscode-descriptionForeground); }
    .session { margin-bottom: 8px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .meta { display: flex; gap: 8px; margin-bottom: 6px; font-size: .92em; }
    .meta span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    pre {
      margin: 0;
      min-height: 78px;
      font: inherit;
      line-height: 1.55;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }
    .progress { height: 2px; margin-top: 9px; background: var(--vscode-progressBar-background); transform-origin: left; }
    .status { padding-top: 6px; color: var(--vscode-descriptionForeground); font-size: .9em; }
    .page-status { display: inline-flex; align-items: baseline; }
    .page-status[hidden] { display: none; }
    .page-input {
      min-width: 1ch;
      padding: 0 1px;
      color: inherit;
      background: transparent;
      border: 0;
      border-bottom: 1px solid transparent;
      border-radius: 0;
      outline: none;
      font: inherit;
      text-align: right;
    }
    .page-input:hover { border-bottom-color: var(--vscode-input-border, var(--vscode-descriptionForeground)); }
    .page-input:focus { border-bottom-color: var(--vscode-focusBorder); }
    body.custom { color: var(--reader-fg); background: var(--reader-bg); font-family: var(--reader-font), monospace; font-size: var(--reader-size); }
    body.bold pre { font-weight: 700; }
    body.italic pre { font-style: italic; }
  </style>
</head>
<body>
  <div class="toolbar" role="toolbar" aria-label="GuaReader controls">
    <button data-action="open" title="导入 TXT 或 EPUB">Open</button>
    <button data-action="library" title="打开最近阅读">Library</button>
    <button data-action="previous" title="上一页 (Alt+PageUp)">Prev</button>
    <button data-action="next" title="下一页 (Alt+PageDown)">Next</button>
    <span class="inline-split">
      <button data-action="inline" title="使用上次模式开启或关闭 (Ctrl+K，然后按 I)">Inline</button>
      <button data-action="inlineMode" title="选择或切换内联阅读模式" aria-label="选择内联阅读模式">▾</button>
    </span>
    <button data-action="editor" title="在编辑器区域打开阅读器">Editor</button>
    <span class="spacer"></span>
    <button data-action="settings" title="打开 GuaReader 设置">⚙</button>
    <button data-action="panic" title="切换 Gradle 伪装输出">Panic</button>
  </div>
  <main class="terminal">
    <div id="session" class="session"></div>
    <div class="meta"><span id="title"></span><span id="chapter"></span></div>
    <pre id="transcript" aria-live="polite"></pre>
    <div id="progress" class="progress"></div>
    <div class="status">
      <span id="statusText"></span>
      <form id="pageStatus" class="page-status" hidden>
        <span id="progressText"></span><span aria-hidden="true">&nbsp; · &nbsp;</span>
        <input id="pageNumber" class="page-input" type="text" inputmode="numeric" aria-label="当前页码">
        <span aria-hidden="true">&nbsp;/&nbsp;</span><span id="pageCount"></span>
      </form>
    </div>
  </main>
  <script nonce="${nonce}">
    const vscode = acquireVsCodeApi();
    const statusText = document.getElementById('statusText');
    const pageStatus = document.getElementById('pageStatus');
    const pageNumber = document.getElementById('pageNumber');
    const pageCount = document.getElementById('pageCount');
    const progressText = document.getElementById('progressText');
    let renderedPageNumber = 0;
    let renderedPageCount = 0;
    document.querySelectorAll('[data-action]').forEach((button) => {
      button.addEventListener('click', () => vscode.postMessage({ action: button.dataset.action }));
    });
    pageNumber.addEventListener('focus', () => pageNumber.select());
    pageNumber.addEventListener('input', () => pageNumber.setCustomValidity(''));
    pageNumber.addEventListener('keydown', (event) => {
      if (event.key === 'Escape') {
        event.preventDefault();
        pageNumber.value = String(renderedPageNumber);
        pageNumber.blur();
      }
    });
    pageStatus.addEventListener('submit', (event) => {
      event.preventDefault();
      const requestedPage = Number(pageNumber.value.trim());
      if (!Number.isInteger(requestedPage) || requestedPage < 1 || requestedPage > renderedPageCount) {
        pageNumber.setCustomValidity('请输入 1-' + renderedPageCount + ' 之间的整数页码');
        pageNumber.reportValidity();
        pageNumber.select();
        return;
      }
      pageNumber.setCustomValidity('');
      vscode.postMessage({ action: 'goToPage', pageNumber: requestedPage });
    });
    window.addEventListener('message', (event) => {
      const data = event.data;
      if (!data || data.type !== 'render') return;
      document.getElementById('session').textContent = data.session;
      document.getElementById('title').textContent = data.decoyMode ? '' : data.title;
      document.getElementById('chapter').textContent = data.decoyMode ? '' : data.chapter;
      document.getElementById('transcript').textContent = data.transcript;
      renderedPageNumber = data.pageNumber;
      renderedPageCount = data.pageCount;
      const showPageStatus = data.hasBook && !data.decoyMode;
      statusText.hidden = showPageStatus;
      pageStatus.hidden = !showPageStatus;
      if (showPageStatus) {
        statusText.textContent = '';
        progressText.textContent = data.progress.toFixed(1) + '%';
        pageNumber.value = String(data.pageNumber);
        pageNumber.style.width = Math.max(1, String(data.pageCount).length) + 'ch';
        pageNumber.title = '输入 1-' + data.pageCount + ' 之间的页码，按 Enter 跳转';
        pageCount.textContent = String(data.pageCount);
      } else {
        statusText.textContent = data.status;
      }
      document.getElementById('progress').style.transform = 'scaleX(' + Math.max(0, Math.min(1, data.progress / 100)) + ')';
      const appearance = data.appearance;
      document.body.classList.toggle('custom', !appearance.followTheme);
      document.body.classList.toggle('bold', appearance.bold);
      document.body.classList.toggle('italic', appearance.italic);
      document.body.style.setProperty('--reader-fg', appearance.foreground);
      document.body.style.setProperty('--reader-bg', appearance.background);
      document.body.style.setProperty('--reader-font', JSON.stringify(appearance.fontFamily));
      document.body.style.setProperty('--reader-size', appearance.fontSize + 'px');
    });
  </script>
</body>
</html>`;
}
