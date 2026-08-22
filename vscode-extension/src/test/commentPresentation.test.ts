import assert from 'node:assert/strict';
import test from 'node:test';
import {
  defaultCommentPresentation,
  detectCommentPresentation,
  resolveThemeCommentStyle,
} from '../core/commentPresentation';

test('detects the exact line-comment marker and spacing on the caret line', () => {
  assert.deepEqual(
    detectCommentPresentation('const timeout = 100; //  slow request', 'typescript'),
    { prefix: '//  ', suffix: '', kind: 'line' },
  );
  assert.deepEqual(
    detectCommentPresentation('    #no separating space', 'python'),
    { prefix: '#', suffix: '', kind: 'line' },
  );
});

test('does not mistake comment markers inside strings for a real comment', () => {
  assert.equal(
    detectCommentPresentation('const url = "https://github.com/596927332/GuaReader";', 'typescript'),
    undefined,
  );
});

test('recognizes block-comment interiors and markup comments', () => {
  assert.deepEqual(
    detectCommentPresentation('     *  response time', 'java'),
    { prefix: '*  ', suffix: '', kind: 'block' },
  );
  assert.deepEqual(
    detectCommentPresentation('<!--  section -->', 'html'),
    { prefix: '<!--  ', suffix: ' -->', kind: 'markup' },
  );
  assert.deepEqual(
    defaultCommentPresentation('scss'),
    { prefix: '/* ', suffix: ' */', kind: 'block' },
  );
  assert.deepEqual(
    detectCommentPresentation('    */', 'java'),
    { prefix: '* ', suffix: '', kind: 'block' },
  );
  assert.equal(detectCommentPresentation('*pointer = value;', 'cpp'), undefined);
});

test('recognizes alternate INI and properties comment markers', () => {
  assert.deepEqual(
    detectCommentPresentation('  # section', 'ini'),
    { prefix: '# ', suffix: '', kind: 'line' },
  );
  assert.deepEqual(
    detectCommentPresentation('!disabled', 'properties'),
    { prefix: '!', suffix: '', kind: 'line' },
  );
});

test('resolves the most specific comment color and font flags from token colors', () => {
  const style = resolveThemeCommentStyle([
    { scope: 'comment', settings: { foreground: '#6A9955', fontStyle: 'italic' } },
    { scope: 'punctuation.definition.comment', settings: { foreground: '#FF0000' } },
    { scope: 'comment.line.double-slash.java', settings: { fontStyle: 'bold underline' } },
  ], {}, 'java', 'line');

  assert.deepEqual(style, {
    color: '#6A9955',
    fontStyle: 'normal',
    fontWeight: 'bold',
    textDecoration: 'underline',
  });
});

test('semantic comment settings override matching TextMate properties', () => {
  const style = resolveThemeCommentStyle([
    { scope: 'comment', settings: { foreground: '#6A9955', fontStyle: 'italic' } },
  ], {
    'comment:java': { foreground: '#123456', italic: false, bold: true },
  }, 'java', 'line');

  assert.deepEqual(style, {
    color: '#123456',
    fontStyle: 'normal',
    fontWeight: 'bold',
    textDecoration: 'none',
  });
});
