import { Book, BookPage, PaginationOptions, clamp } from './model';

export function paginate(book: Book, options: PaginationOptions): readonly BookPage[] {
  const minimum = clamp(Math.trunc(options.minimumCharactersPerLine), 8, 120);
  const maximum = clamp(Math.trunc(options.maximumCharactersPerLine), minimum, 120);
  const lineLimit = clamp(Math.trunc(options.linesPerPage), 1, 8);
  const random = seededRandom(`${book.id}:${minimum}:${maximum}:${lineLimit}`);
  const pages: BookPage[] = [];

  for (let chapterIndex = 0; chapterIndex < book.chapters.length; chapterIndex += 1) {
    const chapter = book.chapters[chapterIndex];
    let cursor = skipWhitespace(chapter.content, 0);

    while (cursor < chapter.content.length) {
      const pageStart = cursor;
      let pageEnd = cursor;
      const lines: string[] = [];

      while (cursor < chapter.content.length && lines.length < lineLimit) {
        const desired = minimum === maximum
          ? minimum
          : minimum + Math.floor(random() * (maximum - minimum + 1));
        const end = chooseEnd(chapter.content, cursor, minimum, maximum, desired);
        const line = normalize(chapter.content.slice(cursor, end));
        pageEnd = end;
        cursor = skipWhitespace(chapter.content, end);
        if (line.length > 0) {
          lines.push(line);
        }
      }

      if (lines.length === 0) {
        break;
      }
      pages.push({
        chapterIndex,
        startOffset: pageStart,
        endOffset: pageEnd,
        chapterTitle: chapter.title,
        content: lines.join('\n'),
      });
    }
  }

  if (pages.length === 0) {
    pages.push({
      chapterIndex: 0,
      startOffset: 0,
      endOffset: 0,
      chapterTitle: book.chapters[0]?.title ?? '正文',
      content: '（本章节没有可显示的文字）',
    });
  }
  return pages;
}

export function matchingPageIndex(candidates: readonly BookPage[], target: BookPage): number {
  let nearest = 0;
  for (let index = 0; index < candidates.length; index += 1) {
    const candidate = candidates[index];
    if (candidate.chapterIndex < target.chapterIndex) {
      nearest = index;
      continue;
    }
    if (candidate.chapterIndex > target.chapterIndex) {
      break;
    }
    if (candidate.startOffset <= target.startOffset) {
      nearest = index;
    }
    if (candidate.endOffset > target.startOffset) {
      return index;
    }
  }
  return nearest;
}

function chooseEnd(text: string, start: number, minimum: number, maximum: number, desired: number): number {
  const remaining = codePointLength(text.slice(start));
  if (remaining <= desired) {
    return text.length;
  }

  const minimumEnd = offsetByCodePoints(text, start, Math.min(minimum, remaining));
  const desiredEnd = offsetByCodePoints(text, start, desired);
  const maximumEnd = offsetByCodePoints(text, start, Math.min(maximum, remaining));

  for (let offset = desiredEnd; offset >= minimumEnd; offset -= 1) {
    if (offset < text.length && isWhitespaceAt(text, offset)
      && codePointLength(normalize(text.slice(start, offset))) >= minimum) {
      return offset;
    }
  }
  for (let offset = desiredEnd; offset < maximumEnd; offset += 1) {
    if (isWhitespaceAt(text, offset)) {
      return offset;
    }
  }
  return desiredEnd;
}

function offsetByCodePoints(text: string, start: number, count: number): number {
  let offset = start;
  for (let consumed = 0; consumed < count && offset < text.length; consumed += 1) {
    const codePoint = text.codePointAt(offset);
    offset += codePoint !== undefined && codePoint > 0xffff ? 2 : 1;
  }
  return offset;
}

function skipWhitespace(text: string, start: number): number {
  let offset = start;
  while (offset < text.length && isWhitespaceAt(text, offset)) {
    const codePoint = text.codePointAt(offset);
    offset += codePoint !== undefined && codePoint > 0xffff ? 2 : 1;
  }
  return offset;
}

function isWhitespaceAt(text: string, offset: number): boolean {
  const codePoint = text.codePointAt(offset);
  return codePoint !== undefined && /^\s$/u.test(String.fromCodePoint(codePoint));
}

function normalize(value: string): string {
  return value.replace(/\s+/gu, ' ').trim();
}

function codePointLength(value: string): number {
  return Array.from(value).length;
}

function seededRandom(seed: string): () => number {
  let state = 2166136261;
  for (let index = 0; index < seed.length; index += 1) {
    state ^= seed.charCodeAt(index);
    state = Math.imul(state, 16777619);
  }
  return () => {
    state += 0x6d2b79f5;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}
