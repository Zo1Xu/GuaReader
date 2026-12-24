import { createHash } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import path from 'node:path';
import { Book, Chapter } from './model';
import { ZipArchive, normalizeZipPath } from './zip';

const CHAPTER_HEADING = /^[\t ]*((?:【?第[0-9零〇一二三四五六七八九十百千万两]+[章节卷回部篇]】?[^\r\n]*|Chapter\s+(?:[0-9]+|[IVXLCDM]+)[^\r\n]*|(?:序章|序言|楔子|引子|前言|番外篇?|尾声|后记)(?:[\t :：·—\-0-9零〇一二三四五六七八九十][^\r\n]*)?))$/gmi;
const BLOCK_TAGS = 'address|article|aside|blockquote|br|div|dl|dt|dd|figcaption|figure|footer|h1|h2|h3|h4|h5|h6|header|hr|li|main|nav|ol|p|pre|section|table|tr|ul';

export class BookParseError extends Error {
  constructor(message: string, options?: ErrorOptions) {
    super(message, options);
    this.name = 'BookParseError';
  }
}

export async function parseBook(sourcePath: string): Promise<Book> {
  const extension = path.extname(sourcePath).toLowerCase();
  if (extension === '.txt') {
    return parseTxt(sourcePath, await readFile(sourcePath));
  }
  if (extension === '.epub') {
    return parseEpub(sourcePath, await readFile(sourcePath));
  }
  throw new BookParseError('仅支持 TXT 和 EPUB 文件');
}

export function parseTxt(sourcePath: string, bytes: Uint8Array): Book {
  try {
    let text = decodeTxtBytes(bytes);
    text = text.replace(/\r\n/g, '\n').replace(/\r/g, '\n').replace(/\0/g, '').trim();
    if (text.length === 0) {
      throw new BookParseError('TXT 文件没有可显示的文字');
    }
    return makeBook(sourcePath, path.basename(sourcePath, path.extname(sourcePath)), splitTxtChapters(text));
  } catch (error) {
    if (error instanceof BookParseError) {
      throw error;
    }
    throw new BookParseError(`无法读取 TXT 文件：${errorMessage(error)}`, { cause: error });
  }
}

function decodeTxtBytes(bytes: Uint8Array): string {
  if (bytes.length >= 3 && bytes[0] === 0xef && bytes[1] === 0xbb && bytes[2] === 0xbf) {
    return new TextDecoder('utf-8', { fatal: false }).decode(bytes.subarray(3));
  }
  if (bytes.length >= 2 && bytes[0] === 0xff && bytes[1] === 0xfe) {
    return new TextDecoder('utf-16le', { fatal: false }).decode(bytes.subarray(2));
  }
  if (bytes.length >= 2 && bytes[0] === 0xfe && bytes[1] === 0xff) {
    return new TextDecoder('utf-16be', { fatal: false }).decode(bytes.subarray(2));
  }
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes);
  } catch {
    try {
      return new TextDecoder('gb18030', { fatal: true }).decode(bytes);
    } catch {
      const utf8 = new TextDecoder('utf-8', { fatal: false }).decode(bytes);
      const gb = new TextDecoder('gb18030', { fatal: false }).decode(bytes);
      const utf8Replacements = countReplacements(utf8);
      const gbReplacements = countReplacements(gb);
      let nonAsciiBytes = 0;
      for (let i = 0; i < bytes.length; i += 1) {
        if ((bytes[i] & 0x80) !== 0) {
          nonAsciiBytes += 1;
        }
      }
      if (utf8Replacements <= gbReplacements
        || (nonAsciiBytes > 0 && utf8Replacements * 20 < nonAsciiBytes)) {
        return utf8;
      }
      return gb;
    }
  }
}

function countReplacements(value: string): number {
  let count = 0;
  for (let i = 0; i < value.length; i += 1) {
    if (value.charCodeAt(i) === 0xfffd) {
      count += 1;
    }
  }
  return count;
}

export function parseEpub(sourcePath: string, bytes: Uint8Array): Book {
  try {
    const archive = new ZipArchive(Buffer.from(bytes));
    const packagePath = findPackagePath(archive);
    const document = readPackageDocument(archive.readText(packagePath));
    const chapters = readChapters(archive, packagePath, document);
    if (chapters.length === 0) {
      throw new BookParseError('EPUB 的阅读顺序中没有可显示的 XHTML 文字');
    }
    const fallback = path.basename(sourcePath, path.extname(sourcePath));
    return makeBook(sourcePath, document.title.trim() || fallback, chapters);
  } catch (error) {
    if (error instanceof BookParseError) {
      throw error;
    }
    throw new BookParseError(`无法解析 EPUB：${errorMessage(error)}`, { cause: error });
  }
}

function makeBook(sourcePath: string, title: string, chapters: readonly Chapter[]): Book {
  if (chapters.length === 0) {
    throw new BookParseError('电子书没有可显示的章节');
  }
  const normalizedPath = path.resolve(sourcePath);
  const id = createHash('sha256').update(normalizedPath.toLowerCase(), 'utf8').digest('hex').slice(0, 24);
  return {
    id,
    title: title.trim() || '未命名',
    sourcePath: normalizedPath,
    chapters: chapters.map((chapter) => ({
      title: chapter.title.trim() || '正文',
      content: chapter.content.trim(),
    })),
  };
}

function splitTxtChapters(text: string): readonly Chapter[] {
  const headings: Array<{ start: number; end: number; title: string }> = [];
  CHAPTER_HEADING.lastIndex = 0;
  for (let match = CHAPTER_HEADING.exec(text); match; match = CHAPTER_HEADING.exec(text)) {
    headings.push({ start: match.index, end: match.index + match[0].length, title: match[1].trim() });
  }
  if (headings.length === 0) {
    return [{ title: '正文', content: text }];
  }
  const chapters: Chapter[] = [];
  const preface = text.slice(0, headings[0].start).trim();
  if (preface.length > 0) {
    chapters.push({ title: '序章', content: preface });
  }
  for (let index = 0; index < headings.length; index += 1) {
    const heading = headings[index];
    const end = headings[index + 1]?.start ?? text.length;
    chapters.push({ title: heading.title, content: text.slice(heading.end, end).trim() });
  }
  return chapters;
}

interface PackageDocument {
  readonly title: string;
  readonly manifest: ReadonlyMap<string, ManifestItem>;
  readonly spine: readonly string[];
}

interface ManifestItem {
  readonly id: string;
  readonly href: string;
  readonly mediaType: string;
}

function findPackagePath(archive: ZipArchive): string {
  if (archive.has('META-INF/container.xml')) {
    const container = archive.readText('META-INF/container.xml');
    const rootfile = /<(?:[\w.-]+:)?rootfile\b([^>]*)>/i.exec(container);
    const fullPath = rootfile ? attributes(rootfile[1]).get('full-path') : undefined;
    if (fullPath?.trim()) {
      return normalizeZipPath(fullPath.trim());
    }
  }
  const fallback = archive.listPaths().find((entry) => entry.toLowerCase().endsWith('.opf'));
  if (!fallback) {
    throw new BookParseError('EPUB 中找不到 OPF package 文档');
  }
  return fallback;
}

function readPackageDocument(xml: string): PackageDocument {
  const manifest = new Map<string, ManifestItem>();
  const spine: string[] = [];
  const titleMatch = /<(?:[\w.-]+:)?title\b[^>]*>([\s\S]*?)<\/(?:[\w.-]+:)?title\s*>/i.exec(xml);
  const title = titleMatch ? textFromMarkup(titleMatch[1]) : '';

  const itemPattern = /<(?:[\w.-]+:)?item\b([^>]*)\/?\s*>/gi;
  for (let match = itemPattern.exec(xml); match; match = itemPattern.exec(xml)) {
    const values = attributes(match[1]);
    const id = values.get('id');
    const href = values.get('href');
    if (id && href) {
      manifest.set(id, { id, href, mediaType: values.get('media-type') ?? '' });
    }
  }
  const itemRefPattern = /<(?:[\w.-]+:)?itemref\b([^>]*)\/?\s*>/gi;
  for (let match = itemRefPattern.exec(xml); match; match = itemRefPattern.exec(xml)) {
    const idref = attributes(match[1]).get('idref');
    if (idref) {
      spine.push(idref);
    }
  }
  return { title, manifest, spine };
}

function readChapters(archive: ZipArchive, packagePath: string, document: PackageDocument): readonly Chapter[] {
  const ordered = document.spine
    .map((id) => document.manifest.get(id))
    .filter((item): item is ManifestItem => item !== undefined && isHtml(item));
  const items = ordered.length > 0 ? ordered : [...document.manifest.values()].filter(isHtml);
  const chapters: Chapter[] = [];
  for (const item of items) {
    const entryPath = resolveRelativeZipPath(packagePath, item.href);
    if (!archive.has(entryPath)) {
      continue;
    }
    const extracted = extractHtml(archive.readText(entryPath));
    if (extracted.text.trim().length > 0) {
      chapters.push({
        title: extracted.title.trim() || path.posix.basename(entryPath, path.posix.extname(entryPath)),
        content: extracted.text,
      });
    }
  }
  return chapters;
}

function isHtml(item: ManifestItem): boolean {
  const type = item.mediaType.toLowerCase();
  const itemPath = item.href.toLowerCase();
  return type.includes('html') || /\.x?html?$/.test(itemPath);
}

function resolveRelativeZipPath(packagePath: string, href: string): string {
  const withoutFragment = href.split(/[?#]/, 1)[0];
  let decoded: string;
  try {
    decoded = decodeURIComponent(withoutFragment);
  } catch {
    decoded = withoutFragment;
  }
  const parent = packagePath.includes('/') ? packagePath.slice(0, packagePath.lastIndexOf('/') + 1) : '';
  return normalizeZipPath(parent + decoded);
}

function extractHtml(html: string): { title: string; text: string } {
  let content = html.replace(/<!--[\s\S]*?-->/g, '');
  // XHTML elements may close themselves. Resolve those first, or they would pair with a later end tag below.
  content = content.replace(/<(?:head|script|style|noscript|svg|rt|rp)\b[^>]*\/>/gi, '');
  content = content.replace(/<(h[1-3])\b[^>]*\/>/gi, '<$1></$1>');
  content = content.replace(/<(head|script|style|noscript|svg|rt|rp)\b[^>]*>[\s\S]*?<\/\1\s*>/gi, '');
  const headingPattern = /<h[1-3]\b[^>]*>([\s\S]*?)<\/h[1-3]\s*>/i;
  const heading = headingPattern.exec(content);
  const title = heading ? textFromMarkup(heading[1]) : '';
  if (heading) {
    content = content.slice(0, heading.index) + '\n' + content.slice(heading.index + heading[0].length);
  }
  const blockPattern = new RegExp(`</?(?:${BLOCK_TAGS})\\b[^>]*>`, 'gi');
  content = content
    .replace(blockPattern, '\n')
    .replace(/<[^>]+>/g, '');
  const text = decodeEntities(content)
    .replace(/[ \t\f\v\u00a0]+\n/g, '\n')
    .replace(/\n[ \t\f\v\u00a0]+/g, '\n')
    .replace(/[ \t\f\v\u00a0]{2,}/g, ' ')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
  return { title, text };
}

function attributes(source: string): Map<string, string> {
  const result = new Map<string, string>();
  const pattern = /([:\w.-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;
  for (let match = pattern.exec(source); match; match = pattern.exec(source)) {
    result.set(match[1].toLowerCase(), decodeEntities(match[2] ?? match[3] ?? ''));
  }
  return result;
}

function textFromMarkup(value: string): string {
  return decodeEntities(value.replace(/<[^>]+>/g, '')).replace(/\s+/g, ' ').trim();
}

const NAMED_HTML_ENTITIES: Readonly<Record<string, string>> = {
  amp: '&',
  apos: "'",
  gt: '>',
  lt: '<',
  nbsp: '\u00a0',
  quot: '"',
  mdash: '\u2014',
  ndash: '\u2013',
  hellip: '\u2026',
  ldquo: '\u201c',
  rdquo: '\u201d',
  lsquo: '\u2018',
  rsquo: '\u2019',
  laquo: '\u00ab',
  raquo: '\u00bb',
  copy: '\u00a9',
  reg: '\u00ae',
  trade: '\u2122',
  bull: '\u2022',
  middot: '\u00b7',
  times: '\u00d7',
  divide: '\u00f7',
  ensp: '\u2002',
  emsp: '\u2003',
  thinsp: '\u2009',
  deg: '\u00b0',
  plusmn: '\u00b1',
  sect: '\u00a7',
  para: '\u00b6',
  shy: '',
  zwj: '\u200d',
  zwnj: '\u200c',
};

function decodeEntities(value: string): string {
  return value.replace(/&(#x[0-9a-f]+|#[0-9]+|[a-z][a-z0-9]+);/gi, (match, entity: string) => {
    if (entity.startsWith('#x') || entity.startsWith('#X')) {
      const codePoint = Number.parseInt(entity.slice(2), 16);
      return validCodePoint(codePoint) ? String.fromCodePoint(codePoint) : match;
    }
    if (entity.startsWith('#')) {
      const codePoint = Number.parseInt(entity.slice(1), 10);
      return validCodePoint(codePoint) ? String.fromCodePoint(codePoint) : match;
    }
    return NAMED_HTML_ENTITIES[entity.toLowerCase()] ?? match;
  });
}

function validCodePoint(value: number): boolean {
  return Number.isInteger(value) && value >= 0 && value <= 0x10ffff && !(value >= 0xd800 && value <= 0xdfff);
}

function errorMessage(error: unknown): string {
  return error instanceof Error ? error.message : String(error);
}
