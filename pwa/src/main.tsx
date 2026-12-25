import { createRoot } from 'react-dom/client'
import './styles.css'
import { App } from './App'
import { applyTheme } from './prefs'
applyTheme()
if ('serviceWorker' in navigator && import.meta.env.PROD) navigator.serviceWorker.register('/sw.js').catch(() => {})
createRoot(document.getElementById('root')!).render(<App />)
