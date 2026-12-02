import { useState } from 'react';

import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Textarea } from '@/components/ui/textarea';
import { mutate, requestFailure, RequestError } from '@/lib/api';
import { factLines, githubProfile, linkedInProfile, normalizeLink } from './resumeImport';

const path = '/api/profile/portfolio';
const MAX_LINKS = 10;
const MAX_PROJECTS = 30;
const MAX_TECHNOLOGIES = 20;

type Project = { repository: string; url: string; fork: boolean; contribution: string; technologies: string[] };
export type Portfolio = { githubUrl: string | null; linkedInUrl: string | null; resumeLinks: string[]; projects: Project[] };
type Repository = Pick<Project, 'repository' | 'url' | 'fork'> & { description: string | null; topics: string[]; language: string | null };
type Draft = { githubUrl: string; linkedInUrl: string; resumeLinks: string; projects: (Omit<Project, 'technologies'> & { technologies: string })[] };

const asDraft = (data: Portfolio): Draft => ({
  githubUrl: data.githubUrl ?? '', linkedInUrl: data.linkedInUrl ?? '', resumeLinks: data.resumeLinks.join('\n'),
  projects: data.projects.map((project) => ({ ...project, technologies: project.technologies.join('\n') })),
});

function applyLinks(current: Draft, links: string[]): Draft {
  const githubUrl = current.githubUrl || links.map(githubProfile).find(Boolean) || '';
  const linkedInUrl = current.linkedInUrl || links.map(linkedInProfile).find(Boolean) || '';
  const extra = links.filter((link) => !githubProfile(link) && !linkedInProfile(link));
  return { ...current, githubUrl, linkedInUrl, resumeLinks: [...new Set([...factLines(current.resumeLinks), ...extra])].join('\n') };
}

export function PortfolioEditor({ initial, importedLinks, importId, reading }: { initial: Portfolio; importedLinks: string[]; importId: number; reading: boolean }) {
  const [saved, setSaved] = useState(() => asDraft(initial));
  const [draft, setDraft] = useState(saved);
  const [lastImport, setLastImport] = useState(0);
  const [busy, setBusy] = useState<'save' | 'github' | null>(null);
  const [results, setResults] = useState<Repository[] | null>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  if (lastImport !== importId) {
    setLastImport(importId);
    setDraft(applyLinks(draft, importedLinks));
    setError('');
    setNotice('');
  }

  const changed = JSON.stringify(draft) !== JSON.stringify(saved);
  function update(next: Draft) {
    if (next.githubUrl !== draft.githubUrl) setResults(null);
    setDraft(next);
    setError('');
    setNotice('');
  }

  async function lookUp() {
    setError('');
    setNotice('');
    const githubUrl = githubProfile(draft.githubUrl);
    if (!githubUrl) {
      setError('Enter an HTTPS GitHub profile URL, for example https://github.com/octocat.');
      return;
    }
    setResults(null);
    setBusy('github');
    try {
      const response = await mutate(`${path}/github`, 'POST', { githubUrl });
      const data = await response.json() as { repositories: Repository[] };
      setResults(data.repositories.filter((entry) => normalizeLink(entry.url) !== null));
    } catch (failure) {
      if (failure instanceof RequestError && [429, 503].includes(failure.status)) setError('GitHub is temporarily unavailable or rate-limited. Try again later; your edits have been kept.');
      else setError(requestFailure('Could not load public GitHub repositories.', failure, 'Check that this GitHub profile exists and is public.'));
    } finally { setBusy(null); }
  }

  async function save() {
    if (!changed || busy || reading) return;
    setError('');
    setNotice('');
    const githubUrl = draft.githubUrl.trim() ? githubProfile(draft.githubUrl) : null;
    const linkedInUrl = draft.linkedInUrl.trim() ? linkedInProfile(draft.linkedInUrl) : null;
    if ((draft.githubUrl.trim() && !githubUrl) || (draft.linkedInUrl.trim() && !linkedInUrl)) {
      setError('Enter valid HTTPS profile URLs for GitHub and LinkedIn, or leave those fields blank.');
      return;
    }
    const resumeLinks: string[] = [];
    for (const line of factLines(draft.resumeLinks)) {
      const url = normalizeLink(line);
      if (!url) { setError('Use full HTTP or HTTPS URLs without embedded credentials, one per line.'); return; }
      if (!resumeLinks.includes(url)) resumeLinks.push(url);
    }
    if (resumeLinks.length > MAX_LINKS) { setError(`Choose at most ${MAX_LINKS} other résumé links.`); return; }
    const projects = draft.projects.map((project) => ({ ...project, technologies: factLines(project.technologies) }));
    if (projects.some(({ technologies }) => technologies.length > MAX_TECHNOLOGIES || technologies.some((value) => value.length > 80))) {
      setError(`Enter up to ${MAX_TECHNOLOGIES} technologies per project, at most 80 characters each.`);
      return;
    }
    setBusy('save');
    try {
      const data = await (await mutate(path, 'PUT', { githubUrl, linkedInUrl, resumeLinks, projects } satisfies Portfolio)).json() as Portfolio;
      const next = asDraft(data);
      setSaved(next);
      setDraft((current) => current === draft ? next : current);
      setNotice('Reviewed portfolio saved.');
    } catch (failure) {
      setError(failure instanceof RequestError && failure.status === 400 ? 'Could not save. Check your profile links and the length of your project notes.' : requestFailure('Could not save your portfolio.', failure));
    } finally { setBusy(null); }
  }

  function updateProject(index: number, fields: Partial<Draft['projects'][number]>) {
    update({ ...draft, projects: draft.projects.map((project, entry) => entry === index ? { ...project, ...fields } : project) });
  }

  return <form className="grid min-w-0 gap-3 rounded-lg border bg-card p-4 sm:p-5" onSubmit={(event) => { event.preventDefault(); void save(); }}>
    <div>
      <h3 className="text-sm font-semibold">Portfolio links and projects</h3>
      <p className="mt-1 text-sm text-muted-foreground">Review extracted links or add your own. LinkedIn is saved only as a link; InternRadar does not fetch it.</p>
    </div>
    <fieldset disabled={busy !== null || reading} className="grid min-w-0 gap-3">
      <label className="grid gap-1.5 text-sm font-medium">GitHub profile URL
        <Input type="text" inputMode="url" maxLength={2048} placeholder="https://github.com/your-name" value={draft.githubUrl} onChange={(event) => update({ ...draft, githubUrl: event.target.value })} />
      </label>
      <Button type="button" variant="outline" className="justify-self-start" disabled={!draft.githubUrl.trim()} onClick={() => void lookUp()}>{busy === 'github' ? 'Looking up repositories…' : 'Find public GitHub repositories'}</Button>
      <p className="text-sm text-muted-foreground">Lookup sends only the GitHub profile URL to InternRadar. Repositories are suggestions; selecting one doesn’t verify that you contributed.</p>
      {results && <div className="grid min-w-0 gap-2">
        <h4 className="text-sm font-medium">Public repository suggestions</h4>
        {!results.length && <p role="status" className="text-sm text-muted-foreground">No eligible public repositories were found.</p>}
        {results.length > 0 && <ul className="grid max-h-72 gap-2 overflow-auto" aria-label="Public repository suggestions">{results.map(({ repository, url, fork, description, topics, language }) => {
          const selected = draft.projects.some((project) => project.url === url);
          return <li key={url} className="grid min-w-0 gap-1 rounded-md border p-3 text-sm">
            <p className="break-words font-medium">{repository}{fork ? ' (fork)' : ''}</p>
            {description && <p className="break-words text-muted-foreground">{description}</p>}
            {(language || topics.length > 0) && <p className="break-words text-xs text-muted-foreground">GitHub metadata: {[language, ...topics].filter(Boolean).join(', ')}</p>}
            <Button type="button" variant="outline" size="sm" className="justify-self-start" disabled={selected || draft.projects.length >= MAX_PROJECTS}
              aria-label={selected ? `${repository} selected` : `Review ${repository}`}
              onClick={() => update({ ...draft, projects: [...draft.projects, { repository, url, fork, contribution: '', technologies: '' }] })}>{selected ? 'Selected' : 'Review project'}</Button>
          </li>;
        })}</ul>}
      </div>}
      <label className="grid gap-1.5 text-sm font-medium">LinkedIn profile URL
        <Input type="text" inputMode="url" maxLength={2048} placeholder="https://www.linkedin.com/in/your-name" value={draft.linkedInUrl} onChange={(event) => update({ ...draft, linkedInUrl: event.target.value })} />
      </label>
      <label className="grid gap-1.5 text-sm font-medium">Other résumé links (one per line, up to {MAX_LINKS})
        <Textarea rows={3} value={draft.resumeLinks} onChange={(event) => update({ ...draft, resumeLinks: event.target.value })} />
      </label>
      {draft.projects.length > 0 && <div className="grid gap-3">
        <h4 className="text-sm font-medium">Projects to save</h4>
        {draft.projects.map((project, index) => <div key={`${project.url}-${index}`} className="grid gap-2 rounded-md border p-3">
          <p className="break-words text-sm font-medium">{project.repository}{project.fork ? ' (fork)' : ''}</p>
          <label className="grid gap-1 text-sm">What did you contribute to {project.repository}?
            <Textarea rows={2} maxLength={2000} value={project.contribution} onChange={(event) => updateProject(index, { contribution: event.target.value })} />
          </label>
          <label className="grid gap-1 text-sm">Technologies you used in {project.repository} (one per line)
            <Textarea rows={2} value={project.technologies} onChange={(event) => updateProject(index, { technologies: event.target.value })} />
          </label>
          <Button type="button" size="sm" variant="outline" className="justify-self-start" aria-label={`Remove ${project.repository}`} onClick={() => update({ ...draft, projects: draft.projects.filter((_, entry) => entry !== index) })}>Remove project</Button>
        </div>)}
      </div>}
      <div className="flex flex-wrap gap-2">
        <Button type="submit" disabled={!changed || busy !== null || reading}>{busy === 'save' ? 'Saving…' : 'Save reviewed portfolio'}</Button>
        {changed && <Button type="button" variant="outline" onClick={() => update(saved)}>Discard portfolio changes</Button>}
      </div>
    </fieldset>
    {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
    {notice && <p role="status" className="text-sm">{notice}</p>}
  </form>;
}
