import { useState } from 'react';
import { Button } from '@/components/ui/button';
import { mutate, request, requestFailure, useResource } from '@/lib/api';
import type { Item } from '@/lib/api';

const fields = ['education', 'skills', 'projects', 'experience'] as const;
type Facts = Record<typeof fields[number], string[]>;
type Listing = { id: string; title: string; company: string; url: string };
type Preview = { listing: Listing; text: string; digest: string; evidence: { requirement: string; status: string; matchedSkills: string[] }[] };
type Version = Preview & { id: string; createdAt: string };
type Summary = Pick<Version, 'id' | 'createdAt' | 'listing'>;
const labels = { supported: 'Profile evidence found', not_found: 'Not found in confirmed profile', needs_clarification: 'Needs clarification' } as Record<string, string>;
const split = (text: string) => text.split('\n').map((line) => line.trim()).filter(Boolean);

export function ResumeTailor({ item, requirements }: { item: Item; requirements: string[] }) {
  const facts = useResource<Facts>('/api/resume/facts');
  const versions = useResource<Summary[]>('/api/resume/versions');
  const [requirementsText, setRequirements] = useState(requirements.join('\n'));
  const [preview, setPreview] = useState<Preview | null>(null);
  const [approved, setApproved] = useState<Version | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [confirmed, setConfirmed] = useState(false);
  const [notice, setNotice] = useState('');
  const [opened, setOpened] = useState('');
  const version = useResource<Version>(opened ? `/api/resume/versions/${encodeURIComponent(opened)}` : '/api/resume/versions');
  const payload = { listingId: item.id, requirements: split(requirementsText) };

  async function perform(action: string, operation: () => Promise<void>) {
    setBusy(true);
    setError('');
    setNotice('');
    try { await operation(); }
    catch (failure) { setError(requestFailure(action, failure)); }
    finally { setBusy(false); }
  }

  return (
    <section aria-label="Tailor résumé" className="grid gap-3 rounded-md border p-3 text-sm">
      <h4 className="font-semibold text-foreground">Tailor résumé</h4>
      <p>{item.title} · {item.company}{item.compensation ? ` · ${item.compensation}` : ''}</p>
      <p>Only facts you confirm are used. Drafts are private and are never submitted to employers.</p>
      {facts.state.status === 'loading' && <p role="status">Loading confirmed facts…</p>}
      {facts.state.status === 'error' && <Button variant="outline" onClick={facts.retry}>Retry loading facts</Button>}
      {facts.state.status === 'ready' && <form className="grid gap-3" onSubmit={(event) => {
        event.preventDefault();
        const data = new FormData(event.currentTarget);
        const document = Object.fromEntries(fields.map((field) => [field, split(String(data.get(field) ?? ''))])) as Facts;
        void perform('Could not confirm your facts.', async () => {
          const response = await mutate('/api/resume/facts', 'PUT', document);
          const saved = await response.json() as Facts;
          facts.setState({ status: 'ready', data: saved });
          setConfirmed(false);
          setNotice('Résumé facts confirmed.');
          setPreview(null);
        });
      }}>
        <p>Enter one fact per line. Include only claims you can support.</p>
        {fields.map((field) => <label key={field} className="grid gap-1 capitalize">{field}
          <textarea name={field} rows={2} maxLength={6000} defaultValue={facts.state.status === 'ready' ? facts.state.data[field].join('\n') : ''}
            onChange={() => { setConfirmed(false); setPreview(null); }} className="rounded border bg-surface p-2" />
        </label>)}
        <label className="flex items-center gap-2"><input type="checkbox" checked={confirmed} onChange={(e) => setConfirmed(e.target.checked)} /> I confirm these facts are accurate.</label>
        <Button type="submit" variant="outline" disabled={!confirmed || busy}>Save confirmed facts</Button>
      </form>}
      <label className="grid gap-1">Requirements to compare (optional, one per line)
        <textarea value={requirementsText} rows={3} maxLength={6000} onChange={event => { setRequirements(event.target.value); setPreview(null); }} className="rounded border bg-surface p-2" />
      </label>
      <p>Use explicit requirements from the original posting. A missing match does not establish ineligibility.</p>
      <Button type="button" variant="outline" disabled={busy || facts.state.status !== 'ready'} onClick={() => void perform('Could not preview a draft.', async () => {
        const response = await mutate('/api/resume/preview', 'POST', payload);
        setPreview(await response.json() as Preview);
        setApproved(null);
      })}>Preview draft from confirmed facts</Button>
      {error && <p role="alert" className="text-destructive">{error}</p>}
      {notice && <p role="status">{notice}</p>}
      {preview && <div className="grid gap-2">
        <h5 className="font-semibold">Review exact draft</h5>
        <ul className="grid gap-1">{preview.evidence.map((row, i) => <li key={i}>{row.requirement} — {labels[row.status] ?? 'Needs clarification'}{row.matchedSkills.length ? `: ${row.matchedSkills.join(', ')}` : ''}</li>)}</ul>
        <pre className="whitespace-pre-wrap break-words rounded border bg-surface p-3 text-xs">{preview.text}</pre>
        {!approved && <Button type="button" disabled={busy} onClick={() => void perform('Could not approve this draft.', async () => {
          const response = await mutate('/api/resume/approve', 'POST', { ...payload, digest: preview.digest });
          setApproved(await response.json() as Version);
          versions.refresh();
        })}>Approve this version</Button>}
        {approved && <Download id={approved.id} />}
      </div>}
      <h5 className="font-semibold">Approved versions</h5>
      {versions.state.status === 'loading' && <p role="status">Loading versions…</p>}
      {versions.state.status === 'error' && <Button variant="outline" onClick={versions.retry}>Retry loading versions</Button>}
      {versions.state.status === 'ready' && <ul className="grid gap-1">{versions.state.data.map(entry => (
        <li key={entry.id} className="flex flex-wrap items-center gap-2">
          <button type="button" className="underline" onClick={() => setOpened(entry.id)}>{entry.listing.title} · {new Date(entry.createdAt).toLocaleString()}</button>
          <Download id={entry.id} />
        </li>
      ))}</ul>}
      {opened && version.state.status === 'ready' && version.state.data.id === opened && <pre className="whitespace-pre-wrap break-words rounded border bg-surface p-3 text-xs">{version.state.data.text}</pre>}
    </section>
  );
}

function Download({ id }: { id: string }) {
  const [error, setError] = useState('');
  const [downloading, setDownloading] = useState(false);
  async function download() {
    setError('');
    setDownloading(true);
    try {
      const response = await request(`/api/resume/versions/${encodeURIComponent(id)}/export`);
      if (!response.headers.get('content-type')?.startsWith('text/plain')) throw new Error('Unexpected export format');
      const url = URL.createObjectURL(await response.blob());
      const link = document.createElement('a');
      link.href = url;
      link.download = 'internradar-resume.txt';
      document.body.append(link);
      link.click();
      link.remove();
      window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    } catch (failure) {
      setError(requestFailure('Could not download the approved version.', failure));
    } finally {
      setDownloading(false);
    }
  }
  return <div>
    <button type="button" className="underline" disabled={downloading} onClick={() => void download()}>Download exact version (.txt)</button>
    {error && <p role="alert" className="text-destructive">{error}</p>}
  </div>;
}
