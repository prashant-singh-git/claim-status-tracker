import type { ClaimView } from './api'

export function claimFixture(overrides: Partial<ClaimView> = {}): ClaimView {
  return {
    claimNumber: 'CLM-1001',
    customerName: 'Priya Nair',
    description: 'Rear bumper damage',
    status: 'Lodged',
    statusDisplay: 'Lodged',
    version: 0,
    trackingCode: 'ABCD234EFG56',
    allowedNext: [{ status: 'Under Assessment', requiresNote: false }],
    history: [{ fromStatus: null, toStatus: 'Lodged', note: null, actor: 'seed', at: '2026-12-05T10:00:00Z' }],
    notifications: [],
    alerts: [],
    ...overrides,
  }
}

export const underAssessment = claimFixture({
  status: 'Under Assessment',
  statusDisplay: 'Under Assessment',
  version: 1,
  allowedNext: [
    { status: 'Awaiting Documents', requiresNote: true },
    { status: 'Approved', requiresNote: false },
    { status: 'Rejected', requiresNote: true },
  ],
  history: [
    { fromStatus: 'Lodged', toStatus: 'Under Assessment', note: null, actor: 'adj-sam', at: '2026-12-05T11:00:00Z' },
    { fromStatus: null, toStatus: 'Lodged', note: null, actor: 'seed', at: '2026-12-05T10:00:00Z' },
  ],
})
