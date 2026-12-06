import { FormEvent, useEffect, useState } from 'react'
import { ApiError, ClaimView, changeStatus } from '../api'
import { ErrorBanner } from './ErrorBanner'

interface Props {
  claim: ClaimView
  /** Called with the claim as the server now has it: after success, or after a version conflict. */
  onChanged: (claim: ClaimView) => void
}

/**
 * Offers only the statuses the server says are allowed next. The note check here is a convenience: the server
 * stays the authority and its answer is shown too.
 */
export function StatusChangeForm({ claim, onChanged }: Props) {
  const [toStatus, setToStatus] = useState('')
  const [note, setNote] = useState('')
  const [noteError, setNoteError] = useState<string>()
  const [banner, setBanner] = useState<string>()
  const [pending, setPending] = useState(false)

  const selected = claim.allowedNext.find((n) => n.status === toStatus)

  // After a conflict the claim is replaced: keep the typed note, drop a selection that is no longer allowed.
  useEffect(() => {
    if (toStatus && !claim.allowedNext.some((n) => n.status === toStatus)) {
      setToStatus('')
      setNote('') // the note was written for a status that is no longer on offer
    }
  }, [claim, toStatus])

  if (claim.allowedNext.length === 0) {
    return <p>This claim is closed. No further status changes are possible.</p>
  }

  async function submit(e: FormEvent) {
    e.preventDefault()
    setBanner(undefined)
    setNoteError(undefined)
    if (!selected) {
      setBanner('Choose the status to move this claim to.')
      return
    }
    const trimmed = note.trim()
    if (selected.requiresNote && !trimmed) {
      setNoteError('A note for the customer is required for this status')
      return
    }
    setPending(true)
    try {
      const updated = await changeStatus(claim.claimNumber, {
        toStatus: selected.status,
        note: selected.requiresNote ? trimmed || undefined : undefined, // a hidden note is never sent
        version: claim.version,
      })
      setToStatus('')
      setNote('')
      onChanged(updated)
    } catch (err) {
      if (err instanceof ApiError && err.code === 'VERSION_CONFLICT') {
        setBanner('Someone else updated this claim while you were working. The page now shows the latest state; check it and submit again.')
        if (err.current) onChanged(err.current)
      } else if (err instanceof ApiError && err.code === 'NOTE_REQUIRED') {
        setNoteError(err.message)
      } else {
        setBanner(err instanceof Error ? err.message : 'The status could not be changed.')
      }
    } finally {
      setPending(false)
    }
  }

  return (
    <form onSubmit={submit} noValidate>
      <h3>Change status</h3>
      {banner && <ErrorBanner message={banner} />}

      <label>
        New status
        <select
          value={toStatus}
          onChange={(e) => {
            const next = claim.allowedNext.find((n) => n.status === e.target.value)
            setToStatus(e.target.value)
            if (!next?.requiresNote) setNote('') // its field is about to disappear: drop what was typed
            setNoteError(undefined)
            setBanner(undefined) // a new action: the last attempt's message no longer applies
          }}
          disabled={pending}
        >
          <option value="">Choose a status…</option>
          {claim.allowedNext.map((n) => (
            <option key={n.status} value={n.status}>
              {n.status}
            </option>
          ))}
        </select>
      </label>

      {selected?.requiresNote && (
        <>
          <label>
            Sent to the customer (shown on their tracker and in the message)
            <textarea
              value={note}
              onChange={(e) => {
                setNote(e.target.value)
                setNoteError(undefined)
              }}
              disabled={pending}
              aria-invalid={noteError ? 'true' : 'false'}
              aria-describedby={noteError ? 'note-error' : undefined}
            />
          </label>
          {noteError && (
            <p id="note-error" className="field-error">
              {noteError}
            </p>
          )}
        </>
      )}

      <button type="submit" disabled={pending}>
        {pending ? 'Updating…' : 'Update status'}
      </button>
    </form>
  )
}
