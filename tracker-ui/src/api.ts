// The customer-facing slice of the backend. The tracking code in the URL is the only credential.

export interface TrackStep {
  status: string
  display: string
  at: string
}

export interface TrackView {
  claimNumber: string
  firstName: string
  status: string
  statusDisplay: string
  message: string
  nextSteps: string
  note: string | null
  terminal: boolean
  timeline: TrackStep[]
  updatedAt: string
}

export class TrackError extends Error {
  /** 404 means "no such claim"; 0 means we could not reach the service at all. */
  status: number

  constructor(status: number, message: string) {
    super(message)
    this.name = 'TrackError'
    this.status = status
  }
}

export async function fetchTrack(code: string): Promise<TrackView> {
  let res: Response
  try {
    res = await fetch('/api/track/' + encodeURIComponent(code))
  } catch {
    throw new TrackError(0, "We can't reach the claims service right now.")
  }
  if (res.status === 404) {
    throw new TrackError(404, "We can't find that claim.")
  }
  if (!res.ok) {
    throw new TrackError(res.status, 'Something went wrong on our side. Please try again in a moment.')
  }
  return (await res.json()) as TrackView
}

export const eventsUrl = (code: string) => '/api/track/' + encodeURIComponent(code) + '/events'
