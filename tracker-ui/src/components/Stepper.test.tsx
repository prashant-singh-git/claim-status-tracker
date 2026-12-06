import { render, screen, within } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { Stepper } from './Stepper'

describe('Stepper', () => {
  it('marksCurrentStepWithAriaCurrent', () => {
    render(<Stepper status="Approved" reached={['Lodged', 'Under Assessment', 'Approved']} />)

    const items = within(screen.getByRole('list', { name: /claim progress/i })).getAllByRole('listitem')
    expect(items.map((i) => i.textContent)).toEqual([
      expect.stringContaining('Lodged'),
      expect.stringContaining('Under Assessment'),
      expect.stringContaining('Approved'),
      expect.stringContaining('Repair in Progress'),
      expect.stringContaining('Settled'),
    ])
    const current = items.filter((i) => i.getAttribute('aria-current') === 'step')
    expect(current).toHaveLength(1)
    expect(current[0]).toHaveTextContent('Approved')
  })

  it('tellsScreenReadersWhichStepsAreDoneAndWhichAreAhead', () => {
    render(<Stepper status="Under Assessment" reached={['Lodged', 'Under Assessment']} />)

    expect(screen.getByText('Lodged').closest('li')).toHaveTextContent(/done/i)
    expect(screen.getByText('Settled').closest('li')).toHaveTextContent(/not yet/i)
  })

  it('awaitingDocuments_isNotAStep_andTheLastReachedStepStaysCurrent', () => {
    render(<Stepper status="Awaiting Documents" reached={['Lodged', 'Under Assessment', 'Awaiting Documents']} />)

    expect(screen.queryByText('Awaiting Documents')).not.toBeInTheDocument()
    const current = screen.getAllByRole('listitem').find((i) => i.getAttribute('aria-current') === 'step')
    expect(current).toHaveTextContent('Under Assessment')
  })

  it('rejected_isNotAStep', () => {
    render(<Stepper status="Rejected" reached={['Lodged', 'Under Assessment', 'Rejected']} />)

    expect(screen.queryByText('Rejected')).not.toBeInTheDocument()
  })
})
