/** The happy path, in order. Awaiting Documents and Rejected are not steps: the page shows them as a callout. */
export const STEPS = ['Lodged', 'Under Assessment', 'Approved', 'Repair in Progress', 'Settled']

interface Props {
  status: string
  /** Statuses the claim has been through, oldest first; used to place "current" when the status is a callout. */
  reached: string[]
}

export function Stepper({ status, reached }: Props) {
  const lastReachedStep = [...reached].reverse().find((s) => STEPS.includes(s))
  const current = STEPS.includes(status) ? status : (lastReachedStep ?? STEPS[0])
  const currentIndex = STEPS.indexOf(current)

  return (
    <ol className="stepper" aria-label="Claim progress">
      {STEPS.map((step, i) => {
        const state = i < currentIndex ? 'done' : i === currentIndex ? 'current' : 'upcoming'
        return (
          <li key={step} className={'step step-' + state} aria-current={state === 'current' ? 'step' : undefined}>
            <span>{step}</span>
            <span className="sr-only">
              {state === 'done' ? ' (done)' : state === 'current' ? ' (current step)' : ' (not yet)'}
            </span>
          </li>
        )
      })}
    </ol>
  )
}
