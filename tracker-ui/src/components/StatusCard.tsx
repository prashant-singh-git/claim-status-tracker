import type { TrackView } from '../api'

const CALLOUT_STATUSES = ['Awaiting Documents', 'Rejected']

/** What the customer needs: where the claim is, in plain words, and what happens next. */
export function StatusCard({ view }: { view: TrackView }) {
  const isCallout = CALLOUT_STATUSES.includes(view.status)
  return (
    <section className="card" aria-labelledby="status-heading">
      <p className="muted">Claim {view.claimNumber}</p>
      <h2 id="status-heading">{view.statusDisplay}</h2>
      {isCallout ? (
        <div role="note" className="callout">
          <p>{view.message}</p>
          {view.note && <p>Note from your adjuster: {view.note}</p>}
        </div>
      ) : (
        <>
          <p>{view.message}</p>
          {view.note && <p>Note from your adjuster: {view.note}</p>}
        </>
      )}
      <h3>What happens next</h3>
      <p>{view.nextSteps}</p>
    </section>
  )
}
