import type { HistoryEntry } from '../api'

export function HistoryList({ history }: { history: HistoryEntry[] }) {
  const newestFirst = [...history].sort((a, b) => Date.parse(b.at) - Date.parse(a.at))
  return (
    <section>
      <h3>History</h3>
      <ol aria-label="History" className="plain-list">
        {newestFirst.map((h, i) => (
          <li key={i}>
            <strong>{h.fromStatus ? h.fromStatus + ' → ' + h.toStatus : 'Created as ' + h.toStatus}</strong>{' '}
            <span className="hint">
              by {h.actor} · {new Date(h.at).toLocaleString()}
            </span>
            {h.note && <div>Note: {h.note}</div>}
          </li>
        ))}
      </ol>
    </section>
  )
}
