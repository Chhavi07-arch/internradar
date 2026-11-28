import { useSyncExternalStore } from 'react';

export type ThemePreference = 'system' | 'light' | 'dark';

const STORAGE_KEY = 'internradar-theme';
const media = typeof window !== 'undefined' ? window.matchMedia('(prefers-color-scheme: dark)') : null;
const listeners = new Set<() => void>();

function readPreference(): ThemePreference {
  try {
    const stored = window.localStorage.getItem(STORAGE_KEY);
    // Dark is the default; System must be stored explicitly because absence means dark.
    return stored === 'light' || stored === 'system' ? stored : 'dark';
  } catch {
    return 'dark';
  }
}

let preference: ThemePreference = typeof window !== 'undefined' ? readPreference() : 'dark';

function resolve(): 'light' | 'dark' {
  if (preference !== 'system') return preference;
  return media?.matches ? 'dark' : 'light';
}

function apply() {
  const root = document.documentElement;
  const resolved = resolve();
  root.classList.toggle('dark', resolved === 'dark');
  root.classList.toggle('light', resolved === 'light');
  listeners.forEach((listener) => listener());
}

/** Applies the stored theme to <html>; call once before the first render. */
export function initTheme() {
  apply();
  media?.addEventListener('change', () => {
    if (preference === 'system') apply();
  });
}

export function setThemePreference(next: ThemePreference) {
  preference = next;
  try {
    if (next === 'dark') window.localStorage.removeItem(STORAGE_KEY);
    else window.localStorage.setItem(STORAGE_KEY, next);
  } catch {
    // Storage can be unavailable (private mode); the choice still applies for this visit.
  }
  apply();
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function useThemePreference() {
  return useSyncExternalStore(subscribe, () => preference, () => 'dark' as ThemePreference);
}

export function useResolvedTheme() {
  return useSyncExternalStore(subscribe, resolve, () => 'dark' as const);
}
