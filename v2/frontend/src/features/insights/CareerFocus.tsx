import type { Profile } from '@/lib/api';

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid gap-1.5">
      <dt className="text-xs text-muted-foreground">{label}</dt>
      <dd className="text-sm">{children}</dd>
    </div>
  );
}

function Chips({ values, tone }: { values: string[]; tone: 'cobalt' | 'neutral' }) {
  if (values.length === 0) return <span className="text-muted-foreground">Not set</span>;
  return (
    <ul className="flex flex-wrap gap-1.5">
      {values.map((value) => (
        <li
          key={value}
          className={
            tone === 'cobalt'
              ? 'max-w-full truncate rounded bg-cobalt-soft px-2 py-0.5 text-xs font-medium text-cobalt-soft-foreground'
              : 'max-w-full truncate rounded border px-2 py-0.5 text-xs text-foreground'
          }
        >
          {value}
        </li>
      ))}
    </ul>
  );
}

export function CareerFocus({ profile }: { profile: Profile }) {
  return (
    <dl className="grid gap-4">
      <Field label="Target roles"><Chips values={profile.roles} tone="cobalt" /></Field>
      <Field label="Preferred locations"><Chips values={profile.locations} tone="neutral" /></Field>
      <Field label="Listing type">{profile.employmentPreference === 'internships' ? 'Internships only' : 'All listing types'}</Field>
      <Field label="Remote preference">{profile.remote ? 'Include remote listings that appear open to India' : 'No remote preference'}</Field>
    </dl>
  );
}
