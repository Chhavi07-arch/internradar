export const factFields = ['education', 'skills', 'projects', 'experience'] as const;
export type FactField = typeof factFields[number];
export type Facts = Record<FactField, string[]>;
export type ExtractedResume = { text: string; links: string[] };
export const MAX_FILE_BYTES = 8 * 1024 * 1024;
export const MAX_TEXT = 60_000;
export const MAX_EXTRACTED_LINKS = 100;
export const MAX_FACTS = 25;
export const factLength = (field: FactField) => field === 'skills' ? 100 : 500;

export function emptyFacts(): Facts {
  return { education: [], skills: [], projects: [], experience: [] };
}

const headings: Record<string, FactField | null> = {
  education: 'education', academics: 'education', qualifications: 'education',
  skills: 'skills', 'technical skills': 'skills', 'technical proficiencies': 'skills', technologies: 'skills',
  projects: 'projects', 'personal projects': 'projects', 'selected projects': 'projects', 'academic projects': 'projects',
  experience: 'experience', 'work experience': 'experience', 'professional experience': 'experience', employment: 'experience',
  internships: 'experience', 'relevant experience': 'experience',
  summary: null, 'professional summary': null, profile: null, objective: null, 'career objective': null,
  contact: null, links: null, interests: null, awards: null, achievements: null, publications: null,
  certifications: null, volunteering: null, references: null, languages: null, 'activities and awards': null,
};

export function suggestFacts(text: string): Facts {
  const facts = emptyFacts();
  let section: FactField | null = null;
  for (const raw of text.split(/\r?\n/)) {
    const line = raw.trim().replace(/^(?:[•●▪◦]|[-–—](?=\s))\s*/, '');
    const inline = /^([^:]+):\s*(.*)$/.exec(line);
    const heading = (inline?.[1] ?? line).trim().toLowerCase().replace(/\s+/g, ' ');
    if (Object.hasOwn(headings, heading)) {
      section = headings[heading];
      if (!inline?.[2]) continue;
    }
    if (!section) continue;
    const content = Object.hasOwn(headings, heading) && inline ? inline[2] : line;
    // Do not carry bare links or contact details over into factual suggestions.
    if (!content || /^(?:https?:\/\/|www\.)\S+$/i.test(content) || /[\w.+-]+@[\w.-]+\.[a-z]{2,}/i.test(content)) continue;
    const candidates = section === 'skills' ? content.replace(/^[^:]+:\s*/, '').split(/[,;|•]/) : [content];
    for (const candidate of candidates) {
      const fact = candidate.replace(/\s+/gu, ' ').trim();
      const values = facts[section];
      if (fact && values.length < MAX_FACTS && fact.length <= factLength(section) && !values.includes(fact)) values.push(fact);
    }
  }
  return facts;
}

export function factLines(text: string) {
  return text.split(/\r?\n/).map((line) => line.trim()).filter(Boolean);
}

export function normalizeLink(raw: string) {
  const value = raw.trim();
  if (value.length > 2048 || /[\s\u0000-\u001f\u007f\\]/u.test(value)) return null;
  try {
    const url = new URL(value);
    if (!['http:', 'https:'].includes(url.protocol) || url.username || url.password || !url.hostname || url.href.length > 2048) return null;
    return url.href;
  } catch { return null; }
}

export function githubProfile(raw: string) {
  const url = normalizeLink(raw);
  const match = url?.match(/^https:\/\/(?:www\.)?github\.com\/([a-z0-9]+(?:-[a-z0-9]+)*)\/?$/i);
  return match && match[1].length <= 39 ? `https://github.com/${match[1]}` : null;
}

export function linkedInProfile(raw: string) {
  const url = normalizeLink(raw);
  const match = url?.match(/^https:\/\/(?:[a-z]{2,3}\.)?linkedin\.com\/in\/([^/?#]+)\/?(?:[?#].*)?$/i);
  if (!match) return null;
  try {
    return /^[\p{L}\p{N}_-]+$/u.test(decodeURIComponent(match[1])) ? `https://www.linkedin.com/in/${match[1]}` : null;
  } catch { return null; }
}

export function suggestedLinks({ text, links }: ExtractedResume) {
  const found = text.match(/(?:https?:\/\/|(?:www\.)?(?:github\.com|linkedin\.com)\/)[^\s<>"'\u0000-\u001f]+/gi) ?? [];
  const unique = new Set<string>();
  for (const raw of [...links, ...found]) {
    const value = raw.replace(/[.,;!?]+$/u, '').replace(/\)+$/u, (end, offset: number, whole: string) => {
      const prefix = whole.slice(0, offset);
      const unmatched = (prefix.match(/\(/g)?.length ?? 0) - (prefix.match(/\)/g)?.length ?? 0);
      return end.slice(0, Math.max(0, unmatched));
    });
    const link = normalizeLink(/^https?:\/\//i.test(value) ? value : `https://${value}`);
    if (link) unique.add(link);
    if (unique.size === MAX_EXTRACTED_LINKS) break;
  }
  return [...unique];
}
