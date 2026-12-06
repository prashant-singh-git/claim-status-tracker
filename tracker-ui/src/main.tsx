import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import './styles.css'

// The tracking link is http://host/<code>
const code = decodeURIComponent(window.location.pathname.replace(/^\/+|\/+$/g, ''))

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App code={code} />
  </StrictMode>,
)
