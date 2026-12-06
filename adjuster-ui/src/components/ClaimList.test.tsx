import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api'
import { ClaimList } from './ClaimList'

vi.mock('../api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api')>()),
  listClaims: vi.fn(),
}))

const rows: api.ClaimSummary[] = [
  { claimNumber: 'CLM-1001', customerName: 'Priya Nair', status: 'Lodged', openAlertCount: 0 },
  { claimNumber: 'CLM-1003', customerName: 'Elena Rossi', status: 'Under Assessment', openAlertCount: 2 },
]

beforeEach(() => {
  vi.mocked(api.listClaims).mockReset()
})

describe('ClaimList', () => {
  it('showsLoadingThenRows', async () => {
    let resolve!: (v: api.ClaimSummary[]) => void
    vi.mocked(api.listClaims).mockReturnValue(new Promise((r) => (resolve = r)))

    render(<ClaimList debounceMs={0} />)
    expect(screen.getByText(/loading claims/i)).toBeInTheDocument()

    resolve(rows)
    expect(await screen.findByText('CLM-1001')).toBeInTheDocument()
    expect(screen.getByText('Elena Rossi')).toBeInTheDocument()
    expect(screen.queryByText(/loading claims/i)).not.toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'CLM-1001' })).toHaveAttribute('href', '#/claims/CLM-1001')
  })

  it('showsErrorBannerWithRetry_whenApiFails', async () => {
    vi.mocked(api.listClaims)
      .mockRejectedValueOnce(new api.ApiError(0, 'NETWORK', 'Cannot reach the claims service.'))
      .mockResolvedValueOnce(rows)

    render(<ClaimList debounceMs={0} />)

    expect(await screen.findByRole('alert')).toHaveTextContent('Cannot reach the claims service.')
    await userEvent.click(screen.getByRole('button', { name: /try again/i }))
    expect(await screen.findByText('CLM-1001')).toBeInTheDocument()
    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('filtersBySearchTerm', async () => {
    vi.mocked(api.listClaims).mockResolvedValue(rows)
    render(<ClaimList debounceMs={10} />)
    await screen.findByText('CLM-1001')

    await userEvent.type(screen.getByRole('searchbox', { name: /search/i }), 'elena')

    await waitFor(() => expect(api.listClaims).toHaveBeenLastCalledWith('elena'))
    // typing five letters must not fire five requests: the calls are debounced
    expect(vi.mocked(api.listClaims).mock.calls.length).toBeLessThan(5)
  })

  it('showsAlertBadge_forClaimsWithOpenAlerts', async () => {
    vi.mocked(api.listClaims).mockResolvedValue(rows)
    render(<ClaimList debounceMs={0} />)

    expect(await screen.findByLabelText('2 open alerts')).toBeInTheDocument()
    expect(screen.getAllByLabelText(/open alert/i)).toHaveLength(1) // CLM-1001 has none, so no badge
  })

  it('showsAnEmptyState_whenNothingMatches', async () => {
    vi.mocked(api.listClaims).mockResolvedValue([])
    render(<ClaimList debounceMs={0} />)

    expect(await screen.findByText(/no claims match/i)).toBeInTheDocument()
  })
})
