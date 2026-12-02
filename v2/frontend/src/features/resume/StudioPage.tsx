import { useState } from 'react';
import { PageHeader } from '@/components/PageHeader';
import { Button } from '@/components/ui/button';
import { mutate, request, requestFailure, useResource } from '@/lib/api';
import { href, resumeHref, useResumeJob } from '@/lib/router';

type Snapshot = { id: string; lines: string[]; createdAt: string };
type Draft = { lines: string[]; updatedAt: string; digest: string };
type Project = { repository: string; selected: boolean; eligible: boolean; evidence: { section: string; line: string; technology: string }[] };
type Suggestion = { lines: string[]; projects: Project[]; rewrites: { repository: string; before: string; after: string }[];
  evidence?: { requirement: string; status: string; matchedSkills: string[] }[] };
type Context = { overview: string[]; responsibilities: string[]; requiredQualifications: string[]; preferredQualifications: string[]; eligibility: string[] };

export default function StudioPage() {
  const job = useResumeJob();
  const history = useResource<{id: string; listingId: string; title: string; company: string; createdAt: string}[]>('/api/studio/history');
  return <div className="mx-auto grid max-w-5xl gap-6 px-4 py-8 sm:px-8">
    <PageHeader eyebrow="My workspace" title="Résumé Studio" description="Prepare a role-specific résumé from confirmed evidence, then review and approve it yourself." />
    {job ? <JobStudio key={job} id={job} onApprove={history.refresh} /> : <p>Choose <strong>Tailor résumé</strong> on a listing, or reopen an approved version below.</p>}
    <section className="grid gap-2 border-t pt-4" aria-label="Résumé history">
      <h2 className="font-display text-2xl">Approved versions by job</h2>
      {history.state.status === 'loading' && <p role="status">Loading history…</p>}
      {history.state.status === 'error' && <Button variant="outline" onClick={history.retry}>Retry history</Button>}
      {history.state.status === 'ready' && (history.state.data.length === 0 ? <p>No PDF versions approved yet.</p> : <ul className="grid gap-2">{history.state.data.map(version => <li key={version.id}><a className="text-cobalt-text underline" href={resumeHref(version.listingId)}>{version.title} · {version.company}</a> · {new Date(version.createdAt).toLocaleDateString()}</li>)}</ul>)}
    </section>
    <LegacyHistory />
  </div>;
}

function JobStudio({ id, onApprove }: { id: string; onApprove: () => void }) {
  const listing = `/api/listings/${encodeURIComponent(id)}`;
  const endpoint = `${listing}/studio`;
  const details = useResource<{title: string; company: string; url: string; location?: string}>(`${listing}/details`);
  const context = useResource<Context>(`${listing}/context`);
  const studio = useResource<{draft: Draft | null; history: Snapshot[]}>(endpoint);
  const facts = useResource<Record<string, string[]>>('/api/resume/facts');
  const [text, setText] = useState<string | null>(null);
  const [reviewed, setReviewed] = useState<Draft | null>(null);
  const [suggestion, setSuggestion] = useState<Suggestion | null>(null);
  const [selected, setSelected] = useState<string[]>([]);
  const [opened, setOpened] = useState<Snapshot | null>(null);
  const [progress, setProgress] = useState('');
  const [error, setError] = useState('');
  const [paste, setPaste] = useState('');
  const [candidate, setCandidate] = useState<Context | null>(null);
  const draft = studio.state.status === 'ready' ? studio.state.data.draft : null;
  const value = text ?? draft?.lines.join('\n') ?? '';
  const review = reviewed ?? (text === null ? draft : null);
  const lines = value.split('\n');
  const busy = progress !== '';
  const contextFields = [['overview', 'Overview'], ['responsibilities', 'Responsibilities'], ['requiredQualifications', 'Required qualifications'], ['preferredQualifications', 'Preferred qualifications'], ['eligibility', 'Eligibility']] as const;
  async function work(label: string, fn: () => Promise<void>) {
    setProgress(label); setError('');
    try { await fn(); } catch (e) { setError(requestFailure(`${label} failed.`, e)); }
    finally { setProgress(''); }
  }
  function suggest(override?: string[]) {
    void work('Preparing grounded suggestions', async () => {
      const r = await mutate(`${endpoint}/suggest`, 'POST', override === undefined ? {} : {selectedRepositories: override});
      const next: Suggestion = await r.json();
      setSuggestion(next); setSelected(next.projects.filter(project => project.selected).map(project => project.repository));
      setText(next.lines.join('\n')); setReviewed(null);
    });
  }
  return <section className="grid min-w-0 gap-4 rounded-lg border bg-card p-4 sm:p-6" aria-label="Selected job workspace">
    {details.state.status === 'ready' && <header><h2 className="font-display text-3xl">{details.state.data.title}</h2><p>{details.state.data.company} · {details.state.data.location ?? 'Location not captured'}</p>{/^https?:\/\//.test(details.state.data.url) && <a href={details.state.data.url} target="_blank" rel="noopener noreferrer" className="text-cobalt-text underline">Open original posting</a>}</header>}
    {details.state.status === 'error' && <Button variant="outline" onClick={details.retry}>Retry job details</Button>}
    {facts.state.status === 'ready' && !Object.values(facts.state.data).some(group => group.length) && <a className="text-cobalt-text underline" href={`${href('profile')}?returnJob=${encodeURIComponent(id)}`}>Import or confirm résumé facts in Profile</a>}
    {facts.state.status === 'error' && <Button variant="outline" onClick={facts.retry}>Retry loading confirmed facts</Button>}
    {context.state.status === 'error' && <Button variant="outline" onClick={context.retry}>Retry private context</Button>}
    {context.state.status === 'ready' && <section className="grid gap-2" aria-label="Job context">
      {contextFields.map(([key, label]) => { const entries = context.state.status === 'ready' ? context.state.data[key] : []; return entries.length ? <div key={key}><h3 className="font-semibold">{label}</h3><ul className="list-disc pl-5">{entries.map((line, i) => <li key={i}>{line}</li>)}</ul></div> : null; })}
      {!Object.values(context.state.data).some(group => group.length) && <details className="rounded border p-3">
        <summary>No reviewed job text yet. Paste the original posting.</summary>
        <label className="grid gap-1 py-2">Full job description<textarea className="rounded border bg-surface p-2" rows={5} maxLength={20_000} value={paste} onChange={e => setPaste(e.target.value)} /></label>
        <Button variant="outline" disabled={busy || !paste.trim()} onClick={() => void work('Extracting sections', async () => { const r = await mutate(`${listing}/context/extract`, 'POST', {text: paste}); setCandidate(await r.json()); })}>Extract for review</Button>
        {candidate && <div className="grid gap-2 py-2">{contextFields.map(([key, label]) => <label key={key} className="grid gap-1">{label}<textarea className="rounded border bg-surface p-2" rows={2} value={candidate[key].join('\n')} onChange={e => setCandidate({...candidate, [key]: e.target.value.split('\n')})} /></label>)}
          <Button disabled={busy} onClick={() => void work('Saving reviewed context', async () => { await mutate(`${listing}/context`, 'PUT', Object.fromEntries(contextFields.map(([key]) => [key, candidate[key].map(line => line.trim()).filter(Boolean)]))); context.refresh(); setPaste(''); setCandidate(null); })}>Save reviewed context</Button></div>}
      </details>}
    </section>}
    <p className="text-sm text-muted-foreground">A missing profile match is not an eligibility decision. Generating suggestions does not submit anything.</p>
    <Button disabled={busy || facts.state.status !== 'ready' || context.state.status !== 'ready'} onClick={() => suggest()}>Prepare draft</Button>
    {progress && <p role="status">{progress}…</p>}{error && <p role="alert" className="text-destructive">{error} You can retry the action.</p>}
    {suggestion && <section className="grid gap-2" aria-label="Suggestion evidence">
      {suggestion.evidence?.map((line, i) => <p key={i}>{line.requirement} — {line.status.replaceAll('_', ' ')}{line.matchedSkills.length ? `: ${line.matchedSkills.join(', ')}` : ''}</p>)}
      {!!suggestion.projects.length && <div className="grid gap-2"><h3 className="font-semibold">Project selection</h3>{suggestion.projects.map(project => <label key={project.repository} className="grid gap-1 rounded border p-2"><span><input type="checkbox" checked={selected.includes(project.repository)} disabled={!project.eligible || busy || (selected.length >= 3 && !selected.includes(project.repository))} onChange={e => setSelected(e.target.checked ? [...selected, project.repository] : selected.filter(repo => repo !== project.repository))} /> {project.repository}</span><span className="text-sm text-muted-foreground">{project.evidence.map(row => `${row.technology}: ${row.line}`).join(' · ') || 'No confirmed match to this posting.'}</span></label>)}<Button variant="outline" disabled={busy} onClick={() => suggest(selected)}>Use selected projects</Button></div>}
      {suggestion.rewrites.map((rewrite, i) => <div className="rounded border p-3 text-sm break-words" key={i}><p className="font-semibold">{rewrite.repository}</p><p>Original: {rewrite.before}</p><p>Suggested: {rewrite.after}</p></div>)}
    </section>}
    {(text !== null || draft) && <section className="grid gap-3" aria-label="Draft review">
      <label className="grid gap-1">Edit résumé draft<textarea className="min-h-48 rounded border bg-surface p-3" value={value} disabled={busy} onChange={e => { setText(e.target.value); setReviewed(null); }} /></label>
      <pre className="min-w-0 whitespace-pre-wrap [overflow-wrap:anywhere] rounded border bg-white p-5 font-sans text-sm text-black">{value}</pre>
      <Button variant="outline" disabled={busy || !value.trim()} onClick={() => void work('Saving draft for review', async () => { const r = await mutate(`${endpoint}/draft`, 'PUT', {lines}); const next: Draft = await r.json(); setReviewed(next); setText(next.lines.join('\n')); studio.refresh(); })}>Save draft for review</Button>
      {review && review.lines.join('\n') === value && <Button disabled={busy} onClick={() => void work('Approving PDF', async () => { const r = await mutate(`${endpoint}/snapshots`, 'POST', {lines: review.lines, digest: review.digest}); setOpened(await r.json()); studio.refresh(); onApprove(); })}>Approve exact PDF</Button>}
    </section>}
    {studio.state.status === 'error' && <Button variant="outline" onClick={studio.retry}>Retry draft and history</Button>}
    {studio.state.status === 'ready' && studio.state.data.history.map(version => <button type="button" key={version.id} className="text-left underline" onClick={() => setOpened(version)}>Reopen PDF version · {new Date(version.createdAt).toLocaleString()}</button>)}
    {opened && <section className="grid gap-2" aria-label="Approved version"><pre className="whitespace-pre-wrap break-words">{opened.lines.join('\n')}</pre><Download label="Download approved PDF" url={`${endpoint}/snapshots/${encodeURIComponent(opened.id)}/pdf`} type="application/pdf" filename="internradar-resume.pdf" /></section>}
  </section>;
}

function LegacyHistory() {
  const versions = useResource<{id: string; listing: {title: string}; createdAt: string}[]>('/api/resume/versions');
  if (versions.state.status === 'error') return <Button variant="outline" onClick={versions.retry}>Retry legacy versions</Button>;
  if (versions.state.status !== 'ready' || !versions.state.data.length) return null;
  return <section aria-label="Legacy versions"><h2 className="font-display text-2xl">Earlier TXT versions</h2><ul className="grid gap-3">{versions.state.data.map(version => <li key={version.id}>{version.listing.title} · {new Date(version.createdAt).toLocaleDateString()} <Download label="Download original TXT" url={`/api/resume/versions/${encodeURIComponent(version.id)}/export`} type="text/plain" filename="internradar-resume.txt" /></li>)}</ul></section>;
}

function Download({url, label, type, filename}: {url: string; label: string; type: string; filename: string}) {
  const [error, setError] = useState('');
  return <><Button type="button" variant="outline" onClick={async () => {
    setError('');
    try {
      const r = await request(url); if (!r.headers.get('content-type')?.startsWith(type)) throw new Error('Unexpected export format');
      const objectUrl = URL.createObjectURL(await r.blob()); const a = document.createElement('a'); a.href = objectUrl; a.download = filename; a.click(); window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
    } catch (failure) { setError(requestFailure('Could not download this version.', failure)); }
  }}>{label}</Button>{error && <p role="alert">{error}</p>}</>;
}
