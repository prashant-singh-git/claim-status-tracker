import { useState } from 'react'
import type { AlertView } from '../api'

interface Props {
  alerts: AlertView[]
  onAcknowledge: (id: string) => Promise<void>
}

/** Open alerts only: a customer who could not be told something is the one thing an adjuster must not miss. */
export function AlertsPanel({ alerts, onAcknowledge }: Props) {
  const [busy, setBusy] = useState<string>()
  const [error, setError] = useState<string>()
  const open = alerts.filter((a) => a.state === 'OPEN')

  async function ack(id: string) {
    setBusy(id)
    setError(undefined)
    try {
      await onAcknowledge(id)
    } catch (e) {
      setError(e instanceof Error ? e.message : 'Could not acknowledge the alert.')
    } finally {
      setBusy(undefined)
    }
  }

  if (open.length === 0) return null
  return (
    <div>
      {open.map((a) => (
        <div key={a.id} role="alert" className="banner banner-warn">
          <span>{a.message}</span>
          <button type="button" onClick={() => ack(a.id)} disabled={busy === a.id}>
            Acknowledge
          </button>
        </div>
      ))}
      {error && <p className="field-error">{error}</p>}
    </div>
  )
}
