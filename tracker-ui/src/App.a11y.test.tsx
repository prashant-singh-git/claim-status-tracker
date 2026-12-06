import { render, screen } from '@testing-library/react'
import { readFileSync } from 'node:fs'
import { axe } from 'vitest-axe'
import { beforeEach, describe, expect, it, vi } from 'vitest'
import App from './App'
import { FakeEventSource, stubFetch, trackFixture } from './testSupport'

beforeEach(() => {
  FakeEventSource.reset()
  vi.stubGlobal('EventSource', FakeEventSource)
})

// jsdom has no canvas or layout, so axe's colour-contrast rule cannot run here; the palette test below covers it.
const check = (el: Element) => axe(el, { rules: { 'color-contrast': { enabled: false } } })

describe('accessibility', () => {
  it('control: the checker does flag a real violation', async () => {
    const { container } = render(<img src="x.png" />)

    expect((await check(container)).violations.map((v) => v.id)).toContain('image-alt')
  })

  it('hasNoAxeViolations_inProgress', async () => {
    stubFetch({ body: trackFixture() })
    const { container } = render(<App code="ABCD234EFG56" />)
    await screen.findByRole('heading', { name: /hello priya/i })

    expect((await check(container)).violations).toEqual([])
  })

  it('hasNoAxeViolations_withACallout', async () => {
    stubFetch({ body: trackFixture({ status: 'Rejected', statusDisplay: 'Rejected', note: 'Policy had lapsed' }) })
    const { container } = render(<App code="ABCD234EFG56" />)
    await screen.findByRole('note')

    expect((await check(container)).violations).toEqual([])
  })

  it('hasNoAxeViolations_notFound', async () => {
    stubFetch({ status: 404, body: {} })
    const { container } = render(<App code="NOSUCHCODE12" />)
    await screen.findByRole('heading', { name: /can't find/i })

    expect((await check(container)).violations).toEqual([])
  })

  // jsdom cannot compute rendered colours, so axe skips its contrast rule here. Check the palette itself instead.
  it('everyTextAndBackgroundPairMeetsWcagAA_4_5to1', () => {
    const css = readFileSync('src/styles.css', 'utf8')
    const colour = (name: string) => {
      const m = new RegExp('--' + name + ':\\s*(#[0-9a-fA-F]{6})').exec(css)
      if (!m) throw new Error('missing --' + name + ' in styles.css')
      return m[1]
    }
    const luminance = (hex: string) => {
      const [r, g, b] = [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16) / 255).map((c) =>
        c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4))
      return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }
    const ratio = (a: string, b: string) => {
      const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x)
      return (hi + 0.05) / (lo + 0.05)
    }
    const pairs: Array<[string, string]> = [
      ['text', 'page'], ['muted', 'page'], ['link', 'page'], ['text', 'card'], ['muted', 'card'],
      ['done-text', 'done-bg'], ['current-text', 'current-bg'], ['callout-text', 'callout-bg'],
      ['error-text', 'error-bg'], ['upcoming-text', 'page'],
    ]
    for (const [fg, bg] of pairs) {
      expect(ratio(colour(fg), colour(bg)), fg + ' on ' + bg).toBeGreaterThanOrEqual(4.5)
    }
  })
})
