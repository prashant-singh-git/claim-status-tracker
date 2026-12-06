import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api'
import { NewClaimForm } from './NewClaimForm'

vi.mock('../api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api')>()),
  createClaim: vi.fn(),
}))

beforeEach(() => {
  vi.mocked(api.createClaim).mockReset()
})

describe('NewClaimForm', () => {
  it('requiresName_andShowsValidationError', async () => {
    const onCreated = vi.fn()
    render(<NewClaimForm onCreated={onCreated} />)

    await userEvent.click(screen.getByRole('button', { name: /create claim/i }))

    expect(await screen.findByText(/customer name is required/i)).toBeInTheDocument()
    expect(screen.getByLabelText(/customer name/i)).toHaveAttribute('aria-invalid', 'true')
    expect(api.createClaim).not.toHaveBeenCalled()
    expect(onCreated).not.toHaveBeenCalled()
  })

  it('submitsAndNavigatesToNewClaim', async () => {
    vi.mocked(api.createClaim).mockResolvedValue({ claimNumber: 'CLM-1004' } as api.ClaimView)
    const onCreated = vi.fn()
    render(<NewClaimForm onCreated={onCreated} />)

    await userEvent.type(screen.getByLabelText(/customer name/i), 'Sam Lee')
    await userEvent.type(screen.getByLabelText(/^email address/i), 'sam@example.com')
    await userEvent.click(screen.getByLabelText(/agreed to receive email/i))
    await userEvent.click(screen.getByRole('button', { name: /create claim/i }))

    expect(api.createClaim).toHaveBeenCalledWith({
      customerName: 'Sam Lee',
      email: 'sam@example.com',
      phone: '',
      emailOptIn: true,
      smsOptIn: false,
      description: '',
    })
    await vi.waitFor(() => expect(onCreated).toHaveBeenCalledWith('CLM-1004'))
  })

  it('showsTheServerMessage_whenCreateFails_andKeepsWhatWasTyped', async () => {
    vi.mocked(api.createClaim).mockRejectedValue(
      new api.ApiError(0, 'ACTOR_REQUIRED', 'Enter your adjuster ID at the top of the page before making changes.'),
    )
    render(<NewClaimForm onCreated={vi.fn()} />)

    await userEvent.type(screen.getByLabelText(/customer name/i), 'Sam Lee')
    await userEvent.click(screen.getByRole('button', { name: /create claim/i }))

    expect(await screen.findByRole('alert')).toHaveTextContent(/adjuster id/i)
    expect(screen.getByLabelText(/customer name/i)).toHaveValue('Sam Lee')
  })
})
