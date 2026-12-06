import { act, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { FakeEventSource, stubFetch, trackFixture } from './testSupport'

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
})

describe('App', () => {
  it('showsLoadingThenStatusMessageAndNextSteps', async () => {
    stubFetch({ body: trackFixture() })
    render(<App code="ABCD234EFG56" />)
    expect(screen.getByText(/loading/i)).toBeInTheDocument()

    expect(await screen.findByRole('heading', { name: /hello priya/i })).toBeInTheDocument()
    expect(screen.getByText(/it is in the queue/i)).toBeInTheDocument()
    expect(screen.getByText(/an adjuster will pick it up/i)).toBeInTheDocument()
    expect(screen.getByText(/CLM-1001/)).toBeInTheDocument()
  })

  it('awaitingDocuments_showsCalloutWithTheNote_notAStep', async () => {
    stubFetch({
      body: trackFixture({
        status: 'Awaiting Documents',
        statusDisplay: 'Awaiting Documents',
        message: 'We need more information from you to continue.',
        note: 'Please send the repair quote.',
        timeline: [
          { status: 'Lodged', display: 'Lodged', at: '2026-12-05T10:00:00Z' },
          { status: 'Under Assessment', display: 'Under Assessment', at: '2026-12-05T11:00:00Z' },
          { status: 'Awaiting Documents', display: 'Awaiting Documents', at: '2026-12-05T12:00:00Z' },
        ],
      }),
    })
    render(<App code="ABCD234EFG56" />)

    const callout = await screen.findByRole('note')
    expect(callout).toHaveTextContent('We need more information from you to continue.')
    expect(callout).toHaveTextContent('Please send the repair quote.')
    expect(screen.queryByRole('listitem', { name: /awaiting documents/i })).not.toBeInTheDocument()
  })

  it('rejected_showsTheNoteInTheCallout', async () => {
    stubFetch({
      body: trackFixture({
        status: 'Rejected',
        statusDisplay: 'Rejected',
        message: "We're sorry: we couldn't approve your claim.",
        note: 'Policy had lapsed',
        terminal: true,
        timeline: [
          { status: 'Lodged', display: 'Lodged', at: '2026-12-05T10:00:00Z' },
          { status: 'Rejected', display: 'Rejected', at: '2026-12-05T12:00:00Z' },
        ],
      }),
    })
    render(<App code="ABCD234EFG56" />)

    expect(await screen.findByRole('note')).toHaveTextContent('Policy had lapsed')
  })

  it('unknownCode_showsFriendlyNotFound', async () => {
    stubFetch({ status: 404, body: {} })
    render(<App code="NOSUCHCODE12" />)

    expect(await screen.findByRole('heading', { name: /we can't find that claim/i })).toBeInTheDocument()
    expect(screen.getByText(/check the link/i)).toBeInTheDocument()
  })

  it('noCodeInTheLink_explainsWhatToDo', () => {
    stubFetch({ body: trackFixture() })
    render(<App code="" />)

    expect(screen.getByRole('heading', { name: /open your tracking link/i })).toBeInTheDocument()
  })

  it('showsErrorBanner_andKeepsLastKnownData_whenARefreshFails', async () => {
    stubFetch({ body: trackFixture() }, 'network-error')
    render(<App code="ABCD234EFG56" />)
    await screen.findByRole('heading', { name: /hello priya/i })

    act(() => FakeEventSource.latest.emit('changed'))

    expect(await screen.findByRole('alert')).toHaveTextContent(/can't reach/i)
    expect(screen.getByRole('heading', { name: /hello priya/i })).toBeInTheDocument()
    expect(screen.getByText(/last updated/i)).toBeInTheDocument()
  })

  it('updatesAreAnnouncedInPoliteLiveRegion', async () => {
    stubFetch(
      { body: trackFixture() },
      {
        body: trackFixture({
          status: 'Under Assessment',
          statusDisplay: 'Under Assessment',
          timeline: [
            { status: 'Lodged', display: 'Lodged', at: '2026-12-05T10:00:00Z' },
            { status: 'Under Assessment', display: 'Under Assessment', at: '2026-12-05T11:00:00Z' },
          ],
        }),
      },
    )
    render(<App code="ABCD234EFG56" />)
    await screen.findByRole('heading', { name: /hello priya/i })
    const live = screen.getByRole('status')
    expect(live).toHaveAttribute('aria-live', 'polite')
    expect(live).toBeEmptyDOMElement() // nothing is announced for the first load

    act(() => FakeEventSource.latest.emit('changed'))

    await waitFor(() => expect(live).toHaveTextContent(/your claim is now under assessment/i))
  })
})
