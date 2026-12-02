import { MAX_EXTRACTED_LINKS, MAX_TEXT, normalizeLink } from './resumeImport';
import type { ExtractedResume } from './resumeImport';

const DOC = 'word/document.xml';
const RELS = 'word/_rels/document.xml.rels';
const XML_LIMIT = 2 * 1024 * 1024;
const ENTRY_LIMIT = 512;
const WORD_NS = new Set(['http://schemas.openxmlformats.org/wordprocessingml/2006/main', 'http://purl.oclc.org/ooxml/wordprocessingml/main']);
const REL_NS = 'http://schemas.openxmlformats.org/package/2006/relationships';
const REL_TYPES = new Set(['http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink', 'http://purl.oclc.org/ooxml/officeDocument/relationships/hyperlink']);
const decoder = new TextDecoder('utf-8', { fatal: true });
const invalid = () => new Error('This DOCX could not be read. Try a standard, unencrypted DOCX or a text-based PDF.');

type Part = { offset: number; length: number; size: number; method: number; flags: number };

// Read only explicitly named XML parts. Never inflate the whole archive or follow external relationships.
function partsIn(zip: DataView, bytes: Uint8Array<ArrayBuffer>) {
  let end = zip.byteLength - 22;
  const boundary = Math.max(0, end - 0xffff);
  while (end >= boundary && !(zip.getUint32(end, true) === 0x06054b50 && end + 22 + zip.getUint16(end + 20, true) === zip.byteLength)) end--;
  if (end < boundary) throw invalid();
  const count = zip.getUint16(end + 10, true);
  const size = zip.getUint32(end + 12, true);
  let offset = zip.getUint32(end + 16, true);
  const limit = offset + size;
  if (zip.getUint32(end + 4, true) !== 0 || zip.getUint16(end + 8, true) !== count
    || count > ENTRY_LIMIT || limit !== end) throw invalid();
  const parts = new Map<string, Part>();
  for (let i = 0; i < count; i++) {
    if (offset + 46 > limit || zip.getUint32(offset, true) !== 0x02014b50) throw invalid();
    const nameLength = zip.getUint16(offset + 28, true);
    const next = offset + 46 + nameLength + zip.getUint16(offset + 30, true) + zip.getUint16(offset + 32, true);
    if (next > limit) throw invalid();
    const name = bytes.subarray(offset + 46, offset + 46 + nameLength);
    // Compare only ASCII names of interest; other parts may use a legacy filename encoding.
    for (const target of [DOC, RELS]) {
      if (name.length !== target.length || !name.every((byte, index) => byte === target.charCodeAt(index))) continue;
      const entry: Part = { offset: zip.getUint32(offset + 42, true), length: zip.getUint32(offset + 20, true),
        size: zip.getUint32(offset + 24, true), method: zip.getUint16(offset + 10, true), flags: zip.getUint16(offset + 8, true) };
      if (parts.has(target) || entry.offset >= limit - size || zip.getUint16(offset + 34, true) !== 0) throw invalid();
      parts.set(target, entry);
    }
    offset = next;
  }
  if (offset !== limit || !parts.has(DOC)) throw invalid();
  return { parts, centralOffset: limit - size };
}

async function readPart(part: Part, name: string, zip: DataView, bytes: Uint8Array<ArrayBuffer>, centralOffset: number) {
  const { offset, length, size, method, flags } = part;
  if (size > XML_LIMIT || length > XML_LIMIT || (flags & 0x2041) || (method !== 0 && method !== 8)
    || offset + 30 > centralOffset || zip.getUint32(offset, true) !== 0x04034b50
    || zip.getUint16(offset + 6, true) !== flags || zip.getUint16(offset + 8, true) !== method) throw invalid();
  const nameLength = zip.getUint16(offset + 26, true);
  const start = offset + 30 + nameLength + zip.getUint16(offset + 28, true);
  if (nameLength !== name.length || start + length > centralOffset
    || !bytes.subarray(offset + 30, offset + 30 + nameLength).every((byte, index) => byte === name.charCodeAt(index))) throw invalid();
  const payload = bytes.subarray(start, start + length);
  let xml: string;
  if (method === 0) {
    if (payload.length !== size) throw invalid();
    xml = decoder.decode(payload);
  } else {
    const reader = new Blob([payload]).stream().pipeThrough(new DecompressionStream('deflate-raw')).getReader();
    let seen = 0;
    xml = '';
    const streamDecoder = new TextDecoder('utf-8', { fatal: true });
    try {
      while (true) {
        const { value, done } = await reader.read();
        if (done) break;
        seen += value.byteLength;
        if (seen > size) throw invalid();
        xml += streamDecoder.decode(value, { stream: true });
      }
      if (seen !== size) throw invalid();
      xml += streamDecoder.decode();
    } finally { await reader.cancel().catch(() => {}); }
  }
  if (/<!\s*(?:DOCTYPE|ENTITY)\b/i.test(xml)) throw invalid();
  const parsed = new DOMParser().parseFromString(xml, 'application/xml');
  if (parsed.getElementsByTagNameNS('*', 'parsererror').length) throw invalid();
  return parsed;
}

export async function extractDocx(buffer: ArrayBuffer): Promise<ExtractedResume> {
  try {
    const zip = new DataView(buffer);
    const bytes = new Uint8Array(buffer);
    const { parts, centralOffset } = partsIn(zip, bytes);
    const doc = await readPart(parts.get(DOC)!, DOC, zip, bytes, centralOffset);
    const { localName, namespaceURI } = doc.documentElement;
    if (localName !== 'document' || !namespaceURI || !WORD_NS.has(namespaceURI)) throw invalid();
    const chunks: string[] = [];
    let length = 0;
    const walker = doc.createTreeWalker(doc.documentElement, NodeFilter.SHOW_ELEMENT);
    for (let node = walker.nextNode(); node && length < MAX_TEXT; node = walker.nextNode()) {
      const element = node as Element;
      if (element.namespaceURI !== namespaceURI) continue;
      const text = element.localName === 't' ? (element.textContent ?? '')
        : ['p', 'br', 'cr'].includes(element.localName) ? '\n' : element.localName === 'tab' ? ' ' : '';
      if (text) { chunks.push(text.slice(0, MAX_TEXT - length)); length += text.length; }
    }
    const links = new Set<string>();
    const relationship = parts.get(RELS);
    if (relationship) {
      const rels = await readPart(relationship, RELS, zip, bytes, centralOffset);
      const ids = new Set(Array.from(doc.getElementsByTagNameNS(namespaceURI, 'hyperlink'), (link) =>
        link.getAttributeNS('http://schemas.openxmlformats.org/officeDocument/2006/relationships', 'id')
        ?? link.getAttributeNS('http://purl.oclc.org/ooxml/officeDocument/relationships', 'id')));
      for (const link of rels.getElementsByTagNameNS(REL_NS, 'Relationship')) {
        const url = normalizeLink(link.getAttribute('Target') ?? '');
        if (url && link.getAttribute('TargetMode') === 'External' && REL_TYPES.has(link.getAttribute('Type') ?? '')
          && ids.has(link.getAttribute('Id')) && link.hasAttribute('Id')) links.add(url);
        if (links.size === MAX_EXTRACTED_LINKS) break;
      }
    }
    return { text: chunks.join('').trim(), links: [...links] };
  } catch { throw invalid(); }
}
