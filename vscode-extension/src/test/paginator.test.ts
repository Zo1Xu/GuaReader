import assert from 'node:assert/strict';
import test from 'node:test';
import { Book } from '../core/model';
import { paginate } from '../core/paginator';

test('small pages contain every non-whitespace character exactly once', () => {
  const content = '天地玄黄🌙宇宙洪荒日月盈昃辰宿列张寒来暑往秋收冬藏'.repeat(20);
  const book: Book = {
    id: 'continuous',
    title: '连续阅读',
    sourcePath: 'continuous.txt',
    chapters: [{ title: '正文', content }],
  };
  const options = {
    minimumCharactersPerLine: 8,
    maximumCharactersPerLine: 12,
    linesPerPage: 4,
  };

  const pages = paginate(book, options);
  const reconstructed = pages.map((page) => page.content.replace(/\n/g, '')).join('');

  assert.ok(pages.length > 1);
  assert.equal(reconstructed, content);
  assert.deepEqual(paginate(book, options), pages, 'pagination must remain stable');
  for (let pageIndex = 0; pageIndex < pages.length; pageIndex += 1) {
    const lines = pages[pageIndex].content.split('\n');
    assert.ok(lines.length <= 4);
    for (let lineIndex = 0; lineIndex < lines.length; lineIndex += 1) {
      const finalLine = pageIndex === pages.length - 1 && lineIndex === lines.length - 1;
      const length = Array.from(lines[lineIndex]).length;
      assert.ok(length <= 12);
      if (!finalLine) assert.ok(length >= 8);
    }
  }
});

test('whitespace is normalized without losing words', () => {
  const content = '第一段文字。\n\n第二段文字带有空格。   第三段文字。'.repeat(20);
  const book: Book = {
    id: 'whitespace',
    title: '空白处理',
    sourcePath: 'whitespace.txt',
    chapters: [{ title: '正文', content }],
  };
  const pages = paginate(book, {
    minimumCharactersPerLine: 8,
    maximumCharactersPerLine: 14,
    linesPerPage: 3,
  });

  assert.equal(
    pages.map((page) => page.content).join('').replace(/\s/g, ''),
    content.replace(/\s/g, ''),
  );
});

test('paginates large single chapter in linear time without losing characters', () => {
  const chunk = '天地玄黄🌙宇宙洪荒  hello\tworld\n\n日月盈昃辰宿列张\u3000寒来暑往秋收冬藏。';
  const content = chunk.repeat(20_000);
  const book: Book = {
    id: 'large-chapter',
    title: '大章性能',
    sourcePath: 'large-chapter.txt',
    chapters: [{ title: '正文', content }],
  };

  const startedAt = performance.now();
  const pages = paginate(book, {
    minimumCharactersPerLine: 28,
    maximumCharactersPerLine: 42,
    linesPerPage: 3,
  });
  const elapsedMs = performance.now() - startedAt;

  assert.ok(pages.length > 5_000);
  assert.ok(elapsedMs < 5_000, `Paginating ~800k chars took ${elapsedMs.toFixed(1)}ms`);
  assert.equal(
    pages.map((page) => page.content).join('').replace(/\s/gu, ''),
    content.replace(/\s/gu, ''),
  );
});
