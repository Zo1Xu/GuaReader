import { inflateRawSync } from 'node:zlib';

const END_OF_CENTRAL_DIRECTORY = 0x06054b50;
const CENTRAL_DIRECTORY_HEADER = 0x02014b50;
const LOCAL_FILE_HEADER = 0x04034b50;
const MAX_ENTRY_SIZE = 64 * 1024 * 1024;

interface ZipEntryRecord {
  readonly path: string;
  readonly flags: number;
  readonly method: number;
  readonly compressedSize: number;
  readonly uncompressedSize: number;
  readonly localHeaderOffset: number;
}

export class ZipArchive {
  private readonly entries = new Map<string, ZipEntryRecord>();

  constructor(private readonly data: Buffer) {
    this.readCentralDirectory();
  }

  listPaths(): readonly string[] {
    return [...this.entries.keys()];
  }

  has(entryPath: string): boolean {
    return this.entries.has(normalizeZipPath(entryPath));
  }

  read(entryPath: string): Buffer {
    const normalized = normalizeZipPath(entryPath);
    const entry = this.entries.get(normalized);
    if (!entry) {
      throw new Error(`EPUB 条目不存在：${normalized}`);
    }
    if ((entry.flags & 0x1) !== 0) {
      throw new Error(`不支持加密的 EPUB 条目：${normalized}`);
    }
    if (entry.uncompressedSize > MAX_ENTRY_SIZE) {
      throw new Error(`EPUB 条目解压后过大：${normalized}`);
    }
    ensureRange(this.data, entry.localHeaderOffset, 30);
    if (this.data.readUInt32LE(entry.localHeaderOffset) !== LOCAL_FILE_HEADER) {
      throw new Error(`EPUB 本地文件头损坏：${normalized}`);
    }
    const nameLength = this.data.readUInt16LE(entry.localHeaderOffset + 26);
    const extraLength = this.data.readUInt16LE(entry.localHeaderOffset + 28);
    const dataOffset = entry.localHeaderOffset + 30 + nameLength + extraLength;
    ensureRange(this.data, dataOffset, entry.compressedSize);
    const compressed = this.data.subarray(dataOffset, dataOffset + entry.compressedSize);
    let result: Buffer;
    if (entry.method === 0) {
      result = Buffer.from(compressed);
    } else if (entry.method === 8) {
      result = inflateRawSync(compressed, { maxOutputLength: MAX_ENTRY_SIZE });
    } else {
      throw new Error(`不支持 EPUB ZIP 压缩方式 ${entry.method}：${normalized}`);
    }
    if (result.length !== entry.uncompressedSize) {
      throw new Error(`EPUB 条目长度校验失败：${normalized}`);
    }
    return result;
  }

  readText(entryPath: string): string {
    return new TextDecoder('utf-8').decode(this.read(entryPath));
  }

  private readCentralDirectory(): void {
    const eocdOffset = findEndOfCentralDirectory(this.data);
    const diskNumber = this.data.readUInt16LE(eocdOffset + 4);
    const centralDisk = this.data.readUInt16LE(eocdOffset + 6);
    if (diskNumber !== 0 || centralDisk !== 0) {
      throw new Error('不支持分卷 EPUB 文件');
    }
    const entryCount = this.data.readUInt16LE(eocdOffset + 10);
    const centralSize = this.data.readUInt32LE(eocdOffset + 12);
    const centralOffset = this.data.readUInt32LE(eocdOffset + 16);
    ensureRange(this.data, centralOffset, centralSize);

    let offset = centralOffset;
    for (let index = 0; index < entryCount; index += 1) {
      ensureRange(this.data, offset, 46);
      if (this.data.readUInt32LE(offset) !== CENTRAL_DIRECTORY_HEADER) {
        throw new Error('EPUB ZIP 中央目录损坏');
      }
      const flags = this.data.readUInt16LE(offset + 8);
      const method = this.data.readUInt16LE(offset + 10);
      const compressedSize = this.data.readUInt32LE(offset + 20);
      const uncompressedSize = this.data.readUInt32LE(offset + 24);
      const nameLength = this.data.readUInt16LE(offset + 28);
      const extraLength = this.data.readUInt16LE(offset + 30);
      const commentLength = this.data.readUInt16LE(offset + 32);
      const localHeaderOffset = this.data.readUInt32LE(offset + 42);
      ensureRange(this.data, offset + 46, nameLength + extraLength + commentLength);
      const rawName = this.data.subarray(offset + 46, offset + 46 + nameLength);
      const decodedName = rawName.toString('utf8');
      const normalized = normalizeZipPath(decodedName);
      if (normalized.length > 0 && !decodedName.endsWith('/')) {
        this.entries.set(normalized, {
          path: normalized,
          flags,
          method,
          compressedSize,
          uncompressedSize,
          localHeaderOffset,
        });
      }
      offset += 46 + nameLength + extraLength + commentLength;
    }
  }
}

export function normalizeZipPath(raw: string): string {
  const parts: string[] = [];
  for (const part of raw.replace(/\\/g, '/').split('/')) {
    if (part.length === 0 || part === '.') {
      continue;
    }
    if (part === '..') {
      if (parts.length === 0) {
        throw new Error(`EPUB 路径越界：${raw}`);
      }
      parts.pop();
      continue;
    }
    parts.push(part);
  }
  return parts.join('/');
}

function findEndOfCentralDirectory(data: Buffer): number {
  const minimumOffset = Math.max(0, data.length - 65_557);
  for (let offset = data.length - 22; offset >= minimumOffset; offset -= 1) {
    if (data.readUInt32LE(offset) === END_OF_CENTRAL_DIRECTORY) {
      ensureRange(data, offset, 22);
      return offset;
    }
  }
  throw new Error('文件不是有效的 EPUB ZIP');
}

function ensureRange(data: Buffer, offset: number, length: number): void {
  if (!Number.isSafeInteger(offset) || !Number.isSafeInteger(length)
    || offset < 0 || length < 0 || offset + length > data.length) {
    throw new Error('EPUB ZIP 条目范围无效');
  }
}
