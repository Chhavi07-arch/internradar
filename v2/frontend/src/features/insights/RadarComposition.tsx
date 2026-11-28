import type { Item } from '@/lib/api';

export function RadarComposition({ items }: { items: Item[] }) {
  const counts = new Map<string, number>();
  for (const item of items) counts.set(item.company, (counts.get(item.company) ?? 0) + 1);
  const top = [...counts.entries()].sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0])).slice(0, 5);
  const max = top[0]?.[1] ?? 1;
  const internships = items.filter((item) => item.internship).length;
  const other = items.length - internships;

  if (items.length === 0) return <p className="text-sm text-muted-foreground">Nothing to break down yet.</p>;

  return (
    <div className="grid gap-5">
      <div className="grid gap-2.5">
        <p className="text-xs text-muted-foreground">
          Companies represented <span className="tabular-nums">({counts.size})</span>
        </p>
        <ul className="grid gap-2">
          {top.map(([company, count]) => (
            <li key={company} className="grid gap-1">
              <div className="flex items-baseline justify-between gap-3 text-sm">
                <span className="truncate text-foreground">{company}</span>
                <span className="text-xs text-muted-foreground tabular-nums">{count}</span>
              </div>
              <div className="h-1 rounded-full bg-foreground/10" aria-hidden>
                <div className="h-full rounded-full bg-cobalt-hi" style={{ width: `${(count / max) * 100}%` }} />
              </div>
            </li>
          ))}
        </ul>
      </div>
      <div className="grid gap-2">
        <p className="text-xs text-muted-foreground">Role type</p>
        <div className="flex h-1.5 overflow-hidden rounded-full bg-foreground/10" aria-hidden>
          <div className="h-full bg-cobalt-hi" style={{ width: `${(internships / items.length) * 100}%` }} />
        </div>
        <dl className="flex justify-between text-sm">
          <div className="flex items-center gap-2">
            <dt className="flex items-center gap-2 text-muted-foreground">
              <span className="size-2 rounded-full bg-cobalt-hi" aria-hidden />
              Internships
            </dt>
            <dd className="font-medium tabular-nums">{internships}</dd>
          </div>
          <div className="flex items-center gap-2">
            <dt className="flex items-center gap-2 text-muted-foreground">
              <span className="size-2 rounded-full bg-foreground/25" aria-hidden />
              Other roles
            </dt>
            <dd className="font-medium tabular-nums">{other}</dd>
          </div>
        </dl>
      </div>
    </div>
  );
}
