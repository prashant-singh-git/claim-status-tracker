import { vi } from 'vitest'
import type { TrackView } from './api'

export function trackFixture(overrides: Partial<TrackView> = {}): TrackView {
  return {
    claimNumber: 'CLM-1001',
    firstName: 'Priya',
    status: 'Lodged',
    statusDisplay: 'Lodged',
    message: "We've received your claim and it is in the queue.",
    nextSteps: 'An adjuster will pick it up and start reviewing it shortly.',
    note: null,
    terminal: false,
    timeline: [{ status: 'Lodged', display: 'Lodged', at: '2026-12-05T10:00:00Z' }],
    updatedAt: '2026-12-05T10:00:00Z',
    ...overrides,
  }
}

/** A stand-in for the browser's EventSource that the test drives by hand. */
export class FakeEventSource {
  static instances: FakeEventSource[] = []
  static CONNECTING = 0
  static OPEN = 1
  static CLOSED = 2

  url: string
  readyState = 0
  closed = false
  private listeners = new Map<string, Array<(e: Event) => void>>()

  constructor(url: string) {
    this.url = url
    FakeEventSource.instances.push(this)
  }

  addEventListener(type: string, fn: (e: Event) => void) {
    this.listeners.set(type, [...(this.listeners.get(type) ?? []), fn])
  }

  removeEventListener(type: string, fn: (e: Event) => void) {
    this.listeners.set(type, (this.listeners.get(type) ?? []).filter((f) => f !== fn))
  }

  close() {
    this.closed = true
    this.readyState = 2
  }

  emit(type: string) {
    if (type === 'open') this.readyState = 1
    ;(this.listeners.get(type) ?? []).forEach((fn) => fn(new Event(type)))
  }

  static reset() {
    FakeEventSource.instances = []
  }

  static get latest(): FakeEventSource {
    return FakeEventSource.instances[FakeEventSource.instances.length - 1]
  }
}

/** Makes fetch answer with each response in turn (the last one repeats). */
export function stubFetch(...responses: Array<{ status?: number; body?: unknown } | 'network-error'>) {
  let i = 0
  const fn = vi.fn(async () => {
    const r = responses[Math.min(i++, responses.length - 1)]
    if (r === 'network-error') throw new TypeError('Failed to fetch')
    const status = r.status ?? 200
    return new Response(JSON.stringify(r.body ?? {}), { status, headers: { 'Content-Type': 'application/json' } })
  })
  vi.stubGlobal('fetch', fn)
  return fn
}
