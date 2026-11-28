export function EligibilityPanel({ total }: { total: number }) {
  const rows = [
    { label: 'Eligible', value: 0 },
    { label: 'Possibly eligible', value: 0 },
    { label: 'Insufficient information', value: total },
  ];
  return (
    <div className="grid gap-3">
      <dl className="divide-y rounded-md border">
        {rows.map((row) => (
          <div key={row.label} className="flex items-center justify-between gap-3 px-3 py-2">
            <dt className="text-sm text-muted-foreground">{row.label}</dt>
            <dd className="text-sm font-medium text-foreground tabular-nums">{row.value}</dd>
          </div>
        ))}
      </dl>
      <p className="text-xs text-pretty text-muted-foreground">
        Current sources don’t publish structured eligibility, so InternRadar can’t confirm it. Check each posting’s requirements.
      </p>
    </div>
  );
}
