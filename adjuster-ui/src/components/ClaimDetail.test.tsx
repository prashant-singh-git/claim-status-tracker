import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api'
import { claimFixture, underAssessment } from '../testFixtures'
import { ClaimDetail } from './ClaimDetail'

vi.mock('../api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api')>()),
  getClaim: vi.fn(),
  changeStatus: vi.fn(),
  retryNotification: vi.fn(),
  ackAlert: vi.fn(),
}))

beforeEach(() => {
  vi.mocked(api.getClaim).mockReset()
  vi.mocked(api.changeStatus).mockReset()
  vi.mocked(api.retryNotification).mockReset()
  vi.mocked(api.ackAlert).mockReset()
})

describe('ClaimDetail', () => {
  it('terminalClaim_showsNoStatusControls', async () => {
    vi.mocked(api.getClaim).mockResolvedValue(claimFixture({ status: 'Settled', allowedNext: [] }))
    render(<ClaimDetail claimNumber="CLM-1001" />)

    expect(await screen.findByText(/no further status changes/i)).toBeInTheDocument()
    expect(screen.queryByLabelText(/new status/i)).not.toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /update status/i })).not.toBeInTheDocument()
  })

  it('showsLoadingThenClaim_andTheTrackingLinkToShare', async () => {
    vi.mocked(api.getClaim).mockResolvedValue(claimFixture())
    render(<ClaimDetail claimNumber="CLM-1001" />)
    expect(screen.getByText(/loading claim/i)).toBeInTheDocument()

    expect(await screen.findByRole('heading', { name: /CLM-1001/ })).toBeInTheDocument()
    expect(screen.getByText('Priya Nair', { exact: false })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: /tracking link/i })).toHaveAttribute(
      'href',
      expect.stringContaining('/ABCD234EFG56'),
    )
  })

  it('showsErrorBanner_whenTheClaimCannotBeLoaded', async () => {
    vi.mocked(api.getClaim).mockRejectedValue(new api.ApiError(404, 'CLAIM_NOT_FOUND', 'No claim CLM-9'))
    render(<ClaimDetail claimNumber="CLM-9" />)

    expect(await screen.findByRole('alert')).toHaveTextContent('No claim CLM-9')
  })

  it('conflict_showsBanner_andRefreshesToCurrentState_keepingNote', async () => {
    vi.mocked(api.getClaim).mockResolvedValue(underAssessment)
    const current = claimFixture({
      ...underAssessment,
      version: 2,
      allowedNext: [{ status: 'Rejected', requiresNote: true }],
      status: 'Awaiting Documents',
      statusDisplay: 'Awaiting Documents',
    })
    vi.mocked(api.changeStatus).mockRejectedValue(
      new api.ApiError(409, 'VERSION_CONFLICT', 'This claim was changed by someone else', current),
    )
    render(<ClaimDetail claimNumber="CLM-1001" />)
    await userEvent.selectOptions(await screen.findByLabelText(/new status/i), 'Rejected')
    await userEvent.type(screen.getByLabelText(/sent to the customer/i), 'Policy lapsed')

    await userEvent.click(screen.getByRole('button', { name: /update status/i }))

    expect(await screen.findByText(/someone else updated this claim/i)).toBeInTheDocument()
    expect(screen.getByTestId('current-status')).toHaveTextContent('Awaiting Documents') // view replaced
    expect(screen.getByLabelText(/sent to the customer/i)).toHaveValue('Policy lapsed') // typing kept
    expect(api.getClaim).toHaveBeenCalledTimes(1) // used the server's "current", no extra fetch
  })

  it('failedNotification_showsRetry_andCallsApi', async () => {
    const failed = claimFixture({
      notifications: [
        { id: 'n-1', channel: 'EMAIL', recipient: 'p***@example.com', templateKey: 'claim-lodged',
          status: 'FAILED', attempts: 15, lastError: 'gave up after 15 attempt(s)', updatedAt: '2026-12-05T12:00:00Z' },
        { id: 'n-2', channel: 'SMS', recipient: '***0001', templateKey: 'claim-lodged',
          status: 'SENT', attempts: 1, lastError: null, updatedAt: '2026-12-05T10:00:05Z' },
      ],
    })
    vi.mocked(api.getClaim).mockResolvedValueOnce(failed).mockResolvedValue(claimFixture())
    vi.mocked(api.retryNotification).mockResolvedValue({ ...failed.notifications[0], status: 'PENDING', attempts: 0 })
    render(<ClaimDetail claimNumber="CLM-1001" />)

    const retryButtons = await screen.findAllByRole('button', { name: /retry/i })
    expect(retryButtons).toHaveLength(1) // only the FAILED one
    expect(screen.getByText('p***@example.com', { exact: false })).toBeInTheDocument()
    expect(screen.queryByText(/priya.n@example.com/)).not.toBeInTheDocument()

    await userEvent.click(retryButtons[0])

    expect(api.retryNotification).toHaveBeenCalledWith('n-1')
    await vi.waitFor(() => expect(api.getClaim).toHaveBeenCalledTimes(2)) // list refreshed
  })

  it('openAlert_showsBanner_andAcknowledges', async () => {
    const withAlert = claimFixture({
      alerts: [
        { id: 'a-1', type: 'NO_CONTACT', state: 'OPEN', notificationId: 'n-1', createdAt: '2026-12-05T10:00:00Z',
          message: 'No valid contact details for CLM-1001; the customer was not told.' },
        { id: 'a-0', type: 'DELIVERY_FAILED', state: 'RESOLVED', notificationId: 'n-0', createdAt: '2026-12-04T10:00:00Z',
          message: 'old resolved alert' },
      ],
    })
    vi.mocked(api.getClaim).mockResolvedValueOnce(withAlert).mockResolvedValue(claimFixture())
    vi.mocked(api.ackAlert).mockResolvedValue({} as api.AlertSummary)
    render(<ClaimDetail claimNumber="CLM-1001" />)

    const banner = await screen.findByRole('alert')
    expect(banner).toHaveTextContent(/the customer was not told/i)
    expect(screen.queryByText(/old resolved alert/)).not.toBeInTheDocument()

    await userEvent.click(within(banner).getByRole('button', { name: /acknowledge/i }))

    expect(api.ackAlert).toHaveBeenCalledWith('a-1')
    await vi.waitFor(() => expect(screen.queryByRole('alert')).not.toBeInTheDocument())
  })

  it('showsHistoryNewestFirst_withActorFromAndTo', async () => {
    vi.mocked(api.getClaim).mockResolvedValue({
      ...underAssessment,
      history: [...underAssessment.history].reverse(), // arrives oldest first: the screen must still sort
    })
    render(<ClaimDetail claimNumber="CLM-1001" />)

    const items = within(await screen.findByRole('list', { name: /history/i })).getAllByRole('listitem')
    expect(items).toHaveLength(2)
    expect(items[0]).toHaveTextContent(/Lodged → Under Assessment/)
    expect(items[0]).toHaveTextContent('adj-sam')
    expect(items[1]).toHaveTextContent(/Lodged/)
    expect(items[1]).toHaveTextContent('seed')
  })
})
