// Typed client for the claims backend. Every call carries the adjuster's id; mutations refuse to run without one.

export interface ClaimSummary {
  claimNumber: string
  customerName: string
  status: string
  openAlertCount: number
}

export interface AllowedNext {
  status: string
  requiresNote: boolean
}

export interface HistoryEntry {
  fromStatus: string | null
  toStatus: string
  note: string | null
  actor: string
  at: string
}

export interface NotificationView {
  id: string
  channel: string
  recipient: string | null
  templateKey: string
  status: string
  attempts: number
  lastError: string | null
  updatedAt: string
}

export interface AlertView {
  id: string
  type: string
  state: string
  message: string
  notificationId: string | null
  createdAt: string
}

export interface ClaimView {
  claimNumber: string
  customerName: string
  description: string | null
  status: string
  statusDisplay: string
  version: number
  trackingCode: string
  allowedNext: AllowedNext[]
  history: HistoryEntry[]
  notifications: NotificationView[]
  alerts: AlertView[]
}

export interface CreateClaimBody {
  customerName: string
  email: string
  phone: string
  emailOptIn: boolean
  smsOptIn: boolean
  description: string
}

export interface ChangeStatusBody {
  toStatus: string
  note?: string
  version: number
}

export interface AlertSummary {
  id: string
  claimNumber: string
  type: string
  state: string
  message: string
  notificationId: string | null
  createdAt: string
  acknowledgedBy: string | null
}

/** A failed call. `current` is the claim as it is now, on a 409 version conflict. */
export class ApiError extends Error {
  status: number
  code: string
  current?: ClaimView

  constructor(status: number, code: string, message: string, current?: ClaimView) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.current = current
  }
}

const ACTOR_KEY = 'adjusterId'

export function getActor(): string {
  return localStorage.getItem(ACTOR_KEY) ?? ''
}

export function setActor(id: string): void {
  localStorage.setItem(ACTOR_KEY, id.trim())
}

async function request<T>(method: 'GET' | 'POST', path: string, body?: unknown): Promise<T> {
  const actor = getActor()
  if (method === 'POST' && !actor) {
    throw new ApiError(0, 'ACTOR_REQUIRED', 'Enter your adjuster ID at the top of the page before making changes.')
  }
  const headers: Record<string, string> = {}
  if (actor) headers['X-Adjuster-Id'] = actor
  if (body !== undefined) headers['Content-Type'] = 'application/json'

  let res: Response
  try {
    res = await fetch(path, { method, headers, body: body === undefined ? undefined : JSON.stringify(body) })
  } catch {
    throw new ApiError(0, 'NETWORK', 'Cannot reach the claims service. Check that it is running and try again.')
  }
  if (res.ok) {
    return (await res.json()) as T
  }
  let payload: { code?: string; message?: string; current?: ClaimView } = {}
  try {
    payload = await res.json()
  } catch {
    // not JSON (e.g. a proxy error page): fall through to the generic message
  }
  throw new ApiError(
    res.status,
    payload.code ?? 'HTTP_' + res.status,
    payload.message ?? 'The request failed (HTTP ' + res.status + ').',
    payload.current,
  )
}

export const listClaims = (q: string) =>
  request<ClaimSummary[]>('GET', '/api/claims' + (q.trim() ? '?q=' + encodeURIComponent(q.trim()) : ''))

export const getClaim = (id: string) => request<ClaimView>('GET', '/api/claims/' + encodeURIComponent(id))

export const createClaim = (body: CreateClaimBody) => request<ClaimView>('POST', '/api/claims', body)

export const changeStatus = (id: string, body: ChangeStatusBody) =>
  request<ClaimView>('POST', '/api/claims/' + encodeURIComponent(id) + '/status', body)

export const retryNotification = (id: string) =>
  request<NotificationView>('POST', '/api/notifications/' + encodeURIComponent(id) + '/retry')

export const listAlerts = () => request<AlertSummary[]>('GET', '/api/alerts?state=OPEN')

export const ackAlert = (id: string) =>
  request<AlertSummary>('POST', '/api/alerts/' + encodeURIComponent(id) + '/acknowledge')
