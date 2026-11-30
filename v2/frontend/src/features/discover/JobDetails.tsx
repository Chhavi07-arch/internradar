import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { mutate, requestFailure, useResource } from '@/lib/api';
import type { Item } from '@/lib/api';
import { deadlineDate, isSafeUrl, sourceLabel } from '@/lib/format';
import { ResumeTailor } from './ResumeTailor';

const sections = [
  ['overview', 'Overview'], ['responsibilities', 'Responsibilities'],
  ['requiredQualifications', 'Required qualifications'], ['preferredQualifications', 'Preferred qualifications'],
  ['eligibility', 'Eligibility criteria'],
] as const;
type Context = Record<typeof sections[number][0], string[]>;
type Details = Context & { contextAvailability: 'captured_not_displayed' | 'not_observed'; active: boolean };
type Observation = { kind: string; board: string | null; sourceId: string; url: string | null; lastObservedAt: string; observedActive: boolean; compensation: string[] };

export function JobDetails({ item, remote, startTailoring }: { item: Item; remote: string | null; startTailoring: boolean }) {
  const endpoint = `/api/listings/${encodeURIComponent(item.id)}`;
  const details = useResource<Details>(`${endpoint}/details`);
  const evidence = useResource<Observation[]>(`${endpoint}/evidence`);
  const context = useResource<Context>(`${endpoint}/context`);
  const [tailoring, setTailoring] = useState(startTailoring);
  const [pasting, setPasting] = useState(false);
  const [text, setText] = useState('');
  const [draft, setDraft] = useState<Context | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const saved = context.state.status === 'ready' ? context.state.data : null;
  const published = details.state.status === 'ready' ? details.state.data : null;
  const visible = sections.flatMap(([key, label]) => {
    const privateLines = saved?.[key];
    const lines = privateLines?.length ? privateLines : published?.[key];
    return lines?.length ? [{ key, label, lines, privateContext: !!privateLines?.length }] : [];
  });

  async function submit(extract: boolean) {
    setBusy(true);
    setError('');
    try {
      const response = await mutate(extract ? `${endpoint}/context/extract` : `${endpoint}/context`,
        extract ? 'POST' : 'PUT', extract ? { text } : draft && Object.fromEntries(sections.map(([key]) => [key, draft[key].map(line => line.trim()).filter(Boolean)])));
      const data = await response.json() as Context;
      if (extract) setDraft(data);
      else {
        context.setState({ status: 'ready', data });
        setDraft(null);
        setText('');
        setPasting(false);
      }
    } catch (failure) {
      setError(requestFailure(extract ? 'Could not extract context.' : 'Could not save context.', failure));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="min-h-0 overflow-y-auto p-5 pt-12 sm:p-9 sm:pt-12">
      <header className="grid gap-3 border-b pb-5">
        <p className="text-xs font-medium tracking-widest text-cobalt-text uppercase">Job details</p>
        <h2 className="font-display text-4xl leading-tight break-words">{item.title}</h2>
        <p className="text-sm text-muted-foreground">{[item.company, item.location, remote].filter(Boolean).join(' · ')}</p>
        <p className="text-sm text-muted-foreground">{published?.active === false || !item.active ? 'Closed in the catalogue · ' : ''}{deadlineDate(item.closesOn ?? item.closesAt) ?? 'No deadline captured'}</p>
        <div className="flex flex-wrap items-center gap-3">
          <Button type="button" aria-expanded={tailoring} onClick={() => setTailoring(!tailoring)}>Tailor résumé</Button>
          {isSafeUrl(item.url) && <a className="text-sm text-cobalt-text underline" href={item.url} target="_blank" rel="noopener noreferrer">Open original posting</a>}
        </div>
      </header>
      <div className="grid gap-6 py-5 text-sm">
        {details.state.status === 'loading' && <p role="status">Loading stored job details…</p>}
        {details.state.status === 'error' && <p>Stored details are temporarily unavailable. <button type="button" className="underline" onClick={details.retry}>Retry details</button></p>}
        {context.state.status === 'error' && <p>Private job context could not be loaded. <button type="button" className="underline" onClick={context.retry}>Retry private context</button></p>}
        {published && visible.length === 0 && <p className="rounded-md border p-3 text-muted-foreground">
          {published.contextAvailability === 'captured_not_displayed'
            ? 'The source includes a description that is not displayed here. Open the original posting or paste it below for private review.'
            : 'No description was observed in the catalogue. Open the original posting or paste it below for private review.'}
        </p>}
        {visible.map(({ key, label, lines, privateContext }) => <section key={key} className="grid gap-2">
          <h3 className="font-semibold">{label}{privateContext && <span className="ml-2 text-xs font-normal text-muted-foreground">Private reviewed context</span>}</h3>
          <ul className="list-disc space-y-1 pl-5 text-muted-foreground">{lines.map((line, i) => <li className="break-words" key={i}>{line}</li>)}</ul>
        </section>)}
        <section className="grid gap-3" aria-label="Private job context">
          <div className="flex flex-wrap gap-2">
            <Button type="button" variant="outline" aria-expanded={pasting} onClick={() => setPasting(!pasting)}>Paste job description</Button>
            {saved && visible.some(section => section.privateContext) && <Button type="button" variant="ghost" onClick={() => { setPasting(true); setDraft(saved); }}>Edit saved context</Button>}
          </div>
          {pasting && <div className="grid gap-3 rounded-md border p-3">
            <label className="grid gap-1">Full job description<textarea className="min-h-28 rounded-md border bg-card p-2" value={text} maxLength={20_000} onChange={e => setText(e.target.value)} /></label>
            <p className="text-xs text-muted-foreground">Only the sections you save are retained, privately on your account.</p>
            <Button type="button" variant="outline" disabled={busy || !text.trim()} onClick={() => void submit(true)}>Extract sections for review</Button>
            {draft && <div className="grid gap-3">
              <h3 className="font-semibold">Review extracted evidence</h3>
              {sections.map(([key, label]) => <label key={key} className="grid gap-1">{label}<textarea className="rounded-md border bg-card p-2" rows={2} value={draft[key].join('\n')}
                onChange={e => setDraft({ ...draft, [key]: e.target.value.split('\n') })} /></label>)}
              <Button type="button" disabled={busy} onClick={() => void submit(false)}>Save reviewed job context</Button>
            </div>}
            {error && <p role="alert" className="text-destructive">{error}</p>}
          </div>}
        </section>
        {tailoring && <ResumeTailor key={JSON.stringify(saved?.requiredQualifications ?? []) + JSON.stringify(saved?.eligibility ?? [])} item={item} requirements={saved ? [...saved.requiredQualifications, ...saved.eligibility] : [...(published?.requiredQualifications ?? []), ...(published?.eligibility ?? [])]} />}
        <section className="grid gap-2 border-t pt-4" aria-label="Compensation and sources">
          <h3 className="font-semibold">Compensation and sources</h3>
          {evidence.state.status === 'loading' && <p role="status">Loading source observations…</p>}
          {evidence.state.status === 'error' && <p>Source observations are temporarily unavailable. <button type="button" className="underline" onClick={evidence.retry}>Retry observations</button></p>}
          {evidence.state.status === 'ready' && <>
            {!evidence.state.data.some(row => row.compensation?.length) && <p>Compensation not listed in captured sources.</p>}
            <ul className="grid gap-2 text-muted-foreground">{evidence.state.data.map(row => <li className="break-words" key={`${row.kind}:${row.board}:${row.sourceId}`}>
              <p>{sourceLabel(row.kind)}{row.board ? ` / ${row.board}` : ''} · ID {row.sourceId}</p>
              <p>Last observed <time dateTime={row.lastObservedAt}>{new Date(row.lastObservedAt).toLocaleString()}</time>{!row.observedActive && ' · Historical observation'}</p>
              {row.compensation?.map(pay => <p key={pay}>{pay}</p>)}
              {isSafeUrl(row.url) && <a className="text-cobalt-text underline" href={row.url} target="_blank" rel="noopener noreferrer">Original posting</a>}
            </li>)}</ul>
          </>}
        </section>
      </div>
    </div>
  );
}
