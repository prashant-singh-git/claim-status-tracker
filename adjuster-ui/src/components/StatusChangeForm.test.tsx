import { act, render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import * as api from '../api'
import { claimFixture, underAssessment } from '../testFixtures'
import { StatusChangeForm } from './StatusChangeForm'

vi.mock('../api', async (importOriginal) => ({
  ...(await importOriginal<typeof import('../api')>()),
  changeStatus: vi.fn(),
}))

beforeEach(() => {
  vi.mocked(api.changeStatus).mockReset()
})

const choose = (status: string) => userEvent.selectOptions(screen.getByLabelText(/new status/i), status)

describe('StatusChangeForm', () => {
  it('offersOnlyAllowedNextStatuses', () => {
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)

    const options = within(screen.getByLabelText(/new status/i)).getAllByRole('option').map((o) => o.textContent)
    expect(options).toEqual(['Choose a status…', 'Awaiting Documents', 'Approved', 'Rejected'])
  })

  it('rejectedSelection_requiresNote_beforeSubmit', async () => {
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    expect(screen.queryByLabelText(/sent to the customer/i)).not.toBeInTheDocument()

    await choose('Rejected')
    expect(screen.getByLabelText(/sent to the customer/i)).toBeInTheDocument()
    await userEvent.click(screen.getByRole('button', { name: /update status/i }))

    expect(await screen.findByText(/a note for the customer is required/i)).toBeInTheDocument()
    expect(api.changeStatus).not.toHaveBeenCalled()
  })

  it('whitespaceOnlyNote_isNotEnough', async () => {
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    await choose('Rejected')
    await userEvent.type(screen.getByLabelText(/sent to the customer/i), '   ')
    await userEvent.click(screen.getByRole('button', { name: /update status/i }))

    expect(await screen.findByText(/a note for the customer is required/i)).toBeInTheDocument()
    expect(api.changeStatus).not.toHaveBeenCalled()
  })

  it('submitsTheClaimVersion_andReportsTheNewClaim', async () => {
    const updated = claimFixture({ status: 'Approved', version: 2 })
    vi.mocked(api.changeStatus).mockResolvedValue(updated)
    const onChanged = vi.fn()
    render(<StatusChangeForm claim={underAssessment} onChanged={onChanged} />)

    await choose('Approved')
    await userEvent.click(screen.getByRole('button', { name: /update status/i }))

    expect(api.changeStatus).toHaveBeenCalledWith('CLM-1001', { toStatus: 'Approved', note: undefined, version: 1 })
    await vi.waitFor(() => expect(onChanged).toHaveBeenCalledWith(updated))
  })

  it('submit_showsPendingState_andDisablesForm', async () => {
    let resolve!: (c: api.ClaimView) => void
    vi.mocked(api.changeStatus).mockReturnValue(new Promise((r) => (resolve = r)))
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    await choose('Approved')

    await userEvent.click(screen.getByRole('button', { name: /update status/i }))

    const pending = await screen.findByRole('button', { name: /updating/i })
    expect(pending).toBeDisabled()
    expect(screen.getByLabelText(/new status/i)).toBeDisabled()
    await act(async () => resolve(claimFixture({ status: 'Approved', version: 2 })))
    expect(screen.getByRole('button', { name: /update status/i })).toBeEnabled() // pending state ends
  })

  it('serverValidationError_isShownNextToNote', async () => {
    vi.mocked(api.changeStatus).mockRejectedValue(
      new api.ApiError(422, 'NOTE_REQUIRED', 'A note for the customer is required when moving to Rejected'),
    )
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    await choose('Rejected')
    await userEvent.type(screen.getByLabelText(/sent to the customer/i), 'Policy lapsed')
    await userEvent.click(screen.getByRole('button', { name: /update status/i }))

    const field = screen.getByLabelText(/sent to the customer/i)
    expect(await screen.findByText(/required when moving to rejected/i)).toBeInTheDocument()
    expect(field).toHaveAttribute('aria-invalid', 'true')
    expect(field).toHaveValue('Policy lapsed') // what was typed is not lost
    expect(screen.getByRole('button', { name: /update status/i })).toBeEnabled()
  })

  it('otherServerErrors_areShownInABanner', async () => {
    vi.mocked(api.changeStatus).mockRejectedValue(
      new api.ApiError(422, 'INVALID_TRANSITION', 'Cannot move from Lodged to Settled'),
    )
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    await choose('Approved')
    await userEvent.click(screen.getByRole('button', { name: /update status/i }))

    expect(await screen.findByRole('alert')).toHaveTextContent('Cannot move from Lodged to Settled')
  })

  it('aNoteTypedForOneStatus_isNeverSentWithAnother', async () => {
    vi.mocked(api.changeStatus).mockResolvedValue(claimFixture({ status: 'Approved', version: 2 }))
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    await choose('Rejected')
    await userEvent.type(screen.getByLabelText(/sent to the customer/i), 'Policy excludes hail damage')

    await choose('Approved') // changed their mind: the note field disappears

    await userEvent.click(screen.getByRole('button', { name: /update status/i }))
    expect(api.changeStatus).toHaveBeenCalledWith('CLM-1001', { toStatus: 'Approved', note: undefined, version: 1 })
    await choose('Rejected')
    expect(screen.getByLabelText(/sent to the customer/i)).toHaveValue('') // and it is not resurrected later
  })

  it('aMessageFromTheLastAttempt_clearsWhenTheAdjusterStartsSomethingElse', async () => {
    vi.mocked(api.changeStatus).mockRejectedValue(
      new api.ApiError(422, 'INVALID_TRANSITION', 'Cannot move from Lodged to Settled'),
    )
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    await choose('Approved')
    await userEvent.click(screen.getByRole('button', { name: /update status/i }))
    expect(await screen.findByRole('alert')).toBeInTheDocument()

    await choose('Awaiting Documents') // a new action: the old error is no longer relevant

    expect(screen.queryByRole('alert')).not.toBeInTheDocument()
  })

  it('theNoteErrorClearsAsSoonAsTheAdjusterTypesTheNote', async () => {
    render(<StatusChangeForm claim={underAssessment} onChanged={vi.fn()} />)
    await choose('Rejected')
    await userEvent.click(screen.getByRole('button', { name: /update status/i }))
    expect(await screen.findByText(/a note for the customer is required/i)).toBeInTheDocument()

    await userEvent.type(screen.getByLabelText(/sent to the customer/i), 'x')

    expect(screen.queryByText(/a note for the customer is required/i)).not.toBeInTheDocument()
  })
})
