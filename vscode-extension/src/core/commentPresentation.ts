import { visualWidth } from './inlineLayout';

export type CommentKind = 'line' | 'block' | 'markup';

export interface CommentPresentation {
  readonly prefix: string;
  readonly suffix: string;
  readonly kind: CommentKind;
  /** UTF-16 column of the real comment marker on the source line. */
  readonly markerIndex?: number;
}

export interface ThemeCommentStyle {
  readonly color?: string;
  readonly fontStyle?: 'normal' | 'italic';
  readonly fontWeight?: 'normal' | 'bold';
  readonly textDecoration?: string;
}

export interface ThemeTokenColorRule {
  readonly scope?: unknown;
  readonly settings?: unknown;
}

const HASH_COMMENT_LANGUAGES = new Set([
  'coffeescript', 'dockerfile', 'julia', 'makefile', 'perl', 'powershell',
  'python', 'r', 'ruby', 'shellscript', 'toml', 'yaml',
]);
const DASH_COMMENT_LANGUAGES = new Set(['haskell', 'lua', 'sql']);
const MARKUP_COMMENT_LANGUAGES = new Set(['html', 'markdown', 'vue', 'xml', 'xsl']);
const BLOCK_COMMENT_LANGUAGES = new Set(['css', 'less', 'scss']);

/** Detects the comment spelling used on the caret line, including its exact spacing. */
export function detectCommentPresentation(
  line: string,
  languageId: string,
): CommentPresentation | undefined {
  const trimmed = line.trimStart();
  const indentation = line.length - trimmed.length;

  if (trimmed.startsWith('/**')) {
    const closesOnLine = line.indexOf('*/', indentation + 3) >= 0;
    return closesOnLine
      ? {
        prefix: markerWithFollowingSpacing(line, indentation, '/**'),
        suffix: ' */',
        kind: 'block',
        markerIndex: indentation,
      }
      : { prefix: '* ', suffix: '', kind: 'block', markerIndex: indentation + 1 };
  }

  if (trimmed.startsWith('*/')) {
    return { prefix: '/* ', suffix: ' */', kind: 'block', markerIndex: indentation };
  }

  const blockInterior = /^(\*+)([\t ]+|(?=\/)|$)/.exec(trimmed);
  if (blockInterior) {
    return {
      prefix: `${blockInterior[1]}${blockInterior[2]}`,
      suffix: '',
      kind: 'block',
      markerIndex: indentation,
    };
  }

  const markupIndex = findOutsideStrings(line, '<!--');
  if (markupIndex >= 0) {
    return {
      prefix: markerWithFollowingSpacing(line, markupIndex, '<!--'),
      suffix: line.indexOf('-->', markupIndex + 4) >= 0 ? ' -->' : '',
      kind: 'markup',
      markerIndex: markupIndex,
    };
  }

  const blockIndex = findOutsideStrings(line, '/*');
  if (blockIndex >= 0) {
    const marker = line.startsWith('/**', blockIndex) ? '/**' : '/*';
    const closesOnLine = line.indexOf('*/', blockIndex + marker.length) >= 0;
    return closesOnLine
      ? {
        prefix: markerWithFollowingSpacing(line, blockIndex, marker),
        suffix: ' */',
        kind: 'block',
        markerIndex: blockIndex,
      }
      : { prefix: '* ', suffix: '', kind: 'block', markerIndex: blockIndex + 1 };
  }

  const lineComment = lineCommentMarkers(languageId)
    .map((marker) => ({ marker, index: findOutsideStrings(line, marker) }))
    .filter((candidate) => candidate.index >= 0)
    .sort((left, right) => left.index - right.index)[0];
  if (!lineComment) {
    return undefined;
  }
  return {
    prefix: markerWithFollowingSpacing(line, lineComment.index, lineComment.marker),
    suffix: '',
    kind: 'line',
    markerIndex: lineComment.index,
  };
}

/** Returns the visual editor column occupied by the detected comment marker. */
export function commentMarkerVisualColumn(
  line: string,
  presentation: CommentPresentation,
  tabSize: number,
): number | undefined {
  if (presentation.markerIndex === undefined) {
    return undefined;
  }
  const markerIndex = Math.min(Math.max(0, presentation.markerIndex), line.length);
  return visualWidth(line.slice(0, markerIndex), tabSize);
}

export function defaultCommentPresentation(languageId: string): CommentPresentation {
  if (MARKUP_COMMENT_LANGUAGES.has(languageId)) {
    return { prefix: '<!-- ', suffix: ' -->', kind: 'markup' };
  }
  if (BLOCK_COMMENT_LANGUAGES.has(languageId)) {
    return { prefix: '/* ', suffix: ' */', kind: 'block' };
  }
  return { prefix: `${lineCommentMarkers(languageId)[0]} `, suffix: '', kind: 'line' };
}

/** Resolves the effective comment color and font flags from a VS Code theme. */
export function resolveThemeCommentStyle(
  tokenColors: readonly ThemeTokenColorRule[],
  semanticTokenColors: unknown,
  languageId: string,
  kind: CommentKind,
): ThemeCommentStyle | undefined {
  const textMate = resolveTextMateStyle(tokenColors, languageId, kind);
  const semantic = resolveSemanticStyle(semanticTokenColors, languageId);
  if (!textMate && !semantic) {
    return undefined;
  }
  return mergeDefined(textMate ?? {}, semantic ?? {});
}

function resolveTextMateStyle(
  rules: readonly ThemeTokenColorRule[],
  languageId: string,
  kind: CommentKind,
): ThemeCommentStyle | undefined {
  const matches: Array<{ score: number; index: number; settings: Record<string, unknown> }> = [];
  rules.forEach((rule, index) => {
    const settings = recordValue(rule.settings);
    if (!settings) {
      return;
    }
    for (const selector of scopeSelectors(rule.scope)) {
      const score = commentScopeScore(selector, languageId, kind);
      if (score >= 0) {
        matches.push({ score, index, settings });
      }
    }
  });
  if (matches.length === 0) {
    return undefined;
  }
  matches.sort((left, right) => left.score - right.score || left.index - right.index);
  let result: ThemeCommentStyle = {};
  for (const match of matches) {
    result = mergeDefined(result, styleFromTextMateSettings(match.settings));
  }
  return result;
}

function resolveSemanticStyle(value: unknown, languageId: string): ThemeCommentStyle | undefined {
  const entries = recordValue(value);
  if (!entries) {
    return undefined;
  }
  let best: { score: number; style: ThemeCommentStyle } | undefined;
  for (const [selector, settings] of Object.entries(entries)) {
    const match = /^comment(?:\.[\w.-]+)?(?::([\w.-]+))?$/.exec(selector);
    if (!match || (match[1] && match[1] !== languageId)) {
      continue;
    }
    const style = styleFromSemanticSettings(settings);
    if (!style) {
      continue;
    }
    const score = (match[1] ? 100 : 0) + selector.split('.').length;
    if (!best || score >= best.score) {
      best = { score, style };
    }
  }
  return best?.style;
}

function commentScopeScore(selector: string, languageId: string, kind: CommentKind): number {
  const normalized = selector.trim().toLowerCase();
  if (!normalized.includes('comment') || normalized.includes('punctuation.definition.comment')) {
    return -1;
  }
  const commentScope = normalized.split(/\s+/).find((scope) => scope.startsWith('comment'));
  if (!commentScope) {
    return -1;
  }
  if (commentScope.includes('.line') && kind !== 'line') {
    return -1;
  }
  if (commentScope.includes('.block') && kind === 'line') {
    return -1;
  }
  let score = 10 + commentScope.split('.').length;
  const aliases = languageAliases(languageId);
  const sourceLanguage = /(?:^|\s)source\.([\w-]+)/.exec(normalized)?.[1];
  if (sourceLanguage && !aliases.includes(sourceLanguage)) {
    return -1;
  }
  if (aliases.some((alias) => normalized.includes(`.${alias}`))) {
    score += 20;
  }
  if ((kind === 'line' && commentScope.includes('.line'))
    || (kind !== 'line' && commentScope.includes('.block'))) {
    score += 10;
  }
  return score;
}

function styleFromTextMateSettings(settings: Record<string, unknown>): ThemeCommentStyle {
  const foreground = stringValue(settings.foreground);
  const fontFlags = Object.prototype.hasOwnProperty.call(settings, 'fontStyle')
    ? fontFlagsFromString(stringValue(settings.fontStyle) ?? '')
    : {};
  return mergeDefined(foreground ? { color: foreground } : {}, fontFlags);
}

function styleFromSemanticSettings(value: unknown): ThemeCommentStyle | undefined {
  if (typeof value === 'string') {
    return { color: value };
  }
  const settings = recordValue(value);
  if (!settings) {
    return undefined;
  }
  const style: ThemeCommentStyle = {};
  const color = stringValue(settings.foreground);
  return mergeDefined(style, {
    color,
    fontStyle: typeof settings.italic === 'boolean'
      ? settings.italic ? 'italic' : 'normal'
      : undefined,
    fontWeight: typeof settings.bold === 'boolean'
      ? settings.bold ? 'bold' : 'normal'
      : undefined,
    textDecoration: semanticTextDecoration(settings),
  });
}

function fontFlagsFromString(value: string): ThemeCommentStyle {
  const flags = new Set(value.toLowerCase().split(/\s+/).filter(Boolean));
  const decorations: string[] = [];
  if (flags.has('underline')) {
    decorations.push('underline');
  }
  if (flags.has('strikethrough')) {
    decorations.push('line-through');
  }
  return {
    fontStyle: flags.has('italic') ? 'italic' : 'normal',
    fontWeight: flags.has('bold') ? 'bold' : 'normal',
    textDecoration: decorations.length > 0 ? decorations.join(' ') : 'none',
  };
}

function semanticTextDecoration(settings: Record<string, unknown>): string | undefined {
  const hasUnderline = typeof settings.underline === 'boolean';
  const hasStrike = typeof settings.strikethrough === 'boolean';
  if (!hasUnderline && !hasStrike) {
    return undefined;
  }
  const values: string[] = [];
  if (settings.underline === true) {
    values.push('underline');
  }
  if (settings.strikethrough === true) {
    values.push('line-through');
  }
  return values.length > 0 ? values.join(' ') : 'none';
}

function scopeSelectors(value: unknown): string[] {
  const scopes = Array.isArray(value) ? value : [value];
  return scopes
    .filter((scope): scope is string => typeof scope === 'string')
    .flatMap((scope) => scope.split(','))
    .map((scope) => scope.trim())
    .filter(Boolean);
}

function languageAliases(languageId: string): readonly string[] {
  if (languageId === 'javascriptreact') {
    return ['javascriptreact', 'javascript', 'js', 'jsx'];
  }
  if (languageId === 'typescriptreact') {
    return ['typescriptreact', 'typescript', 'ts', 'tsx'];
  }
  return [languageId];
}

function lineCommentMarkers(languageId: string): readonly string[] {
  if (HASH_COMMENT_LANGUAGES.has(languageId)) {
    return ['#'];
  }
  if (DASH_COMMENT_LANGUAGES.has(languageId)) {
    return ['--'];
  }
  if (languageId === 'ini') {
    return [';', '#'];
  }
  if (languageId === 'properties') {
    return ['#', '!'];
  }
  return ['//'];
}

function markerWithFollowingSpacing(line: string, index: number, marker: string): string {
  let end = index + marker.length;
  while (end < line.length && (line[end] === ' ' || line[end] === '\t')) {
    end += 1;
  }
  return line.slice(index, end);
}

function findOutsideStrings(line: string, marker: string): number {
  let quote = '';
  let escaped = false;
  for (let index = 0; index <= line.length - marker.length; index += 1) {
    const character = line[index];
    if (escaped) {
      escaped = false;
      continue;
    }
    if (quote && character === '\\') {
      escaped = true;
      continue;
    }
    if (quote) {
      if (character === quote) {
        quote = '';
      }
      continue;
    }
    if (character === '"' || character === "'" || character === '`') {
      quote = character;
      continue;
    }
    if (line.startsWith(marker, index)) {
      return index;
    }
  }
  return -1;
}

function mergeDefined(
  base: ThemeCommentStyle,
  override: ThemeCommentStyle,
): ThemeCommentStyle {
  return {
    color: override.color ?? base.color,
    fontStyle: override.fontStyle ?? base.fontStyle,
    fontWeight: override.fontWeight ?? base.fontWeight,
    textDecoration: override.textDecoration ?? base.textDecoration,
  };
}

function recordValue(value: unknown): Record<string, unknown> | undefined {
  return value !== null && typeof value === 'object' && !Array.isArray(value)
    ? value as Record<string, unknown>
    : undefined;
}

function stringValue(value: unknown): string | undefined {
  return typeof value === 'string' ? value : undefined;
}
