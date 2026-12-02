import { spawn } from 'node:child_process';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { deflateRawSync, crc32 } from 'node:zlib';
import assert from 'node:assert/strict';
import { createServer } from 'vite';

function zip(entries) {
  const local = [], directory = [];
  let offset = 0;
  for (const [name, xml, declaredSize] of entries) {
    const filename = Buffer.from(name);
    const data = Buffer.from(xml);
    const compressed = deflateRawSync(data);
    const h = Buffer.alloc(30), d = Buffer.alloc(46);
    h.writeUInt32LE(0x04034b50); d.writeUInt32LE(0x02014b50);
    h.writeUInt16LE(20, 4); d.writeUInt16LE(20, 6);
    h.writeUInt16LE(8, 8); d.writeUInt16LE(8, 10);
    h.writeUInt32LE(crc32(data), 14); d.writeUInt32LE(crc32(data), 16);
    h.writeUInt32LE(compressed.length, 18); d.writeUInt32LE(compressed.length, 20);
    h.writeUInt32LE(declaredSize ?? data.length, 22); d.writeUInt32LE(declaredSize ?? data.length, 24);
    h.writeUInt16LE(filename.length, 26); d.writeUInt16LE(filename.length, 28);
    d.writeUInt32LE(offset, 42);
    local.push(h, filename, compressed); directory.push(d, filename);
    offset += h.length + filename.length + compressed.length;
  }
  const central = Buffer.concat(directory), end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50); end.writeUInt16LE(entries.length, 8); end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(central.length, 12); end.writeUInt32LE(offset, 16);
  return Buffer.concat([...local, central, end]).toString('base64');
}

const documentName = 'word/document.xml';
const doc = '<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><w:body><w:p><w:r><w:t>Education</w:t></w:r></w:p><w:p><w:r><w:t>Example College</w:t></w:r></w:p><w:p><w:hyperlink r:id="r1"><w:r><w:t>Website</w:t></w:r></w:hyperlink></w:p></w:body></w:document>';
const rels = '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="r1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" TargetMode="External" Target="https://example.org/portfolio"/><Relationship Id="unused" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" TargetMode="External" Target="https://example.org/unused"/></Relationships>';
const fixtures = {
  docx: zip([[documentName, doc], ['word/_rels/document.xml.rels', rels]]),
  tooLarge: zip([[documentName, doc, 2 * 1024 * 1024 + 1]]),
  wrongSize: zip([[documentName, doc, 10]]),
  doctype: zip([[documentName, '<!DOCTYPE document>' + doc]]),
};

const stream = 'BT /F1 12 Tf 36 750 Td (Technical Skills) Tj 0 -20 Td (Java, C++) Tj ET';
const objects = [
  '<< /Type /Catalog /Pages 2 0 R >>', '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
  '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> /Annots [6 0 R] >>',
  `<< /Length ${stream.length} >>\nstream\n${stream}\nendstream`, '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
  '<< /Type /Annot /Subtype /Link /Rect [30 700 100 720] /A << /S /URI /URI (https://github.com/sample-user) >> >>',
];
let pdf = '%PDF-1.4\n';
const offsets = objects.map((body, index) => { const offset = pdf.length; pdf += `${index + 1} 0 obj\n${body}\nendobj\n`; return offset; });
pdf += `xref\n0 7\n0000000000 65535 f \n${offsets.map((offset) => String(offset).padStart(10, '0') + ' 00000 n \n').join('')}trailer\n<< /Size 7 /Root 1 0 R >>\nstartxref\n${pdf.length}\n%%EOF`;
fixtures.pdf = Buffer.from(pdf).toString('base64');

const html = `<!doctype html><body><p id="result">PENDING</p><script type="module">
import { extractResume } from '/src/features/profile/extractResume.ts';
import { suggestFacts, suggestedLinks, normalizeLink, githubProfile, linkedInProfile } from '/src/features/profile/resumeImport.ts';
const fixtures = ${JSON.stringify(fixtures)};
const file = (base64, name) => new File([Uint8Array.from(atob(base64), (char) => char.charCodeAt(0))], name);
const equal = (actual, expected) => { if (JSON.stringify(actual) !== JSON.stringify(expected)) throw new Error(JSON.stringify({actual,expected})); };
async function reject(file, message) {
  try { await extractResume(file); } catch (error) { if (error.message.includes(message)) return; throw error; }
  throw new Error('File should have been rejected: ' + file.name);
}
try {
  const extracted = await extractResume(file(fixtures.pdf, 'resume.pdf'));
  equal(suggestFacts(extracted.text).skills, ['Java', 'C++']);
  equal(extracted.links, ['https://github.com/sample-user']);
  const word = await extractResume(file(fixtures.docx, 'resume.docx'));
  equal(suggestFacts(word.text).education[0], 'Example College');
  equal(word.links, ['https://example.org/portfolio']);
  for (const key of ['tooLarge', 'wrongSize', 'doctype']) await reject(file(fixtures[key], key + '.docx'), 'DOCX could not be read');
  await reject(new File(['not a PDF'], 'invalid.pdf'), 'does not appear');
  await reject(new File(['test'], 'legacy.doc'), 'Older .doc');
  equal(suggestFacts('Contact\\nName\\nSkills: Rust, Go\\nSummary\\nDo not infer this').skills, ['Rust', 'Go']);
  equal(suggestedLinks({ text: 'See (https://example.org/a). github.com/sample-user', links: ['https://example.org/a'] }), ['https://example.org/a', 'https://github.com/sample-user']);
  equal(normalizeLink('https://user:secret@example.org'), null);
  equal(normalizeLink('javascript:alert(1)'), null);
  equal(githubProfile('https://github.com/example/project'), null);
  equal(linkedInProfile('https://uk.linkedin.com/in/example/?trk=test'), 'https://www.linkedin.com/in/example');
  document.querySelector('#result').textContent = 'PASS';
} catch (error) { document.querySelector('#result').textContent = error.stack; }
</script></body>`;

const browser = process.env.CHROME_BIN || (process.platform === 'darwin' ? '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' : 'google-chrome');
const temp = await mkdtemp(join(tmpdir(), 'profile-import-test-'));
const vite = await createServer({ server: { host: '127.0.0.1', port: 0 }, plugins: [{
  name: 'synthetic-resume-test', configureServer(server) {
    server.middlewares.use('/__resume_import_test', (_req, res) => { res.setHeader('Content-Type', 'text/html'); res.end(html); });
  },
}] });
try {
  await vite.listen();
  const { port } = vite.httpServer.address();
  const proc = spawn(browser, ['--headless', '--disable-gpu', '--no-first-run', '--disable-background-networking', `--user-data-dir=${temp}`, '--remote-debugging-port=0', `http://127.0.0.1:${port}/__resume_import_test`], { stdio: ['ignore', 'ignore', 'pipe'] });
  let launchError, client;
  proc.on('error', (error) => { launchError = error; });
  const pause = () => new Promise((resolve) => setTimeout(resolve, 100));
  try {
    const deadline = Date.now() + 30_000;
    let tab;
    while (!tab && Date.now() < deadline) {
      if (launchError) throw launchError;
      try {
        const [debugPort] = (await readFile(join(temp, 'DevToolsActivePort'), 'utf8')).split('\n');
        const pages = await (await fetch(`http://127.0.0.1:${debugPort}/json/list`)).json();
        tab = pages.find(({ type, url }) => type === 'page' && url.includes('/__resume_import_test'));
      } catch { /* Chrome is still starting. */ }
      if (!tab) await pause();
    }
    assert.ok(tab, 'Chrome could not open the test page');
    client = new WebSocket(tab.webSocketDebuggerUrl);
    await new Promise((resolve, reject) => {
      client.addEventListener('open', resolve, { once: true });
      client.addEventListener('error', reject, { once: true });
    });
    function evaluate() {
      return new Promise((resolve, reject) => {
        const timer = setTimeout(() => reject(new Error('Chrome did not respond')), 3000);
        client.addEventListener('message', ({ data }) => {
          clearTimeout(timer);
          resolve(JSON.parse(data).result?.result?.value);
        }, { once: true });
        client.send(JSON.stringify({ id: 1, method: 'Runtime.evaluate', params: { expression: 'document.querySelector("#result")?.textContent', returnByValue: true } }));
      });
    }
    let result;
    while (Date.now() < deadline) {
      result = await evaluate();
      if (result && result !== 'PENDING') break;
      await pause();
    }
    assert.equal(result, 'PASS');
  } finally {
    client?.close();
    if (proc.pid && proc.exitCode === null) {
      const closed = new Promise((resolve) => proc.once('close', resolve));
      proc.kill();
      await closed;
    }
  }
  console.log('Browser résumé import checks passed.');
} finally {
  await vite.close();
  await rm(temp, { recursive: true, force: true });
}
