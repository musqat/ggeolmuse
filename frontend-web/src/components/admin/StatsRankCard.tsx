import { formatNumber } from '../../utils/format';

export interface RankRow {
  key: string;
  label: string;
  count: number;
}

// 순위 칸 하나(순위 · 이름 · 수, 비면 없다는 문구)
export default function StatsRankCard({ title, rows }: { title: string; rows: RankRow[] }) {
  return (
    <section aria-label={title} className="bg-surface rounded-lg shadow-md p-4">
      <h3 className="text-sm font-semibold text-tx-1">{title}</h3>
      {rows.length === 0 ? (
        <p className="mt-3 text-sm text-tx-2">기록이 없습니다</p>
      ) : (
        <ol className="mt-3 space-y-1">
          {rows.map((row, i) => (
            <li key={row.key} className="flex items-center gap-2 text-sm">
              <span className="w-5 text-right text-tx-3">{i + 1}</span>
              <span className="flex-1 truncate text-tx-1">{row.label}</span>
              <span className="tabular-nums text-tx-2">{formatNumber(row.count)}</span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
