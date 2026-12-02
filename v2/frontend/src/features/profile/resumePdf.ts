import { getDocument, GlobalWorkerOptions, PasswordResponses } from 'pdfjs-dist';
import workerUrl from 'pdfjs-dist/build/pdf.worker.min.mjs?url';

import { MAX_EXTRACTED_LINKS, MAX_TEXT, normalizeLink } from './resumeImport';
import type { ExtractedResume } from './resumeImport';

const MAX_PAGES = 20;
const TIME_LIMIT_MS = 15_000;

export async function extractPdf(buffer: ArrayBuffer): Promise<ExtractedResume> {
  GlobalWorkerOptions.workerSrc = workerUrl;
  const task = getDocument({ data: buffer, useWasm: false, useWorkerFetch: false, disableFontFace: true, useSystemFonts: false });
  let timer: ReturnType<typeof setTimeout> | undefined;
  let destroy: Promise<void> | undefined;
  const stop = () => destroy ??= task.destroy().catch(() => {});
  const result = new Promise<ExtractedResume>((resolve, reject) => {
    timer = setTimeout(() => { reject(new Error('This PDF took too long to read. Try a smaller or simpler file.')); void stop(); }, TIME_LIMIT_MS);
    task.onPassword = (_updatePassword: (password: string) => void, reason: number) => {
      reject(new Error(reason === PasswordResponses.NEED_PASSWORD ? 'Password-protected PDFs are not supported.' : 'This PDF could not be unlocked.'));
      void stop();
    };
    void (async () => {
      const document = await task.promise;
      if (document.numPages > MAX_PAGES) throw new Error(`Choose a PDF with at most ${MAX_PAGES} pages.`);
      let text = '';
      const links = new Set<string>();
      for (let index = 1; index <= document.numPages && text.length < MAX_TEXT; index++) {
        const page = await document.getPage(index);
        const content = page.streamTextContent().getReader();
        let baseline: number | undefined;
        try {
          while (text.length < MAX_TEXT) {
            const { value, done } = await content.read();
            if (done) break;
            for (const item of value.items) {
              if (!('str' in item)) continue;
              const y = item.transform[5];
              if (baseline !== undefined && Math.abs(baseline - y) > 3 && !text.endsWith('\n')) text += '\n';
              text += item.str.slice(0, Math.max(0, MAX_TEXT - text.length));
              text += item.hasEOL ? '\n' : ' ';
              baseline = y;
              if (text.length >= MAX_TEXT) break;
            }
          }
        } finally { await content.cancel().catch(() => {}); }
        if (links.size < MAX_EXTRACTED_LINKS) {
          for (const annotation of await page.getAnnotations({ intent: 'display' })) {
            if (annotation.subtype !== 'Link' || typeof annotation.url !== 'string') continue;
            const url = normalizeLink(annotation.url);
            if (url) links.add(url);
            if (links.size === MAX_EXTRACTED_LINKS) break;
          }
        }
        text += '\n';
        page.cleanup();
      }
      return { text: text.slice(0, MAX_TEXT).replace(/ +\n/g, '\n').trim(), links: [...links] };
    })().then(resolve, reject);
  });
  try { return await result; }
  finally { clearTimeout(timer); await stop(); }
}
