import { useEffect, useRef, useState } from 'react'
import { ErrorBanner } from './components/ErrorBanner'
import { StatusCard } from './components/StatusCard'
import { Stepper } from './components/Stepper'
import { useTracker } from './useTracker'

export default function App({ code }: { code: string }) {
  const { data, error, notFound, loading, lastUpdated } = useTracker(code)
  const [announcement, setAnnouncement] = useState('')
  const previous = useRef<string>()

  // Tell screen-reader users when the status changes while they are on the page, but not on the first load.
  useEffect(() => {
    if (!data) return
    if (previous.current !== undefined && previous.current !== data.status) {
      setAnnouncement('Your claim is now ' + data.statusDisplay + '.')
    }
    previous.current = data.status
  }, [data])

  if (!code) {
    return (
      <main>
        <h1>Open your tracking link</h1>
        <p>Use the link in the message we sent you to see where your claim is.</p>
      </main>
    )
  }
  if (notFound) {
    return (
      <main>
        <h1>We can't find that claim</h1>
        <p>Check the link we sent you is complete. If it still doesn't work, contact your insurer and quote your claim number.</p>
      </main>
    )
  }

  return (
    <main>
      <div role="status" aria-live="polite" className="sr-only">
        {announcement}
      </div>
      {loading && !data && <p>Loading your claim…</p>}
      {error && <ErrorBanner message={error.message} />}
      {data && (
        <>
          <h1>Hello {data.firstName}</h1>
          <StatusCard view={data} />
          <Stepper status={data.status} reached={data.timeline.map((t) => t.status)} />
        </>
      )}
      {lastUpdated && <p className="muted">Last updated {lastUpdated.toLocaleTimeString()}</p>}
    </main>
  )
}
