export interface InlineLayoutLine {
  readonly line: number;
  readonly padding: number;
  readonly content: string;
}

export interface InlineControlLayout {
  readonly previousColumn: number;
  readonly metadataStartColumn: number;
  readonly metadataEndColumn: number;
  readonly nextColumn: number;
  readonly closeColumn: number;
  readonly lineLength: number;
}

/** Converts visual-column padding into a CSS margin that VS Code will not collapse. */
export function inlineDecorationMargin(padding: number): string | undefined {
  const columns = Math.max(0, Math.trunc(padding));
  return columns === 0 ? undefined : `0 0 0 ${columns}ch`;
}

/** Reserves three editor columns between each of the five mixed control-bar parts. */
export function layoutInlineControls(padding: number): InlineControlLayout {
  const previousColumn = Math.max(0, Math.trunc(padding));
  const metadataStartColumn = previousColumn;
  const metadataEndColumn = metadataStartColumn + 3;
  const nextColumn = metadataEndColumn + 3;
  const closeColumn = nextColumn + 3;
  return {
    previousColumn,
    metadataStartColumn,
    metadataEndColumn,
    nextColumn,
    closeColumn,
    lineLength: closeColumn,
  };
}

/** Inserts content rows plus a whitespace-only final row used by mixed controls. */
export function temporaryBlockInsertionText(
  eol: string,
  contentLineCapacity: number,
  controlLineText: string,
  appendedAtEof: boolean,
): string {
  const contentLines = Math.max(0, Math.trunc(contentLineCapacity));
  return appendedAtEof
    ? eol.repeat(contentLines + 1) + controlLineText
    : eol.repeat(contentLines) + controlLineText + eol;
}

/** Returns the document line that makes a CodeLens appear immediately below the reading text. */
export function controlLineAfterContent(
  layout: readonly InlineLayoutLine[],
  documentLineCount: number,
): number {
  if (documentLineCount <= 1 || layout.length === 0) {
    return 0;
  }
  const lastContentLine = layout.reduce((last, item) => Math.max(last, item.line), 0);
  return clamp(lastContentLine + 1, 0, documentLineCount - 1);
}

/**
 * Places reading text on a short consecutive window of source lines and aligns every injected
 * comment to one visual column. Line numbers are relative to the supplied sourceLines slice.
 */
export function layoutInlineContent(
  sourceLines: readonly string[],
  anchorLine: number,
  contentLines: readonly string[],
  tabSize: number,
): readonly InlineLayoutLine[] {
  if (sourceLines.length === 0 || contentLines.length === 0) {
    return [];
  }
  const safeAnchor = clamp(Math.trunc(anchorLine), 0, sourceLines.length - 1);
  const firstCandidate = Math.min(safeAnchor + 1, sourceLines.length - 1);
  const available = sourceLines.length - firstCandidate;
  if (available <= 0) {
    return [{
      line: safeAnchor,
      padding: 2,
      content: contentLines.join('  │  '),
    }];
  }

  const renderedCount = Math.min(contentLines.length, available);
  const latestStart = Math.min(
    sourceLines.length - renderedCount,
    firstCandidate + 8,
  );
  let bestStart = firstCandidate;
  let bestScore = Number.POSITIVE_INFINITY;
  for (let windowStart = firstCandidate; windowStart <= latestStart; windowStart += 1) {
    let score = (windowStart - firstCandidate) * 8;
    for (let offset = 0; offset < renderedCount; offset += 1) {
      score += Math.min(visualWidth(sourceLines[windowStart + offset], tabSize), 120);
    }
    if (score < bestScore) {
      bestScore = score;
      bestStart = windowStart;
    }
  }

  const renderedContent = contentLines.slice(0, renderedCount);
  if (contentLines.length > renderedCount) {
    renderedContent[renderedCount - 1] = contentLines.slice(renderedCount - 1).join('  │  ');
  }
  const widths = renderedContent.map((_, index) => visualWidth(sourceLines[bestStart + index], tabSize));
  const targetColumn = clamp(Math.max(...widths) + 4, 40, 100);
  return renderedContent.map((content, index) => ({
    line: bestStart + index,
    padding: Math.max(2, targetColumn - widths[index]),
    content,
  }));
}

export function visualWidth(value: string, requestedTabSize: number): number {
  const tabSize = clamp(Math.trunc(requestedTabSize), 1, 16);
  let width = 0;
  for (const character of value) {
    if (character === '\t') {
      width += tabSize - (width % tabSize);
      continue;
    }
    const codePoint = character.codePointAt(0) ?? 0;
    width += isFullWidth(codePoint) ? 2 : 1;
  }
  return width;
}

function isFullWidth(codePoint: number): boolean {
  return codePoint >= 0x1100 && (
    codePoint <= 0x115f
    || codePoint === 0x2329
    || codePoint === 0x232a
    || (codePoint >= 0x2e80 && codePoint <= 0xa4cf && codePoint !== 0x303f)
    || (codePoint >= 0xac00 && codePoint <= 0xd7a3)
    || (codePoint >= 0xf900 && codePoint <= 0xfaff)
    || (codePoint >= 0xfe10 && codePoint <= 0xfe19)
    || (codePoint >= 0xfe30 && codePoint <= 0xfe6f)
    || (codePoint >= 0xff00 && codePoint <= 0xff60)
    || (codePoint >= 0xffe0 && codePoint <= 0xffe6)
    || (codePoint >= 0x1f300 && codePoint <= 0x1f64f)
    || (codePoint >= 0x1f900 && codePoint <= 0x1f9ff)
    || (codePoint >= 0x20000 && codePoint <= 0x3fffd)
  );
}

function clamp(value: number, minimum: number, maximum: number): number {
  return Math.min(maximum, Math.max(minimum, value));
}
