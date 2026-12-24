import assert from 'node:assert/strict';
import test from 'node:test';
import { parseEpub, parseTxt } from '../core/parsers';
import { normalizeZipPath } from '../core/zip';

test('TXT parser recognizes Chinese chapter headings', () => {
  const bytes = Buffer.from('序言文字\n\n第一章 雨夜\n门外正在下雨。\n\n第二章 清晨\n天亮了。', 'utf8');
  const book = parseTxt('C:/books/故事.txt', bytes);

  assert.equal(book.title, '故事');
  assert.equal(book.chapters.length, 3);
  assert.equal(book.chapters[1].title, '第一章 雨夜');
  assert.match(book.chapters[2].content, /天亮了/);
});

test('TXT parser falls back to GB18030', () => {
  const book = parseTxt('C:/books/旧编码.txt', Buffer.from('d6d0cec4', 'hex'));
  assert.equal(book.chapters[0].content, '中文');
});

test('TXT parser decodes UTF-16 BOM, broadened headings, and tolerates corrupted bytes', () => {
  const utf16Text = '楔子 雨夜\n门外下着雨。\n\n【第一章】重逢\n天亮了。\n\n番外一 尾声\n再见。';
  const utf16Bytes = Buffer.concat([Buffer.from([0xff, 0xfe]), Buffer.from(utf16Text, 'utf16le')]);
  const utf16Book = parseTxt('C:/books/记事本.txt', utf16Bytes);
  assert.equal(utf16Book.chapters.length, 3);
  assert.equal(utf16Book.chapters[0].title, '楔子 雨夜');
  assert.equal(utf16Book.chapters[1].title, '【第一章】重逢');
  assert.equal(utf16Book.chapters[2].title, '番外一 尾声');

  const corruptedUtf8 = Buffer.concat([
    Buffer.from('第一章 开始\n这是一段很长的中文正常内容，'.repeat(10), 'utf8'),
    Buffer.from([0xff]),
  ]);
  const recoveredUtf8 = parseTxt('C:/books/损坏.txt', corruptedUtf8);
  assert.match(recoveredUtf8.chapters[0].content, /这是一段很长的中文正常内容/);

  const corruptedGb = Buffer.concat([
    Buffer.from('d6d0cec4'.repeat(5), 'hex'),
    Buffer.from([0xff]),
  ]);
  const recoveredGb = parseTxt('C:/books/损坏gb.txt', corruptedGb);
  assert.match(recoveredGb.chapters[0].content, /中文/);
});

test('EPUB parser follows OPF spine and extracts XHTML text', () => {
  const epub = storedZip(new Map([
    ['META-INF/container.xml', `<?xml version="1.0"?>
      <container xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
        <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
      </container>`],
    ['OEBPS/content.opf', `<?xml version="1.0" encoding="UTF-8"?>
      <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
        <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>雨夜故事</dc:title></metadata>
        <manifest>
          <item id="c1" href="text/chapter1.xhtml" media-type="application/xhtml+xml"/>
          <item id="c2" href="text/chapter2.xhtml" media-type="application/xhtml+xml"/>
        </manifest>
        <spine><itemref idref="c2"/><itemref idref="c1"/></spine>
      </package>`],
    ['OEBPS/text/chapter1.xhtml', '<html><body><h1>第一章</h1><p>第一段文字。</p></body></html>'],
    ['OEBPS/text/chapter2.xhtml', '<html><body><h1>第二章</h1><p>第二段文字。</p></body></html>'],
  ]));

  const book = parseEpub('C:/books/sample.epub', epub);

  assert.equal(book.title, '雨夜故事');
  assert.equal(book.chapters.length, 2);
  assert.equal(book.chapters[0].title, '第二章');
  assert.match(book.chapters[0].content, /第二段文字/);
});

test('EPUB parser strips head title, preserves inline Chinese text, and decodes typography entities', () => {
  const epub = storedZip(new Map([
    ['META-INF/container.xml', `<?xml version="1.0"?>
      <container xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
        <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
      </container>`],
    ['OEBPS/content.opf', `<?xml version="1.0" encoding="UTF-8"?>
      <package xmlns="http://www.idpf.org/opf" version="3.0">
        <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>排版测试</dc:title></metadata>
        <manifest>
          <item id="c1" href="text/chapter1.xhtml" media-type="application/xhtml+xml"/>
        </manifest>
        <spine><itemref idref="c1"/></spine>
      </package>`],
    ['OEBPS/text/chapter1.xhtml', `<html>
      <head><title>不应该出现在正文的标题</title></head>
      <body>
        <h1>第一章 &mdash; 序幕</h1>
        <p><span>你</span><span>好</span><ruby>世界<rt>shijie</rt></ruby>&hellip;</p>
        <p>&ldquo;Hello&rdquo; <em>world</em></p>
      </body>
    </html>`],
  ]));

  const book = parseEpub('C:/books/typo.epub', epub);
  assert.equal(book.chapters[0].title, '第一章 — 序幕');
  assert.doesNotMatch(book.chapters[0].content, /不应该出现在正文的标题/);
  assert.doesNotMatch(book.chapters[0].content, /shijie/);
  assert.match(book.chapters[0].content, /你好世界…/);
  assert.match(book.chapters[0].content, /“Hello” world/);
});

test('EPUB parser keeps chapters whose XHTML uses self-closing tags', () => {
  const epub = storedZip(new Map([
    ['content.opf', `<package>
      <manifest>
        <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
        <item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
      </manifest>
      <spine><itemref idref="c1"/><itemref idref="c2"/></spine>
    </package>`],
    ['c1.xhtml', `<html xmlns="http://www.w3.org/1999/xhtml">
      <head><title/><script src="reader.js"/><style type="text/css"/></head>
      <body><h1>第一章</h1><p>第一段文字。</p></body>
    </html>`],
    ['c2.xhtml', `<html xmlns="http://www.w3.org/1999/xhtml">
      <head><title>第二章</title></head>
      <body>
        <h1 class="ornament"/><p>开头。</p><script src="a.js"/><p>脚本后。</p><noscript/>
        <p>注音<ruby>字<rp/><rt/></ruby>之后。</p><svg/><h2>小节</h2><p>结尾。</p>
        <script>var tag = '<script/>';</script>
      </body>
    </html>`],
  ]));

  const book = parseEpub('C:/books/self-closing.epub', epub);

  assert.equal(book.chapters.length, 2);
  assert.deepEqual(book.chapters[0], { title: '第一章', content: '第一段文字。' });
  assert.equal(
    book.chapters[1].content.replace(/\s*\n\s*/g, '\n'),
    '开头。\n脚本后。\n注音字之后。\n小节\n结尾。',
  );
});

test('EPUB paths cannot escape the archive root', () => {
  assert.throws(() => normalizeZipPath('../../outside.xhtml'), /路径越界/);
});

function storedZip(entries: ReadonlyMap<string, string>): Buffer {
  const localParts: Buffer[] = [];
  const centralParts: Buffer[] = [];
  let localOffset = 0;

  for (const [entryPath, value] of entries) {
    const name = Buffer.from(entryPath, 'utf8');
    const data = Buffer.from(value, 'utf8');
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0x0800, 6);
    local.writeUInt16LE(0, 8);
    local.writeUInt32LE(0, 14);
    local.writeUInt32LE(data.length, 18);
    local.writeUInt32LE(data.length, 22);
    local.writeUInt16LE(name.length, 26);
    localParts.push(local, name, data);

    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0x0800, 8);
    central.writeUInt16LE(0, 10);
    central.writeUInt32LE(0, 16);
    central.writeUInt32LE(data.length, 20);
    central.writeUInt32LE(data.length, 24);
    central.writeUInt16LE(name.length, 28);
    central.writeUInt32LE(localOffset, 42);
    centralParts.push(central, name);
    localOffset += local.length + name.length + data.length;
  }

  const centralDirectory = Buffer.concat(centralParts);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.size, 8);
  end.writeUInt16LE(entries.size, 10);
  end.writeUInt32LE(centralDirectory.length, 12);
  end.writeUInt32LE(localOffset, 16);
  return Buffer.concat([...localParts, centralDirectory, end]);
}
