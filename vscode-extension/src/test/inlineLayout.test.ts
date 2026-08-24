import assert from 'node:assert/strict';
import test from 'node:test';
import {
  controlLineAfterContent,
  inlineDecorationMargin,
  layoutInlineContent,
  visualWidth,
} from '../core/inlineLayout';

test('decoration indentation uses a non-collapsible CSS character margin', () => {
  assert.equal(inlineDecorationMargin(5), '0 0 0 5ch');
  assert.equal(inlineDecorationMargin(0), undefined);
});

test('inline layout chooses a compact consecutive window and aligns a virtual comment column', () => {
  const source = [
    'anchor();',
    'aVeryLongSourceLineThatWouldPushReadingTextAway();',
    'anotherLongSourceLineThatWouldPushReadingTextAway();',
    'short();',
    'x();',
    'return;',
  ];

  const layout = layoutInlineContent(source, 0, ['第一行', '第二行', '第三行'], 4);

  assert.deepEqual(layout.map((line) => line.line), [3, 4, 5]);
  const columns = layout.map((line) => visualWidth(source[line.line], 4) + line.padding);
  assert.deepEqual(new Set(columns).size, 1);
});

test('inline layout folds overflow into the last available source line near EOF', () => {
  const layout = layoutInlineContent(['anchor();', 'return;'], 0, ['一', '二', '三'], 4);
  assert.equal(layout.length, 1);
  assert.equal(layout[0].line, 1);
  assert.equal(layout[0].content, '一  │  二  │  三');
});

test('visual width accounts for tabs and full-width CJK characters', () => {
  assert.equal(visualWidth('\tA中文', 4), 9);
});

test('inline controls are anchored on the line after the final reading line', () => {
  const layout = layoutInlineContent(
    ['anchor();', 'short();', 'return;', '', 'next();'],
    0,
    ['第一行', '第二行'],
    4,
  );

  assert.equal(controlLineAfterContent(layout, 5), layout[layout.length - 1].line + 1);
});

test('inline controls fall back to the final document line at EOF', () => {
  const layout = layoutInlineContent(['anchor();', 'return;'], 0, ['正文'], 4);
  assert.equal(controlLineAfterContent(layout, 2), 1);
});
