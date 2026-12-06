import { useEffect, useState } from 'react'
import { ClaimView, ackAlert, getClaim, retryNotification } from '../api'
import { useAsync } from '../useAsync'
import { AlertsPanel } from './AlertsPanel'
import { ErrorBanner } from './ErrorBanner'
import { HistoryList } from './HistoryList'
import { NotificationList } from './NotificationList'
import { StatusChangeForm } from './StatusChangeForm'

const TRACKER_BASE: string = import.meta.env.VITE_TRACKER_URL ?? 'http://localhost:5174'

export function ClaimDetail({ claimNumber }: { claimNumber: string }) {
  const { data, error, loading, reload } = useAsync(() => getClaim(claimNumber), [claimNumber])
  const [claim, setClaim] = useState<ClaimView>()

  // The claim shown is the latest we know of: a fetch, a successful change, or the server's answer to a conflict.
  useEffect(() => {
    if (data) setClaim(data)
  }, [data])

  if (!claim) {
    if (error) return <ErrorBanner message={error.message} onRetry={reload} />
    return <p>{loading ? 'Loading claim…' : ''}</p>
  }

  return (
    <article>
      <p>
        <a href="#/">← All claims</a>
      </p>
      {error && <ErrorBanner message={error.message} onRetry={reload} />}
      <h2>
        {claim.claimNumber} · {claim.customerName}
      </h2>
      {claim.description && <p>{claim.description}</p>}
      <p>
        Status: <strong data-testid="current-status">{claim.statusDisplay}</strong>
      </p>
      <p>
        <a href={TRACKER_BASE + '/' + claim.trackingCode} target="_blank" rel="noreferrer">
          Customer tracking link
        </a>
      </p>

      <AlertsPanel
        alerts={claim.alerts}
        onAcknowledge={async (id) => {
          await ackAlert(id)
          reload()
        }}
      />
      <StatusChangeForm claim={claim} onChanged={setClaim} />
      <NotificationList
        notifications={claim.notifications}
        onRetry={async (id) => {
          await retryNotification(id)
          reload()
        }}
      />
      <HistoryList history={claim.history} />
    </article>
  )
}
