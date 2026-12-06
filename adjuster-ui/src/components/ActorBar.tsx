import { useState } from 'react'
import { getActor, setActor } from '../api'

/** Auth is out of scope: the adjuster says who they are, and that id is sent on every request and audited. */
export function ActorBar() {
  const [id, setId] = useState(getActor())
  return (
    <div className="actor-bar">
      <label>
        Adjuster ID{' '}
        <input
          value={id}
          placeholder="e.g. adj-priya"
          onChange={(e) => {
            setId(e.target.value)
            setActor(e.target.value)
          }}
        />
      </label>
      {!id.trim() && <span className="hint"> Enter your ID before making changes.</span>}
    </div>
  )
}
