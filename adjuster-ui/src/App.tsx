import { useEffect, useState } from 'react'
import { ActorBar } from './components/ActorBar'
import { ClaimDetail } from './components/ClaimDetail'
import { ClaimList } from './components/ClaimList'
import { NewClaimForm } from './components/NewClaimForm'

/** Two screens do not need a router: the hash picks the screen, so links and the back button just work. */
function useHash(): string {
  const [hash, setHash] = useState(window.location.hash)
  useEffect(() => {
    const onChange = () => setHash(window.location.hash)
    window.addEventListener('hashchange', onChange)
    return () => window.removeEventListener('hashchange', onChange)
  }, [])
  return hash
}

export default function App() {
  const hash = useHash()
  const claimMatch = /^#\/claims\/(.+)$/.exec(hash)

  return (
    <main>
      <header>
        <h1>
          <a href="#/">Claims</a>
        </h1>
        <ActorBar />
      </header>
      {hash === '#/new' && <NewClaimForm onCreated={(id) => (window.location.hash = '#/claims/' + id)} />}
      {claimMatch && <ClaimDetail claimNumber={decodeURIComponent(claimMatch[1])} />}
      {!claimMatch && hash !== '#/new' && (
        <>
          <p>
            <a href="#/new">New claim</a>
          </p>
          <ClaimList />
        </>
      )}
    </main>
  )
}
