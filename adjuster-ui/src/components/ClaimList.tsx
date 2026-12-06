import { useEffect, useState } from 'react'
import { listClaims } from '../api'
import { useAsync } from '../useAsync'
import { ErrorBanner } from './ErrorBanner'

interface Props {
  debounceMs?: number
}

export function ClaimList({ debounceMs = 300 }: Props) {
  const [text, setText] = useState('')
  const [term, setTerm] = useState('')

  // Wait for the typing to pause so a search of five letters is one request, not five.
  useEffect(() => {
    const t = setTimeout(() => setTerm(text), debounceMs)
    return () => clearTimeout(t)
  }, [text, debounceMs])

  const { data, error, loading, reload } = useAsync(() => listClaims(term), [term])

  return (
    <section>
      <label>
        Search claims{' '}
        <input
          type="search"
          aria-label="Search claims"
          placeholder="Claim number or customer name"
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
      </label>

      {error && <ErrorBanner message={error.message} onRetry={reload} />}
      {loading && !data && <p>Loading claims…</p>}

      {data && data.length === 0 && !error && <p>No claims match that search.</p>}
      {data && data.length > 0 && (
        <table>
          <thead>
            <tr>
              <th>Claim</th>
              <th>Customer</th>
              <th>Status</th>
              <th>Alerts</th>
            </tr>
          </thead>
          <tbody>
            {data.map((c) => (
              <tr key={c.claimNumber}>
                <td>
                  <a href={'#/claims/' + c.claimNumber}>{c.claimNumber}</a>
                </td>
                <td>{c.customerName}</td>
                <td>{c.status}</td>
                <td>
                  {c.openAlertCount > 0 && (
                    <span className="badge" aria-label={c.openAlertCount + ' open alert' + (c.openAlertCount === 1 ? '' : 's')}>
                      {c.openAlertCount}
                    </span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </section>
  )
}
