import { useState } from 'react'
import type { NotificationView } from '../api'
import { ErrorBanner } from './ErrorBanner'

interface Props {
  notifications: NotificationView[]
  /** Re-queues a FAILED notification; the parent refreshes the claim afterwards. */
  onRetry: (id: string) => Promise<void>
}

export function NotificationList({ notifications, onRetry }: Props) {
  const [busy, setBusy] = useState<string>()
  const [error, setError] = useState<string>()

  async function retry(id: string) {
    setBusy(id)
    setError(undefined)
    try {
      await onRetry(id)
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not retry the notification.')
    } finally {
      setBusy(undefined)
    }
  }

  return (
    <section>
      <h3>Customer notifications</h3>
      {error && <ErrorBanner message={error} />}
      {notifications.length === 0 ? (
        <p>None yet.</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>Channel</th>
              <th>To</th>
              <th>Message</th>
              <th>Status</th>
              <th>Attempts</th>
              <th>Detail</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {notifications.map((n) => (
              <tr key={n.id}>
                <td>{n.channel}</td>
                <td>{n.recipient ?? '—'}</td>
                <td>{n.templateKey}</td>
                <td>{n.status}</td>
                <td>{n.attempts}</td>
                <td>{n.lastError ?? ''}</td>
                <td>
                  {n.status === 'FAILED' && (
                    <button type="button" onClick={() => retry(n.id)} disabled={busy === n.id}>
                      Retry
                    </button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}
