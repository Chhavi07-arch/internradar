import type { Item, Session } from './api';

const relativeFormat = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });
const UNITS: [Intl.RelativeTimeFormatUnit, number][] = [
  ['year', 365 * 24 * 3600],
  ['month', 30 * 24 * 3600],
  ['week', 7 * 24 * 3600],
  ['day', 24 * 3600],
  ['hour', 3600],
  ['minute', 60],
];

export function relativeTime(iso: string | null | undefined, now = Date.now()) {
  if (!iso) return null;
  const time = Date.parse(iso);
  if (Number.isNaN(time)) return null;
  const seconds = Math.round((time - now) / 1000);
  for (const [unit, size] of UNITS) {
    if (Math.abs(seconds) >= size) return relativeFormat.format(Math.round(seconds / size), unit);
  }
  return 'just now';
}

export function timestamp(iso: string | null | undefined) {
  if (!iso) return 0;
  const time = Date.parse(iso);
  return Number.isNaN(time) ? 0 : time;
}

/** A missing date is unknown, not evidence that a listing has closed. */
export function hasDeadlinePassed(item: Pick<Item, 'closesAt'>, now = Date.now()) {
  return !!item.closesAt && Date.parse(item.closesAt) <= now;
}

/** Posting date when the source gives one, otherwise when InternRadar first saw it. */
export function referenceTime(item: Item) {
  return timestamp(item.postedAt) || timestamp(item.firstSeenAt);
}

export function isSafeUrl(url: unknown): url is string {
  return typeof url === 'string' && url.startsWith('https://');
}

const REMOTE = /\b(remote|wfh)\b|work\s+from\s+home/i;

export function isRemote(item: Pick<Item, 'title' | 'location' | 'remoteRegion'>) {
  if (item.remoteRegion) return item.remoteRegion !== 'not_remote';
  return REMOTE.test(item.location ?? '') || REMOTE.test(item.title);
}

const AGE_REASON = /^(posted|found)\s+(today|yesterday|\d+\s+days?\s+ago)$/i;

export type Reason = { label: string; kind: 'match' | 'neutral' };

/**
 * Backend reasons minus ones the card already shows elsewhere: the internship badge,
 * the location line and the posted/first-seen time. A location reason is the student's own
 * spelling (e.g. "Bengaluru" for a "Bangalore" listing), so preferred locations are dropped too.
 */
export function displayReasons(item: Item, preferredLocations: string[] = []): Reason[] {
  const location = (item.location ?? '').toLowerCase();
  const preferred = new Set(preferredLocations.map((value) => value.trim().toLowerCase()));
  const seen = new Set<string>();
  const result: Reason[] = [];
  for (const raw of item.reasons) {
    const label = raw.trim();
    const key = label.toLowerCase();
    if (!label || seen.has(key)) continue;
    seen.add(key);
    if (key === 'internship' || key === 'remote-friendly') continue;
    if (AGE_REASON.test(label)) continue;
    if (preferred.has(key) || (location && location.includes(key))) continue;
    result.push({ label, kind: /^matches\s/i.test(label) ? 'match' : 'neutral' });
  }
  return result;
}

const COMPANY_NOISE = /^(inc|ltd|llc|limited|pvt|private|the|co|corp|corporation|technologies|labs)\.?$/i;

export function monogram(company: string) {
  const words = company.replace(/[^\p{L}\p{N}\s&]/gu, ' ').split(/\s+/).filter(Boolean);
  const meaningful = words.filter((word) => !COMPANY_NOISE.test(word));
  const source = meaningful.length > 0 ? meaningful : words;
  if (source.length === 0) return '?';
  const letters = source.length === 1 ? source[0].slice(0, 2) : source[0][0] + source[1][0];
  return letters.toUpperCase();
}

export function initials(session: Pick<Session, 'name' | 'email'>) {
  const name = session.name?.trim();
  if (name) {
    const words = name.split(/\s+/).filter(Boolean);
    return ((words[0]?.[0] ?? '') + (words.length > 1 ? words[words.length - 1][0] : '')).toUpperCase() || '?';
  }
  return session.email?.trim()?.[0]?.toUpperCase() ?? '?';
}

export function firstName(session: Pick<Session, 'name'>) {
  return session.name?.trim().split(/\s+/)[0] ?? '';
}

export function dayPeriod(date = new Date()) {
  const hour = date.getHours();
  if (hour < 12) return 'morning';
  if (hour < 17) return 'afternoon';
  return 'evening';
}

export function plural(count: number, one: string, many = `${one}s`) {
  return `${count} ${count === 1 ? one : many}`;
}

/** Every word must appear in the title, company or location. */
export function matchesQuery(item: Pick<Item, 'title' | 'company' | 'location'>, query: string) {
  if (!query) return true;
  const haystack = [item.title, item.company, item.location ?? ''].join(' ').toLowerCase();
  return query.split(/\s+/).every((word) => haystack.includes(word));
}

const SOURCE_NAMES: Record<string, string> = {
  greenhouse: 'Greenhouse',
  lever: 'Lever',
  ashby: 'Ashby',
  workable: 'Workable',
  smartrecruiters: 'SmartRecruiters',
  recruitee: 'Recruitee',
  workday: 'Workday',
  rss: 'RSS feed',
  hn: 'Hacker News',
  hackernews: 'Hacker News',
  yc: 'Y Combinator',
  wellfound: 'Wellfound',
  linkedin: 'LinkedIn',
};

/** Human label for a source or board kind slug ("greenhouse" → "Greenhouse", "funding_rss" → "Funding rss"). */
export function sourceLabel(kind: string) {
  const key = kind.trim().toLowerCase();
  if (SOURCE_NAMES[key]) return SOURCE_NAMES[key];
  const words = key.replace(/[_-]+/g, ' ').trim();
  return words ? words[0].toUpperCase() + words.slice(1) : kind;
}

/** Distinct source labels for a listing; tolerates older payloads without the field. */
export function sourceLabels(item: Pick<Item, 'sources'>) {
  return [...new Set((item.sources ?? []).filter(Boolean).map(sourceLabel))];
}

const IST = 'Asia/Kolkata';
const deadlineParts = new Intl.DateTimeFormat('en-GB', { timeZone: IST, weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' });
const yearOnly = new Intl.DateTimeFormat('en-GB', { timeZone: IST, year: 'numeric' });

/** "Thu, 4 Dec" in India time; the year is added when it isn't the current one. */
export function deadlineDate(iso: string | null | undefined) {
  const time = timestamp(iso);
  if (!time) return null;
  const parts = Object.fromEntries(deadlineParts.formatToParts(new Date(time)).map((part) => [part.type, part.value]));
  const label = `${parts.weekday}, ${parts.day} ${parts.month}`;
  return parts.year === yearOnly.format(new Date()) ? label : `${label} ${parts.year}`;
}

const absoluteFormat = new Intl.DateTimeFormat('en-GB', { timeZone: IST, day: 'numeric', month: 'short', year: 'numeric' });

/** "26 Nov 2026" in India time. */
export function absoluteDate(iso: string | null | undefined) {
  const time = timestamp(iso);
  return time ? absoluteFormat.format(new Date(time)) : null;
}

/** Badge text for days until (or since) a deadline. */
export function daysLabel(days: number, expired = false) {
  if (expired && days >= 0) return 'Closed today';
  if (days === 0) return 'Today';
  if (days > 0) return `${plural(days, 'day')} left`;
  return `Closed ${plural(-days, 'day')} ago`;
}

const usdCompact = new Intl.NumberFormat('en-US', { style: 'currency', currency: 'USD', notation: 'compact', maximumFractionDigits: 1 });

export function compactUsd(amount: number) {
  return usdCompact.format(amount);
}
