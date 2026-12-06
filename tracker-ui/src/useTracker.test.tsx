import { act, renderHook, waitFor } from '@testing-library/react'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import { FakeEventSource, stubFetch, trackFixture } from './testSupport'
import { useTracker } from './useTracker'

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
})

describe('useTracker', () => {
  it('loadsTheClaim_andOpensTheLiveStream', async () => {
    stubFetch({ body: trackFixture() })
    const { result } = renderHook(() => useTracker('ABCD234EFG56'))
    expect(result.current.loading).toBe(true)

    await waitFor(() => expect(result.current.data?.status).toBe('Lodged'))
    expect(result.current.loading).toBe(false)
    expect(result.current.lastUpdated).toBeInstanceOf(Date)
    expect(FakeEventSource.latest.url).toBe('/api/track/ABCD234EFG56/events')
  })

  it('refetchesWhenChangedEventArrives', async () => {
    const fetchMock = stubFetch(
      { body: trackFixture() },
      { body: trackFixture({ status: 'Approved', statusDisplay: 'Approved' }) },
    )
    const { result } = renderHook(() => useTracker('ABCD234EFG56'))
    await waitFor(() => expect(result.current.data?.status).toBe('Lodged'))

    act(() => FakeEventSource.latest.emit('changed'))

    await waitFor(() => expect(result.current.data?.status).toBe('Approved'))
    expect(fetchMock).toHaveBeenCalledTimes(2)
  })

  it('fallsBackToPolling_whenStreamErrors_thenStopsOnceItReconnects', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    const fetchMock = stubFetch({ body: trackFixture() })
    const { result } = renderHook(() => useTracker('ABCD234EFG56'))
    await waitFor(() => expect(result.current.data).toBeDefined())
    expect(fetchMock).toHaveBeenCalledTimes(1)

    act(() => FakeEventSource.latest.emit('error'))
    await act(async () => {
      await vi.advanceTimersByTimeAsync(30_000)
    })
    expect(fetchMock).toHaveBeenCalledTimes(2) // polled once after 30 s

    act(() => FakeEventSource.latest.emit('open')) // the stream is back
    expect(fetchMock).toHaveBeenCalledTimes(3) // one catch-up fetch on reconnect
    await act(async () => {
      await vi.advanceTimersByTimeAsync(90_000)
    })
    expect(fetchMock).toHaveBeenCalledTimes(3) // and no more polling
  })

  it('reopensAStreamTheBrowserGaveUpOn', async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true })
    stubFetch({ body: trackFixture() })
    const { result } = renderHook(() => useTracker('ABCD234EFG56'))
    await waitFor(() => expect(result.current.data).toBeDefined())
    const first = FakeEventSource.latest

    first.readyState = 2 // CLOSED: the browser will not retry by itself
    act(() => first.emit('error'))
    await act(async () => {
      await vi.advanceTimersByTimeAsync(30_000)
    })

    expect(FakeEventSource.instances.length).toBe(2)
    expect(first.closed).toBe(true)
  })

  it('keepsLastKnownData_andReportsAnError_whenARefreshFails', async () => {
    stubFetch({ body: trackFixture() }, 'network-error')
    const { result } = renderHook(() => useTracker('ABCD234EFG56'))
    await waitFor(() => expect(result.current.data?.status).toBe('Lodged'))

    act(() => FakeEventSource.latest.emit('changed'))

    await waitFor(() => expect(result.current.error).toBeDefined())
    expect(result.current.data?.status).toBe('Lodged') // still on screen
    expect(result.current.notFound).toBe(false)
  })

  it('unknownCode_isNotFound_andOpensNoStream', async () => {
    stubFetch({ status: 404, body: { code: 'TRACKING_CODE_NOT_FOUND' } })
    const { result } = renderHook(() => useTracker('NOSUCHCODE12'))

    await waitFor(() => expect(result.current.notFound).toBe(true))
    expect(result.current.data).toBeUndefined()
    expect(FakeEventSource.instances.every((s) => s.closed)).toBe(true)
  })

  it('closesTheStreamOnUnmount', async () => {
    stubFetch({ body: trackFixture() })
    const { unmount } = renderHook(() => useTracker('ABCD234EFG56'))
    await waitFor(() => expect(FakeEventSource.instances.length).toBe(1))

    unmount()

    expect(FakeEventSource.latest.closed).toBe(true)
  })
})
