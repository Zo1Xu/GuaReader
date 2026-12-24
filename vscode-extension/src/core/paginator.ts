import { Book, BookPage, PaginationOptions, TextPosition, clamp } from './model';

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
        const line = normalizeSlice(chapter.content, cursor, end);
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

export function matchingPageIndex(candidates: readonly BookPage[], target: TextPosition): number {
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
  const length = text.length;
  let minimumEnd = length;
  let desiredEnd = length;
  let offset = start;
  let count = 0;

  while (offset < length && count < maximum) {
    if (count === minimum) {
      minimumEnd = offset;
    }
    if (count === desired) {
      desiredEnd = offset;
    }
    const codePoint = text.codePointAt(offset);
    offset += codePoint !== undefined && codePoint > 0xffff ? 2 : 1;
    count += 1;
  }
  if (count === minimum) {
    minimumEnd = offset;
  }
  if (count === desired) {
    desiredEnd = offset;
  }
  const maximumEnd = offset;

  if (offset === length && count <= desired) {
    return length;
  }

  for (let candidate = desiredEnd; candidate >= minimumEnd; candidate -= 1) {
    if (candidate < length && isWhitespaceCode(text.charCodeAt(candidate))) {
      if (visibleCodePointLength(text, start, candidate) >= minimum) {
        return candidate;
      }
      break;
    }
  }
  for (let candidate = desiredEnd; candidate < maximumEnd; candidate += 1) {
    if (isWhitespaceCode(text.charCodeAt(candidate))) {
      return candidate;
    }
  }
  return desiredEnd;
}

function skipWhitespace(text: string, start: number): number {
  let offset = start;
  while (offset < text.length && isWhitespaceCode(text.charCodeAt(offset))) {
    offset += 1;
  }
  return offset;
}

function visibleCodePointLength(text: string, start: number, end: number): number {
  let left = start;
  while (left < end && isWhitespaceCode(text.charCodeAt(left))) {
    left += 1;
  }
  let right = end;
  while (right > left && isWhitespaceCode(text.charCodeAt(right - 1))) {
    right -= 1;
  }
  let count = 0;
  let inWhitespace = false;
  for (let offset = left; offset < right; ) {
    const code = text.charCodeAt(offset);
    if (isWhitespaceCode(code)) {
      if (!inWhitespace) {
        count += 1;
        inWhitespace = true;
      }
      offset += 1;
    } else {
      inWhitespace = false;
      count += 1;
      const codePoint = text.codePointAt(offset);
      offset += codePoint !== undefined && codePoint > 0xffff ? 2 : 1;
    }
  }
  return count;
}

function normalizeSlice(text: string, start: number, end: number): string {
  let left = start;
  while (left < end && isWhitespaceCode(text.charCodeAt(left))) {
    left += 1;
  }
  let right = end;
  while (right > left && isWhitespaceCode(text.charCodeAt(right - 1))) {
    right -= 1;
  }
  if (left >= right) {
    return '';
  }
  let parts: string[] | undefined;
  let segmentStart = left;
  let inWhitespace = false;
  for (let offset = left; offset < right; offset += 1) {
    const code = text.charCodeAt(offset);
    if (isWhitespaceCode(code)) {
      if (!inWhitespace) {
        if (code !== 0x20) {
          if (!parts) {
            parts = [];
          }
          parts.push(text.slice(segmentStart, offset), ' ');
          segmentStart = offset + 1;
        }
        inWhitespace = true;
      } else {
        if (!parts) {
          parts = [text.slice(segmentStart, offset)];
        } else if (segmentStart < offset) {
          parts.push(text.slice(segmentStart, offset));
        }
        segmentStart = offset + 1;
      }
    } else {
      inWhitespace = false;
    }
  }
  if (!parts) {
    return text.slice(left, right);
  }
  if (segmentStart < right) {
    parts.push(text.slice(segmentStart, right));
  }
  return parts.join('');
}

function isWhitespaceCode(code: number): boolean {
  if (code === 0x20 || (code >= 0x09 && code <= 0x0d)) {
    return true;
  }
  if (code < 0xa0) {
    return false;
  }
  return code === 0xa0
    || code === 0x1680
    || (code >= 0x2000 && code <= 0x200a)
    || code === 0x2028
    || code === 0x2029
    || code === 0x202f
    || code === 0x205f
    || code === 0x3000
    || code === 0xfeff;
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
