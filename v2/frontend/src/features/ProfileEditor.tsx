import { useState } from 'react';
import type { FormEvent } from 'react';
import { Loader2Icon } from 'lucide-react';

import { Alert, AlertDescription } from '@/components/ui/alert';
import { Button } from '@/components/ui/button';
import { Checkbox } from '@/components/ui/checkbox';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import type { EmploymentPreference, Preferences, Profile } from '@/lib/api';
import { addEntries, MAX_ENTRIES, MAX_ENTRY_LENGTH, TagInput } from './TagInput';

export type Busy = 'save' | 'skip' | null;

type Props = {
  profile: Profile;
  busy: Busy;
  error: string;
  onSave: (preferences: Preferences) => void;
  onSkip?: () => void;
  onCancel?: () => void;
  onDirty?: () => void;
};

type Problem = { field: 'roles' | 'locations' | 'year'; message: string };

function validate(roles: string[], locations: string[], year: string): Problem | null {
  if (roles.length === 0) return { field: 'roles', message: 'Enter at least one target role.' };
  for (const [field, entries] of [['roles', roles], ['locations', locations]] as const) {
    if (entries.length > MAX_ENTRIES || entries.some((entry) => entry.length > MAX_ENTRY_LENGTH)) {
      return { field, message: 'Enter no more than 10 roles and 10 locations, with up to 80 characters per entry.' };
    }
  }
  if (year.trim() !== '') {
    const value = Number(year);
    if (!Number.isInteger(value) || value < 2000 || value > 2100) {
      return { field: 'year', message: 'Enter a graduation year between 2000 and 2100, or leave it blank.' };
    }
  }
  return null;
}

export function ProfileEditor({ profile, busy, error, onSave, onSkip, onCancel, onDirty }: Props) {
  const pending = profile.status === 'pending';
  const [roles, setRoles] = useState(profile.roles);
  const [roleDraft, setRoleDraft] = useState('');
  const [locations, setLocations] = useState(profile.locations);
  const [locationDraft, setLocationDraft] = useState('');
  const [remote, setRemote] = useState(profile.remote);
  const [employmentPreference, setEmploymentPreference] = useState<EmploymentPreference>(profile.employmentPreference ?? 'any');
  const [year, setYear] = useState(profile.graduationYear?.toString() ?? '');
  const [problem, setProblem] = useState<Problem | null>(null);
  const disabled = busy !== null;
  const edited = <T,>(setter: (value: T) => void) => (value: T) => {
    setter(value);
    onDirty?.();
  };

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (disabled) return;
    // Include anything typed but not yet confirmed with Enter.
    const finalRoles = addEntries(roles, [roleDraft], 'roles');
    const finalLocations = addEntries(locations, [locationDraft], 'locations');
    setRoles(finalRoles);
    setRoleDraft('');
    setLocations(finalLocations);
    setLocationDraft('');
    const found = validate(finalRoles, finalLocations, year);
    setProblem(found);
    if (found) return;
    onSave({ roles: finalRoles, locations: finalLocations, remote, employmentPreference, graduationYear: year.trim() === '' ? null : Number(year) });
  }

  return (
    <form onSubmit={submit} aria-busy={disabled} noValidate className="grid gap-6">
      {(problem || error) && (
        <Alert variant="destructive" role="alert">
          <AlertDescription>{problem?.message ?? error}</AlertDescription>
        </Alert>
      )}
      <div className="grid gap-2">
        <Label htmlFor="roles-input">Target roles</Label>
        <TagInput
          id="roles-input"
          field="roles"
          values={roles}
          onChange={edited(setRoles)}
          draft={roleDraft}
          onDraftChange={edited(setRoleDraft)}
          placeholder="e.g. Software engineering intern"
          describedBy="roles-help"
          invalid={problem?.field === 'roles'}
          disabled={disabled}
        />
        <p id="roles-help" className="text-xs text-muted-foreground">
          Required. Pick a suggestion or press Enter to add each role; Backspace removes the last one. Up to 10, 80 characters each.
        </p>
      </div>
      <div className="grid gap-2">
        <Label htmlFor="locations-input">
          Preferred locations <span className="font-normal text-muted-foreground">(optional)</span>
        </Label>
        <TagInput
          id="locations-input"
          field="locations"
          values={locations}
          onChange={edited(setLocations)}
          draft={locationDraft}
          onDraftChange={edited(setLocationDraft)}
          placeholder="e.g. Bengaluru"
          describedBy="locations-help"
          invalid={problem?.field === 'locations'}
          disabled={disabled}
          remoteIncluded={remote}
          onIncludeRemote={() => edited(setRemote)(true)}
        />
        <p id="locations-help" className="text-xs text-muted-foreground">
          Pick a suggestion or press Enter after each city or region. Up to 10. Setting locations limits the feed to those places, plus remote listings that appear open to applicants in India if you include them below.
        </p>
      </div>
      <fieldset disabled={disabled} className="grid gap-2">
        <legend className="mb-2 text-sm font-medium">Listing type</legend>
        <div className="flex flex-wrap gap-2">
          {([['internships', 'Internships only'], ['any', 'All listing types']] as const).map(([value, label]) => (
            <label key={value} className="flex cursor-pointer items-center gap-2 rounded-md border bg-surface px-3 py-2 text-sm">
              <input
                type="radio"
                name="employment-preference"
                value={value}
                checked={employmentPreference === value}
                onChange={() => edited(setEmploymentPreference)(value)}
                className="accent-cobalt-hi"
              />
              {label}
            </label>
          ))}
        </div>
        <p className="text-xs text-muted-foreground">Discover uses this preference before any filters you apply there.</p>
      </fieldset>
      <div className="grid gap-4 sm:grid-cols-[1fr_auto] sm:items-end">
        <Label className="flex cursor-pointer items-center gap-3 rounded-lg border bg-surface p-3 font-normal">
          <Checkbox checked={remote} onCheckedChange={(checked) => edited(setRemote)(checked === true)} disabled={disabled} />
          <span className="grid gap-0.5">
            <span className="font-medium">Include remote listings</span>
            <span className="text-xs text-muted-foreground">Use remote listings that appear open to applicants in India when ranking and filtering by location. Check each posting for restrictions.</span>
          </span>
        </Label>
        <div className="grid gap-2">
          <Label htmlFor="graduation-year">
            Graduation year <span className="font-normal text-muted-foreground">(optional)</span>
          </Label>
          <Input
            id="graduation-year"
            type="number"
            inputMode="numeric"
            min={2000}
            max={2100}
            step={1}
            placeholder="2027"
            value={year}
            onChange={(event) => edited(setYear)(event.target.value)}
            aria-invalid={problem?.field === 'year' || undefined}
            disabled={disabled}
            className="h-10 sm:w-32"
          />
        </div>
      </div>
      <div className="flex flex-col-reverse gap-2 border-t pt-5 sm:flex-row sm:items-center sm:justify-end">
        {pending && onSkip && (
          <Button type="button" variant="ghost" size="lg" className="h-10 px-4" disabled={disabled} onClick={onSkip}>
            {busy === 'skip' && <Loader2Icon className="animate-spin" />}
            {busy === 'skip' ? 'Skipping…' : 'Skip for now'}
          </Button>
        )}
        {!pending && onCancel && (
          <Button type="button" variant="outline" size="lg" className="h-10 px-4" disabled={disabled} onClick={onCancel}>
            Cancel
          </Button>
        )}
        <Button type="submit" size="lg" className="h-10 px-4" disabled={disabled}>
          {busy === 'save' && <Loader2Icon className="animate-spin" />}
          {busy === 'save' ? 'Saving…' : pending ? 'Save and continue' : 'Save profile'}
        </Button>
      </div>
    </form>
  );
}
