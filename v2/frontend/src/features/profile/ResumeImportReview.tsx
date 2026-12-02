import { useState } from 'react';
import { FileUpIcon, ShieldCheckIcon } from 'lucide-react';

import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/textarea';
import { mutate, requestFailure, RequestError, useResource } from '@/lib/api';
import { extractResume } from './extractResume';
import { PortfolioEditor, type Portfolio } from './PortfolioEditor';
import { emptyFacts, factFields, factLength, factLines, MAX_FACTS, suggestFacts, suggestedLinks, type Facts } from './resumeImport';

const factsPath = '/api/resume/facts';
const portfolioPath = '/api/profile/portfolio';
const fieldLabels = { education: 'Education', skills: 'Skills', projects: 'Projects', experience: 'Experience' };
const asText = (facts: Facts) => Object.fromEntries(factFields.map((field) => [field, facts[field].join('\n')])) as Record<keyof Facts, string>;

export function ResumeImportReview() {
  const facts = useResource<Facts>(factsPath);
  const portfolio = useResource<Portfolio>(portfolioPath);
  const [reading, setReading] = useState(false);
  const [fileName, setFileName] = useState('');
  const [readError, setReadError] = useState('');
  const [readNotice, setReadNotice] = useState('');
  const [imports, setImports] = useState({ id: 0, facts: emptyFacts(), links: [] as string[] });

  async function read(file: File) {
    setReading(true);
    setFileName(file.name);
    setReadError('');
    setReadNotice('');
    try {
      const result = await extractResume(file);
      if (!result.text && !result.links.length) {
        setReadError('No selectable text or links were found. Scanned images are not supported. Try a text-based PDF or DOCX, or enter your facts below.');
        return;
      }
      const facts = suggestFacts(result.text);
      const links = suggestedLinks(result);
      const count = factFields.reduce((sum, field) => sum + facts[field].length, 0);
      if (!count && !links.length) {
        setReadNotice('No supported résumé headings or links were recognized. You can still add facts and links by hand.');
        return;
      }
      setImports((previous) => ({ id: previous.id + 1, facts, links }));
      setReadNotice(`Found ${count} suggested ${count === 1 ? 'fact' : 'facts'} and ${links.length} ${links.length === 1 ? 'link' : 'links'}. Review the entries below. Nothing has been saved.`);
    } catch (error) {
      // Do not reveal parser internals that might contain document content.
      const message = error instanceof Error && /^(Choose |The file does not appear |This DOCX |This PDF |Password-protected )/.test(error.message)
        ? error.message : 'This file could not be read. Try a text-based PDF or a standard DOCX, or enter your facts below.';
      setReadError(message);
    } finally { setReading(false); }
  }

  return <div className="grid gap-5">
    <div className="grid gap-3 rounded-lg border bg-card p-4 sm:p-5">
      <label htmlFor="profile-resume-file" className="flex items-center gap-2 text-sm font-medium"><FileUpIcon className="size-4" aria-hidden /> Choose a résumé file</label>
      <input id="profile-resume-file" type="file" accept=".pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        aria-describedby="profile-resume-file-help" disabled={reading} className="max-w-full text-sm file:mr-3 file:rounded-md file:border file:bg-background file:px-3 file:py-1.5 file:text-sm file:font-medium disabled:opacity-50"
        onChange={(event) => {
          const file = event.currentTarget.files?.[0];
          event.currentTarget.value = '';
          if (file) void read(file);
        }} />
      <p id="profile-resume-file-help" className="flex items-start gap-1.5 text-sm text-muted-foreground">
        <ShieldCheckIcon className="mt-0.5 size-4 shrink-0" aria-hidden /> PDF or DOCX, up to 8 MB. The file stays in this browser; only the facts and links you save are sent to InternRadar.
      </p>
      {fileName && <p className="break-all text-sm text-muted-foreground">Selected file: {fileName}</p>}
      {reading && <p role="status" className="text-sm">Reading your résumé in this browser…</p>}
      {readError && <p role="alert" className="text-sm text-destructive">{readError}</p>}
      {readNotice && <p role="status" className="text-sm">{readNotice}</p>}
    </div>
    {facts.state.status === 'loading' && <p role="status" className="text-sm">Loading your confirmed résumé facts…</p>}
    {facts.state.status === 'error' && <ResourceError message={requestFailure('Could not load your confirmed résumé facts.', facts.state.error)} onRetry={facts.retry} />}
    {facts.state.status === 'ready' && <FactsEditor initial={facts.state.data} imports={imports.facts} importId={imports.id} reading={reading} />}
    {portfolio.state.status === 'loading' && <p role="status" className="text-sm">Loading your portfolio…</p>}
    {portfolio.state.status === 'error' && <ResourceError message={requestFailure('Could not load your portfolio.', portfolio.state.error)} onRetry={portfolio.retry} />}
    {portfolio.state.status === 'ready' && <PortfolioEditor initial={portfolio.state.data} importedLinks={imports.links} importId={imports.id} reading={reading} />}
  </div>;
}

function ResourceError({ message, onRetry }: { message: string; onRetry: () => void }) {
  return <div className="grid gap-2 rounded-lg border bg-card p-4">
    <p role="alert" className="text-sm text-destructive">{message}</p>
    <Button variant="outline" size="sm" className="justify-self-start" onClick={onRetry}>Retry</Button>
  </div>;
}

function FactsEditor({ initial, imports, importId, reading }: { initial: Facts; imports: Facts; importId: number; reading: boolean }) {
  const [saved, setSaved] = useState(asText(initial));
  const [draft, setDraft] = useState(saved);
  const [lastImport, setLastImport] = useState(0);
  const [confirmed, setConfirmed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  if (lastImport !== importId) {
    setLastImport(importId);
    setConfirmed(false);
    setError('');
    setNotice('');
    setDraft(Object.fromEntries(factFields.map((field) => [field, [...new Set([...factLines(draft[field]), ...imports[field]])].join('\n')])) as typeof draft);
  }

  const changed = factFields.some((field) => saved[field] !== draft[field]);
  async function save() {
    if (!confirmed || !changed || busy) return;
    setError('');
    setNotice('');
    const body = Object.fromEntries(factFields.map((field) => [field, factLines(draft[field])])) as Facts;
    for (const field of factFields) {
      const lines = body[field];
      if (lines.length > MAX_FACTS || lines.some((line) => line.length > factLength(field) || /[\x00-\x08\x0a-\x1f\x7f-\x9f\u2028\u2029]/u.test(line))) {
        setError(`${fieldLabels[field]} can have up to ${MAX_FACTS} entries, each on one line and at most ${factLength(field)} characters.`);
        return;
      }
    }
    setBusy(true);
    try {
      const document = await (await mutate(factsPath, 'PUT', body)).json() as Facts;
      setSaved(asText(document));
      setDraft((current) => current === draft ? asText(document) : current);
      setConfirmed(false);
      setNotice('Confirmed résumé facts saved.');
    } catch (failure) {
      setError(failure instanceof RequestError && failure.status === 400 ? 'Could not save. Check the number and length of the facts in each field.' : requestFailure('Could not save your résumé facts.', failure));
    } finally { setBusy(false); }
  }

  return <form className="grid min-w-0 gap-3 rounded-lg border bg-card p-4 sm:p-5" onSubmit={(event) => { event.preventDefault(); void save(); }}>
    <div>
      <h3 className="text-sm font-semibold">Résumé facts</h3>
      <p className="mt-1 text-sm text-muted-foreground">Review each suggested fact. Edit or remove anything inaccurate, and enter one fact per line. These facts are used by résumé tailoring; they don’t change your Discover preferences.</p>
    </div>
    <fieldset disabled={busy || reading} className="grid min-w-0 gap-3 sm:grid-cols-2">
      {factFields.map((field) => <label key={field} className="grid gap-1.5 text-sm font-medium">{fieldLabels[field]}
        <Textarea rows={3} value={draft[field]} onChange={(event) => {
          setDraft({ ...draft, [field]: event.target.value }); setConfirmed(false); setError(''); setNotice('');
        }} />
      </label>)}
      <label className="flex items-start gap-2 text-sm sm:col-span-2"><input type="checkbox" checked={confirmed} disabled={!changed} className="mt-0.5" onChange={(event) => setConfirmed(event.target.checked)} /> I confirm these facts are accurate.</label>
      <div className="flex flex-wrap gap-2 sm:col-span-2">
        <Button type="submit" disabled={!confirmed || !changed || busy || reading}>{busy ? 'Saving…' : 'Save confirmed facts'}</Button>
        {changed && <Button type="button" variant="outline" onClick={() => { setDraft(saved); setConfirmed(false); setError(''); setNotice(''); }}>Discard fact changes</Button>}
      </div>
    </fieldset>
    {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
    {notice && <p role="status" className="text-sm">{notice}</p>}
  </form>;
}
