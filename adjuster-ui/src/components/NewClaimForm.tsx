import { FormEvent, useState } from 'react'
import { createClaim } from '../api'
import { ErrorBanner } from './ErrorBanner'

interface Props {
  onCreated: (claimNumber: string) => void
}

export function NewClaimForm({ onCreated }: Props) {
  const [customerName, setCustomerName] = useState('')
  const [email, setEmail] = useState('')
  const [phone, setPhone] = useState('')
  const [emailOptIn, setEmailOptIn] = useState(false)
  const [smsOptIn, setSmsOptIn] = useState(false)
  const [description, setDescription] = useState('')
  const [nameError, setNameError] = useState<string>()
  const [serverError, setServerError] = useState<string>()
  const [saving, setSaving] = useState(false)

  async function submit(e: FormEvent) {
    e.preventDefault()
    setServerError(undefined)
    if (!customerName.trim()) {
      setNameError('Customer name is required')
      return
    }
    setNameError(undefined)
    setSaving(true)
    try {
      const claim = await createClaim({
        customerName: customerName.trim(),
        email: email.trim(),
        phone: phone.trim(),
        emailOptIn,
        smsOptIn,
        description: description.trim(),
      })
      onCreated(claim.claimNumber)
    } catch (err) {
      setServerError(err instanceof Error ? err.message : 'Could not create the claim.')
    } finally {
      setSaving(false)
    }
  }

  return (
    <form onSubmit={submit} noValidate>
      <h2>New claim</h2>
      {serverError && <ErrorBanner message={serverError} />}

      <label>
        Customer name
        <input
          value={customerName}
          onChange={(e) => setCustomerName(e.target.value)}
          aria-invalid={nameError ? 'true' : 'false'}
          aria-describedby={nameError ? 'name-error' : undefined}
        />
      </label>
      {nameError && (
        <p id="name-error" className="field-error">
          {nameError}
        </p>
      )}

      <label>
        Email address
        <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} />
      </label>
      <label>
        <input type="checkbox" checked={emailOptIn} onChange={(e) => setEmailOptIn(e.target.checked)} />
        Customer has agreed to receive email
      </label>

      <label>
        Mobile number (international format, e.g. +15550000001)
        <input value={phone} onChange={(e) => setPhone(e.target.value)} />
      </label>
      <label>
        <input type="checkbox" checked={smsOptIn} onChange={(e) => setSmsOptIn(e.target.checked)} />
        Customer has agreed to receive SMS
      </label>

      <label>
        What happened
        <textarea value={description} onChange={(e) => setDescription(e.target.value)} />
      </label>

      <button type="submit" disabled={saving}>
        {saving ? 'Creating…' : 'Create claim'}
      </button>
    </form>
  )
}
