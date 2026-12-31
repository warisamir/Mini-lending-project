import '@fontsource-variable/anek-latin/standard.css'
import './styles.css'
import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import { App } from './App'

async function start() {
  const root = createRoot(document.getElementById('root')!)
  // "npm run preview-data" shows every screen with made-up data and no login. Never part of a real build.
  if (import.meta.env.MODE === 'preview') {
    const { previewSignIn, PreviewBar } = await import('./preview/preview')
    root.render(<StrictMode><App signIn={previewSignIn} extra={<PreviewBar />} /></StrictMode>)
    return
  }
  const { signIn } = await import('./auth/keycloak')
  root.render(<StrictMode><App signIn={signIn} /></StrictMode>)
}

void start()
