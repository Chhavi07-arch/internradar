import { MAX_FILE_BYTES } from './resumeImport';

export async function extractResume(file: File) {
  const extension = /\.(pdf|docx)$/i.exec(file.name)?.[1].toLowerCase();
  if (!extension) throw new Error('Choose a PDF or DOCX file. Older .doc files are not supported.');
  if (!file.size || file.size > MAX_FILE_BYTES) throw new Error('Choose a nonempty file no larger than 8 MB.');
  const data = await file.arrayBuffer();
  const header = new TextDecoder().decode(data.slice(0, 1024));
  if (extension === 'pdf' && !header.includes('%PDF-')) throw new Error('The file does not appear to be a PDF.');
  if (extension === 'docx' && !header.startsWith('PK\x03\x04')) throw new Error('The file does not appear to be a standard DOCX.');
  return extension === 'pdf' ? (await import('./resumePdf')).extractPdf(data) : (await import('./resumeDocx')).extractDocx(data);
}
