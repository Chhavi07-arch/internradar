import { PencilIcon } from 'lucide-react';

import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card';
import { Separator } from '@/components/ui/separator';
import type { Preferences, Profile } from '@/lib/api';
import { ProfileEditor } from './ProfileEditor';
import type { Busy } from './ProfileEditor';

type Props = {
  profile: Profile;
  editing: boolean;
  busy: Busy;
  error: string;
  onEdit: () => void;
  onCancel: () => void;
  onSave: (preferences: Preferences) => void;
};

function Row({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <div className="grid gap-1.5 py-3 sm:grid-cols-[12rem_1fr] sm:gap-4">
      <dt className="text-sm text-muted-foreground">{label}</dt>
      <dd className="min-w-0 text-sm">{children}</dd>
    </div>
  );
}

function Chips({ values }: { values: string[] }) {
  if (values.length === 0) return <span className="text-muted-foreground">Not set</span>;
  return (
    <ul className="flex flex-wrap gap-1.5">
      {values.map((value) => (
        <li key={value}>
          <Badge variant="secondary" className="h-auto max-w-full whitespace-normal">{value}</Badge>
        </li>
      ))}
    </ul>
  );
}

export function ProfilePanel({ profile, editing, busy, error, onEdit, onCancel, onSave }: Props) {
  if (editing) {
    return (
      <Card className="p-4 sm:p-6">
        <CardHeader className="px-0">
          <CardTitle className="text-lg">Edit your profile</CardTitle>
          <CardDescription>Recommendations update after you save.</CardDescription>
        </CardHeader>
        <CardContent className="px-0">
          <ProfileEditor profile={profile} busy={busy} error={error} onSave={onSave} onCancel={onCancel} />
        </CardContent>
      </Card>
    );
  }
  return (
    <Card className="p-4 sm:p-6">
      <CardHeader className="px-0">
        <CardTitle className="text-lg">Your profile</CardTitle>
        <CardDescription>
          {profile.status === 'skipped'
            ? 'Profile setup was skipped. You can add preferences at any time.'
            : 'These preferences shape your recommendations.'}
        </CardDescription>
        <CardAction>
          <Button variant="outline" onClick={onEdit}>
            <PencilIcon data-icon="inline-start" /> Edit profile
          </Button>
        </CardAction>
      </CardHeader>
      <CardContent className="px-0">
        <Separator />
        <dl className="divide-y">
          <Row label="Target roles"><Chips values={profile.roles} /></Row>
          <Row label="Preferred locations"><Chips values={profile.locations} /></Row>
          <Row label="Include remote internships">{profile.remote ? 'Yes' : 'No'}</Row>
          <Row label="Graduation year">{profile.graduationYear ?? <span className="text-muted-foreground">Not set</span>}</Row>
        </dl>
      </CardContent>
    </Card>
  );
}
