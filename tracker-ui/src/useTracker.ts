import { useCallback, useEffect, useRef, useState } from 'react'
import { TrackError, TrackView, eventsUrl, fetchTrack } from './api'

const POLL_MS = 30_000

export interface TrackerState {
  data: TrackView | undefined
  error: TrackError | undefined
  notFound: boolean
  loading: boolean
  lastUpdated: Date | undefined
}

/**
 * Shows the claim and keeps it fresh. The server says "changed" over a live stream and we re-fetch; the event
 * carries no data, so what is on screen is always what the server returned. If the stream breaks we poll every 30 s
 * until it is back, so a customer never stares at a stale page without noticing.
 */
export function useTracker(code: string): TrackerState {
  const [data, setData] = useState<TrackView>()
  const [error, setError] = useState<TrackError>()
  const [notFound, setNotFound] = useState(false)
  const [loading, setLoading] = useState(Boolean(code))
  const [lastUpdated, setLastUpdated] = useState<Date>()
  const stopped = useRef(false)

  const refresh = useCallback(async (): Promise<boolean> => {
    try {
      const view = await fetchTrack(code)
      if (stopped.current) return true
      setData(view)
      setError(undefined)
      setNotFound(false)
      setLastUpdated(new Date())
      return true
    } catch (e) {
      if (stopped.current) return true
      const err = e instanceof TrackError ? e : new TrackError(0, 'Something went wrong.')
      if (err.status === 404) {
        setNotFound(true)
        setData(undefined)
        return false
      }
      setError(err) // keep whatever we last showed
      return true
    } finally {
      if (!stopped.current) setLoading(false)
    }
  }, [code])

  useEffect(() => {
    if (!code) return
    stopped.current = false
    let source: EventSource | undefined
    let poll: ReturnType<typeof setInterval> | undefined
    let reopen: ReturnType<typeof setTimeout> | undefined
    let down = false

    const startPolling = () => {
      if (!poll) poll = setInterval(() => void refresh(), POLL_MS)
    }
    const stopPolling = () => {
      if (poll) clearInterval(poll)
      poll = undefined
    }

    const open = () => {
      const es = new EventSource(eventsUrl(code))
      source = es
      es.addEventListener('changed', () => void refresh())
      es.addEventListener('open', () => {
        stopPolling()
        if (down) {
          down = false
          void refresh() // catch up on anything missed while the stream was down
        }
      })
      es.addEventListener('error', () => {
        down = true
        startPolling()
        if (es.readyState === 2 /* CLOSED: the browser will not retry by itself */) {
          es.close()
          reopen = setTimeout(open, POLL_MS)
        }
      })
    }

    void refresh().then((found) => {
      // an unknown code gets no stream: there is nothing to wait for
      if (found && !stopped.current) open()
    })

    return () => {
      stopped.current = true
      source?.close()
      stopPolling()
      if (reopen) clearTimeout(reopen)
    }
  }, [code, refresh])

  return { data, error, notFound, loading, lastUpdated }
}
