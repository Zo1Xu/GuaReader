export interface Chapter {
  readonly title: string;
  readonly content: string;
}

export interface Book {
  readonly id: string;
  readonly title: string;
  readonly sourcePath: string;
  readonly chapters: readonly Chapter[];
}

export interface BookPage {
  readonly chapterIndex: number;
  readonly startOffset: number;
  readonly endOffset: number;
  readonly chapterTitle: string;
  readonly content: string;
}

export interface PaginationOptions {
  readonly minimumCharactersPerLine: number;
  readonly maximumCharactersPerLine: number;
  readonly linesPerPage: number;
}

export function clamp(value: number, minimum: number, maximum: number): number {
  return Math.min(maximum, Math.max(minimum, value));
}
