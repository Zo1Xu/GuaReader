import * as vscode from 'vscode';
import {
  controlLineAfterContent,
  inlineDecorationMargin,
  InlineControlLayout,
  InlineLayoutLine,
  layoutInlineControls,
  layoutInlineContent,
  temporaryBlockInsertionText,
  visualWidth,
} from './core/inlineLayout';
import {
  commentMarkerVisualColumn,
  defaultCommentPresentation,
  detectCommentPresentation,
} from './core/commentPresentation';
import { CommentThemeStyleProvider } from './commentThemeStyleProvider';
import { ReaderService } from './readerService';

type InlineLayoutMode = 'trailingDecoration' | 'temporaryBlankLines';
const INLINE_MODE_STATE_KEY = 'guaReader.inlineLayoutMode.v1';
const DOCUMENT_CHANGE_REFRESH_DEBOUNCE_MS = 80;

interface TemporaryBlock {
  startLine: number;
  readonly lineCount: number;
  readonly contentLineCapacity: number;
  readonly controlLayout: InlineControlLayout;
  readonly controlLineText: string;
  readonly appendedAtEof: boolean;
  compromised: boolean;
}

interface InlinePlacement {
  anchor: number;
  readonly mode: InlineLayoutMode;
  readonly temporaryBlock?: TemporaryBlock;
}

interface InlineModePick extends vscode.QuickPickItem {
  readonly mode?: InlineLayoutMode;
  readonly close?: boolean;
}

/** Renders the shared page as comment-like injected text, optionally on temporary blank lines. */
export class InlineReader implements vscode.CodeLensProvider, vscode.InlayHintsProvider, vscode.Disposable {
  private readonly decorationType = vscode.window.createTextEditorDecorationType({
    rangeBehavior: vscode.DecorationRangeBehavior.ClosedClosed,
  });
  private readonly controlBackgroundDecorationType = vscode.window.createTextEditorDecorationType({
    backgroundColor: new vscode.ThemeColor('editor.background'),
    rangeBehavior: vscode.DecorationRangeBehavior.ClosedClosed,
  });
  private readonly placements = new Map<string, InlinePlacement>();
  private readonly mutatingDocuments = new Set<string>();
  private readonly codeLensEmitter = new vscode.EventEmitter<void>();
  readonly onDidChangeCodeLenses = this.codeLensEmitter.event;
  private readonly inlayHintEmitter = new vscode.EventEmitter<void>();
  readonly onDidChangeInlayHints = this.inlayHintEmitter.event;
  private readonly status = vscode.window.createStatusBarItem(vscode.StatusBarAlignment.Right, 90);
  private readonly disposables: vscode.Disposable[] = [];
  private readonly commentThemeStyle: CommentThemeStyleProvider;
  private preferredMode: InlineLayoutMode | undefined;
  private documentChangeTimer: ReturnType<typeof setTimeout> | undefined;
  private pendingRefreshUris = new Map<string, vscode.Uri>();
  private disposed = false;

  constructor(
    private readonly service: ReaderService,
    private readonly modeState: vscode.Memento,
  ) {
    this.commentThemeStyle = new CommentThemeStyleProvider(() => this.refreshAll());
    this.preferredMode = storedInlineLayoutMode(modeState);
    this.status.command = 'guaReader.goToPage';
    this.disposables.push(
      service.onDidChange(() => void this.handleServiceChange()),
      vscode.window.onDidChangeActiveTextEditor(() => this.refreshStatus()),
      vscode.window.onDidChangeVisibleTextEditors(() => this.refreshAll()),
      vscode.workspace.onDidChangeTextDocument((event) => this.documentChanged(event)),
      vscode.workspace.onDidCloseTextDocument((document) => {
        if (this.placements.delete(document.uri.toString())) {
          this.codeLensEmitter.fire();
          this.inlayHintEmitter.fire();
          this.refreshStatus();
        }
      }),
      this.commentThemeStyle,
    );
  }

  async toggleAtActiveEditor(): Promise<boolean> {
    const editor = vscode.window.activeTextEditor;
    if (!editor) {
      await vscode.window.showInformationMessage('请先打开一个文本编辑器。');
      return false;
    }
    const key = editor.document.uri.toString();
    if (this.placements.has(key)) {
      await this.removePlacement(key, true);
      return false;
    }
    if (!this.preferredMode) {
      return this.chooseAtActiveEditor();
    }
    const snapshot = this.service.snapshot();
    if (!snapshot.hasBook) {
      await vscode.window.showInformationMessage('请先在 Terminal+ 中导入 TXT 或 EPUB。');
      return false;
    }
    if (snapshot.decoyMode) {
      return false;
    }
    return this.openPlacement(editor.document, editor.selection.active.line, this.preferredMode);
  }

  async chooseAtActiveEditor(): Promise<boolean> {
    const editor = vscode.window.activeTextEditor;
    if (!editor) {
      await vscode.window.showInformationMessage('请先打开一个文本编辑器。');
      return false;
    }
    const key = editor.document.uri.toString();
    const snapshot = this.service.snapshot();
    if (!snapshot.hasBook) {
      await vscode.window.showInformationMessage('请先在 Terminal+ 中导入 TXT 或 EPUB。');
      return false;
    }
    if (snapshot.decoyMode) {
      return false;
    }

    const current = this.placements.get(key);
    const picked = await vscode.window.showQuickPick<InlineModePick>([
      {
        label: '$(list-selection) 临时空白行',
        description: current?.mode === 'temporaryBlankLines'
          ? '当前模式'
          : this.preferredMode === 'temporaryBlankLines' ? '上次使用' : '推荐',
        detail: '在光标下生成阅读空白行；关闭或 Panic 时清理，自动保存期间可能暂时写入文件。',
        mode: 'temporaryBlankLines',
      },
      {
        label: '$(symbol-text) 尾随注释',
        description: current?.mode === 'trailingDecoration'
          ? '当前模式'
          : this.preferredMode === 'trailingDecoration' ? '上次使用' : '不修改文档',
        detail: '把正文显示在现有代码行末尾，不创建空白行。',
        mode: 'trailingDecoration',
      },
      ...(current ? [{
        label: '$(close) 关闭内联阅读',
        description: '隐藏正文并清理临时空白行',
        close: true,
      } satisfies InlineModePick] : []),
    ], {
      placeHolder: current ? '切换内联阅读模式，或关闭' : '选择内联阅读模式',
      title: 'GuaReader · Inline',
    });
    if (!picked) {
      return current !== undefined;
    }
    if (picked.close) {
      await this.removePlacement(key, true);
      return false;
    }
    const mode = picked.mode ?? this.preferredMode;
    if (!mode) {
      return false;
    }
    if (this.preferredMode !== mode) {
      this.preferredMode = mode;
      await this.modeState.update(INLINE_MODE_STATE_KEY, mode);
    }
    if (current?.mode === mode) {
      return true;
    }
    const anchor = current?.anchor ?? editor.selection.active.line;
    if (current && !await this.removePlacement(key, true)) {
      return false;
    }
    return this.openPlacement(editor.document, anchor, mode);
  }

  private async openPlacement(
    document: vscode.TextDocument,
    anchor: number,
    mode: InlineLayoutMode,
  ): Promise<boolean> {
    const key = document.uri.toString();
    if (mode === 'temporaryBlankLines') {
      const block = await this.insertTemporaryBlock(
        document,
        anchor,
        this.service.appearance().linesPerPage,
      );
      if (!block) {
        return false;
      }
      this.placements.set(key, { anchor, mode, temporaryBlock: block });
    } else {
      this.placements.set(key, { anchor, mode });
    }
    this.refreshAll();
    return true;
  }

  async close(): Promise<void> {
    const editor = vscode.window.activeTextEditor;
    if (editor) {
      await this.removePlacement(editor.document.uri.toString(), true);
    }
  }

  provideCodeLenses(document: vscode.TextDocument): vscode.CodeLens[] {
    const placement = this.placements.get(document.uri.toString());
    const snapshot = this.service.snapshot();
    if (!placement || !snapshot.hasBook || snapshot.decoyMode) {
      return [];
    }
    if (placement.mode === 'temporaryBlankLines') {
      return [];
    }
    const layout = layoutForPlacement(document, placement, snapshot.content.split('\n'));
    const line = controlLineAfterContent(layout, document.lineCount);
    const range = new vscode.Range(line, 0, line, 0);
    return [
      new vscode.CodeLens(range, { title: '‹ 上一页', command: 'guaReader.previousPage' }),
      new vscode.CodeLens(range, {
        title: `${snapshot.chapterTitle}  ·  ${snapshot.pageNumber}/${snapshot.pageCount}`,
        command: 'guaReader.showReader',
      }),
      new vscode.CodeLens(range, { title: '下一页 ›', command: 'guaReader.nextPage' }),
      new vscode.CodeLens(range, { title: '关闭', command: 'guaReader.closeInline' }),
    ];
  }

  provideInlayHints(
    document: vscode.TextDocument,
    range: vscode.Range,
  ): vscode.InlayHint[] {
    const placement = this.placements.get(document.uri.toString());
    const snapshot = this.service.snapshot();
    const block = placement?.temporaryBlock;
    if (placement?.mode !== 'temporaryBlankLines' || !block
      || !snapshot.hasBook || snapshot.decoyMode) {
      return [];
    }
    const line = Math.min(block.startLine + block.contentLineCapacity, document.lineCount - 1);
    if (document.lineAt(line).text !== block.controlLineText) {
      return [];
    }
    const controls = [
      commandHint(line, block.controlLayout.previousColumn, '‹', 'guaReader.previousPage', '上一页'),
      commandHint(line, block.controlLayout.nextColumn, '›', 'guaReader.nextPage', '下一页'),
      commandHint(line, block.controlLayout.closeColumn, '×', 'guaReader.closeInline', '关闭'),
    ];
    return controls.filter((hint) => range.contains(hint.position));
  }

  async shutdown(): Promise<void> {
    await this.closeAll(false);
    this.dispose();
  }

  dispose(): void {
    if (this.disposed) {
      return;
    }
    this.disposed = true;
    if (this.documentChangeTimer !== undefined) {
      clearTimeout(this.documentChangeTimer);
      this.documentChangeTimer = undefined;
    }
    this.pendingRefreshUris.clear();
    for (const editor of vscode.window.visibleTextEditors) {
      editor.setDecorations(this.decorationType, []);
      editor.setDecorations(this.controlBackgroundDecorationType, []);
    }
    for (const disposable of this.disposables) {
      disposable.dispose();
    }
    this.decorationType.dispose();
    this.controlBackgroundDecorationType.dispose();
    this.codeLensEmitter.dispose();
    this.inlayHintEmitter.dispose();
    this.status.dispose();
    this.placements.clear();
  }

  private async handleServiceChange(): Promise<void> {
    const snapshot = this.service.snapshot();
    if (!snapshot.hasBook || snapshot.decoyMode) {
      await this.closeAll(false);
      return;
    }
    const desiredLines = this.service.appearance().linesPerPage;
    for (const [key, placement] of [...this.placements.entries()]) {
      const block = placement.temporaryBlock;
      if (placement.mode === 'temporaryBlankLines'
        && block
        && !block.compromised
        && block.contentLineCapacity !== desiredLines) {
        const document = vscode.workspace.textDocuments.find((candidate) => candidate.uri.toString() === key);
        if (document && await this.removePlacement(key, false)) {
          await this.openPlacement(document, placement.anchor, 'temporaryBlankLines');
        }
      }
    }
    this.refreshAll();
  }

  private refreshAll(): void {
    for (const editor of vscode.window.visibleTextEditors) {
      this.render(editor);
    }
    this.codeLensEmitter.fire();
    this.inlayHintEmitter.fire();
    this.refreshStatus();
  }

  private renderVisibleDocument(uri: vscode.Uri): void {
    for (const editor of vscode.window.visibleTextEditors) {
      if (editor.document.uri.toString() === uri.toString()) {
        this.render(editor);
      }
    }
  }

  private render(editor: vscode.TextEditor): void {
    const placement = this.placements.get(editor.document.uri.toString());
    const snapshot = this.service.snapshot();
    if (!placement || !snapshot.hasBook || snapshot.decoyMode) {
      editor.setDecorations(this.decorationType, []);
      editor.setDecorations(this.controlBackgroundDecorationType, []);
      return;
    }
    const appearance = this.service.appearance();
    const anchor = Math.min(Math.max(0, placement.anchor), editor.document.lineCount - 1);
    const detectedComment = detectCommentPresentation(
      editor.document.lineAt(anchor).text,
      editor.document.languageId,
    );
    const delimiters = detectedComment ?? defaultCommentPresentation(editor.document.languageId);
    const detectedStyle = appearance.followTheme && detectedComment
      ? this.commentThemeStyle.style(editor.document.languageId, detectedComment.kind)
      : undefined;
    const color = appearance.followTheme
      ? detectedStyle?.color ?? new vscode.ThemeColor('editorCodeLens.foreground')
      : appearance.foreground;
    const layout = layoutForPlacement(
      editor.document,
      placement,
      snapshot.content.split('\n'),
      editorTabSize(editor.document, editor),
    );
    const options = layout.map((item): vscode.DecorationOptions => {
      const source = editor.document.lineAt(item.line).text;
      const end = source.length;
      const range = end > 0
        ? new vscode.Range(item.line, end - 1, item.line, end)
        : new vscode.Range(item.line, 0, item.line, 0);
      return {
        range,
        hoverMessage: `${snapshot.bookTitle} · ${snapshot.chapterTitle} · ${snapshot.pageNumber}/${snapshot.pageCount}`,
        renderOptions: {
          after: {
            contentText: `${delimiters.prefix}${item.content}${delimiters.suffix}`,
            margin: inlineDecorationMargin(item.padding),
            color,
            fontWeight: appearance.followTheme && detectedComment
              ? detectedStyle?.fontWeight ?? 'normal'
              : appearance.bold ? 'bold' : 'normal',
            fontStyle: appearance.followTheme && detectedComment
              ? detectedStyle?.fontStyle ?? 'normal'
              : appearance.italic ? 'italic' : 'normal',
            textDecoration: appearance.followTheme && detectedComment
              ? detectedStyle?.textDecoration
              : undefined,
          },
        },
      };
    });
    const controlBackgroundRanges: vscode.Range[] = [];
    const block = placement.temporaryBlock;
    if (placement.mode === 'temporaryBlankLines' && block) {
      const controlLine = Math.min(
        block.startLine + block.contentLineCapacity,
        editor.document.lineCount - 1,
      );
      controlBackgroundRanges.push(new vscode.Range(
        controlLine,
        0,
        controlLine,
        block.controlLineText.length,
      ));
      options.push({
        range: new vscode.Range(
          controlLine,
          block.controlLayout.metadataStartColumn,
          controlLine,
          block.controlLayout.metadataEndColumn,
        ),
        renderOptions: {
          after: {
            contentText: `${snapshot.chapterTitle}   ${snapshot.pageNumber} / ${snapshot.pageCount}`,
            color: new vscode.ThemeColor('editorCodeLens.foreground'),
            backgroundColor: new vscode.ThemeColor('editor.background'),
            fontStyle: 'normal',
            fontWeight: 'normal',
          },
        },
      });
    }
    editor.setDecorations(this.controlBackgroundDecorationType, controlBackgroundRanges);
    editor.setDecorations(this.decorationType, options);
  }

  private async insertTemporaryBlock(
    document: vscode.TextDocument,
    anchor: number,
    contentLineCapacity: number,
  ): Promise<TemporaryBlock | undefined> {
    const safeAnchor = Math.min(Math.max(0, anchor), document.lineCount - 1);
    const lineCount = contentLineCapacity + 1;
    const appendedAtEof = safeAnchor === document.lineCount - 1;
    const position = appendedAtEof
      ? document.lineAt(safeAnchor).range.end
      : new vscode.Position(safeAnchor + 1, 0);
    const eol = document.eol === vscode.EndOfLine.CRLF ? '\r\n' : '\n';
    const controlLayout = layoutInlineControls(temporaryPlacementPadding(document, safeAnchor));
    const controlLineText = ' '.repeat(controlLayout.lineLength);
    const edit = new vscode.WorkspaceEdit();
    edit.insert(document.uri, position, temporaryBlockInsertionText(
      eol,
      contentLineCapacity,
      controlLineText,
      appendedAtEof,
    ));
    const key = document.uri.toString();
    this.mutatingDocuments.add(key);
    try {
      if (!await vscode.workspace.applyEdit(edit)) {
        await vscode.window.showWarningMessage('无法在当前编辑器中创建临时阅读空白行。');
        return undefined;
      }
    } finally {
      this.mutatingDocuments.delete(key);
    }
    return {
      startLine: safeAnchor + 1,
      lineCount,
      contentLineCapacity,
      controlLayout,
      controlLineText,
      appendedAtEof,
      compromised: false,
    };
  }

  private async removePlacement(key: string, notifyUnsafe: boolean): Promise<boolean> {
    const placement = this.placements.get(key);
    if (!placement) {
      return true;
    }
    const document = vscode.workspace.textDocuments.find((candidate) => candidate.uri.toString() === key);
    if (placement.temporaryBlock && document) {
      const range = temporaryBlockDeletionRange(document, placement.temporaryBlock);
      if (!range) {
        this.placements.delete(key);
        this.clearDecorationsForUri(document.uri);
        this.codeLensEmitter.fire();
        this.inlayHintEmitter.fire();
        this.refreshStatus();
        if (notifyUnsafe) {
          await vscode.window.showWarningMessage(
            '临时阅读区域已被编辑，为避免删除代码，只隐藏了正文，没有自动删除该区域。',
          );
        }
        return false;
      }
      const edit = new vscode.WorkspaceEdit();
      edit.delete(document.uri, range);
      this.mutatingDocuments.add(key);
      try {
        if (!await vscode.workspace.applyEdit(edit)) {
          if (notifyUnsafe) {
            await vscode.window.showWarningMessage('无法自动移除临时阅读空白行。');
          }
          return false;
        }
      } finally {
        this.mutatingDocuments.delete(key);
      }
    }
    this.placements.delete(key);
    if (document) {
      this.clearDecorationsForUri(document.uri);
    }
    this.codeLensEmitter.fire();
    this.inlayHintEmitter.fire();
    this.refreshStatus();
    return true;
  }

  private async closeAll(notifyUnsafe: boolean): Promise<void> {
    for (const key of [...this.placements.keys()]) {
      await this.removePlacement(key, notifyUnsafe);
    }
  }

  private documentChanged(event: vscode.TextDocumentChangeEvent): void {
    const key = event.document.uri.toString();
    const placement = this.placements.get(key);
    if (!placement || this.mutatingDocuments.has(key)) {
      return;
    }
    const originalAnchor = placement.anchor;
    let anchorShift = 0;
    let blockShift = 0;
    let needsRefresh = false;
    const block = placement.temporaryBlock;
    const originalBlockStart = block?.startLine ?? 0;
    const originalBlockEnd = block ? block.startLine + block.lineCount - 1 : -1;
    for (const change of event.contentChanges) {
      const lineDelta = newlineCount(change.text) - (change.range.end.line - change.range.start.line);
      if (change.range.end.line < originalAnchor) {
        anchorShift += lineDelta;
        if (lineDelta !== 0) {
          needsRefresh = true;
        }
      } else if (change.range.start.line === originalAnchor) {
        needsRefresh = true;
      }
      if (block) {
        if (change.range.end.line < originalBlockStart) {
          blockShift += lineDelta;
          if (lineDelta !== 0) {
            needsRefresh = true;
          }
        } else if (change.range.start.line <= originalBlockEnd) {
          block.compromised = true;
          needsRefresh = true;
        }
      } else {
        const trailingWindowEnd = originalAnchor + this.service.appearance().linesPerPage + 12;
        if (change.range.start.line <= trailingWindowEnd) {
          needsRefresh = true;
        }
      }
    }
    placement.anchor = Math.max(0, placement.anchor + anchorShift);
    if (block) {
      block.startLine = Math.max(0, block.startLine + blockShift);
    }
    if (!needsRefresh) {
      return;
    }
    this.scheduleDocumentChangeRefresh(event.document.uri);
  }

  private scheduleDocumentChangeRefresh(uri: vscode.Uri): void {
    this.pendingRefreshUris.set(uri.toString(), uri);
    if (this.documentChangeTimer !== undefined) {
      clearTimeout(this.documentChangeTimer);
    }
    this.documentChangeTimer = setTimeout(() => {
      this.documentChangeTimer = undefined;
      if (this.disposed) {
        return;
      }
      const uris = [...this.pendingRefreshUris.values()];
      this.pendingRefreshUris.clear();
      for (const target of uris) {
        this.renderVisibleDocument(target);
      }
      this.codeLensEmitter.fire();
      this.inlayHintEmitter.fire();
    }, DOCUMENT_CHANGE_REFRESH_DEBOUNCE_MS);
  }

  private clearDecorationsForUri(uri: vscode.Uri): void {
    for (const editor of vscode.window.visibleTextEditors) {
      if (editor.document.uri.toString() === uri.toString()) {
        editor.setDecorations(this.decorationType, []);
        editor.setDecorations(this.controlBackgroundDecorationType, []);
      }
    }
  }

  private refreshStatus(): void {
    const editor = vscode.window.activeTextEditor;
    const snapshot = this.service.snapshot();
    const placement = editor ? this.placements.get(editor.document.uri.toString()) : undefined;
    if (!editor || !placement || !snapshot.hasBook || snapshot.decoyMode) {
      this.status.hide();
      return;
    }
    const temporary = placement.mode === 'temporaryBlankLines' ? ' · 临时空白行' : '';
    this.status.text = `$(book) ${snapshot.pageNumber}/${snapshot.pageCount}${temporary}`;
    this.status.tooltip = placement.mode === 'temporaryBlankLines'
      ? `${snapshot.bookTitle} · ${snapshot.chapterTitle}\n点击输入页码；关闭 Inline 时清理临时空白行`
      : `${snapshot.bookTitle} · ${snapshot.chapterTitle}\n点击输入页码并跳转`;
    this.status.show();
  }
}

function layoutForPlacement(
  document: vscode.TextDocument,
  placement: InlinePlacement,
  contentLines: readonly string[],
  tabSize: number = editorTabSize(document),
): readonly InlineLayoutLine[] {
  const block = placement.temporaryBlock;
  if (placement.mode === 'temporaryBlankLines' && block) {
    const renderedContent = contentLines.slice(0, block.contentLineCapacity);
    if (contentLines.length > block.contentLineCapacity && renderedContent.length > 0) {
      renderedContent[renderedContent.length - 1] = contentLines
        .slice(block.contentLineCapacity - 1)
        .join('  │  ');
    }
    return renderedContent
      .map((content, index) => ({
        line: block.startLine + index,
        padding: block.controlLayout.previousColumn,
        content,
      }))
      .filter((item) => item.line >= 0 && item.line < document.lineCount);
  }
  return layoutForDocument(document, placement.anchor, contentLines, tabSize);
}

function layoutForDocument(
  document: vscode.TextDocument,
  requestedAnchor: number,
  contentLines: readonly string[],
  tabSize: number,
): readonly InlineLayoutLine[] {
  const anchor = Math.min(Math.max(0, requestedAnchor), document.lineCount - 1);
  const lastLine = Math.min(document.lineCount - 1, anchor + contentLines.length + 10);
  const sourceLines: string[] = [];
  for (let line = anchor; line <= lastLine; line += 1) {
    sourceLines.push(document.lineAt(line).text);
  }
  return layoutInlineContent(sourceLines, 0, contentLines, tabSize)
    .map((item) => ({ ...item, line: item.line + anchor }));
}

function editorTabSize(document: vscode.TextDocument, preferredEditor?: vscode.TextEditor): number {
  const editor = preferredEditor
    ?? vscode.window.visibleTextEditors.find(
      (candidate) => candidate.document.uri.toString() === document.uri.toString(),
    )
    ?? (vscode.window.activeTextEditor?.document.uri.toString() === document.uri.toString()
      ? vscode.window.activeTextEditor
      : undefined);
  const configuredTabSize = editor?.options.tabSize;
  return typeof configuredTabSize === 'number' ? configuredTabSize : 4;
}

function temporaryPlacementPadding(document: vscode.TextDocument, requestedAnchor: number): number {
  const anchor = Math.min(Math.max(0, requestedAnchor), document.lineCount - 1);
  const anchorLine = document.lineAt(anchor);
  const tabSize = editorTabSize(document);
  const detectedComment = detectCommentPresentation(anchorLine.text, document.languageId);
  const markerColumn = detectedComment
    ? commentMarkerVisualColumn(anchorLine.text, detectedComment, tabSize)
    : undefined;
  if (markerColumn !== undefined) {
    return markerColumn;
  }
  const indentationColumn = visualWidth(
    anchorLine.text.slice(0, anchorLine.firstNonWhitespaceCharacterIndex),
    tabSize,
  );
  return Math.min(indentationColumn + 2, 40);
}

function temporaryBlockDeletionRange(
  document: vscode.TextDocument,
  block: TemporaryBlock,
): vscode.Range | undefined {
  if (block.compromised || block.startLine < 1) {
    return undefined;
  }
  const finalBlockLine = block.startLine + block.lineCount - 1;
  if (finalBlockLine >= document.lineCount) {
    return undefined;
  }
  for (let line = block.startLine; line < finalBlockLine; line += 1) {
    if (document.lineAt(line).text.length !== 0) {
      return undefined;
    }
  }
  if (document.lineAt(finalBlockLine).text !== block.controlLineText) {
    return undefined;
  }
  if (block.appendedAtEof) {
    if (finalBlockLine !== document.lineCount - 1) {
      return undefined;
    }
    const previousLine = document.lineAt(block.startLine - 1);
    return new vscode.Range(previousLine.range.end, document.lineAt(finalBlockLine).range.end);
  }
  const lineAfterBlock = finalBlockLine + 1;
  if (lineAfterBlock >= document.lineCount) {
    return undefined;
  }
  return new vscode.Range(block.startLine, 0, lineAfterBlock, 0);
}

function commandHint(
  line: number,
  character: number,
  label: string,
  command: string,
  title: string,
): vscode.InlayHint {
  const part = new vscode.InlayHintLabelPart(label);
  part.command = { command, title };
  const hint = new vscode.InlayHint(new vscode.Position(line, character), [part]);
  hint.paddingLeft = false;
  hint.paddingRight = false;
  return hint;
}

function storedInlineLayoutMode(modeState: vscode.Memento): InlineLayoutMode | undefined {
  const stored = modeState.get<string>(INLINE_MODE_STATE_KEY);
  return stored === 'temporaryBlankLines' || stored === 'trailingDecoration' ? stored : undefined;
}

function newlineCount(value: string): number {
  return (value.match(/\n/g) ?? []).length;
}
