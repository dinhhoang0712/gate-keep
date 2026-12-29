import AppRoutes from './routes/AppRoutes'
import { ToastProvider } from './components/ui'

// Each shell (src/components/layout) owns the <main id="main-content"> landmark and the skip link.
export default function App() {
  return (
    <ToastProvider>
      <AppRoutes />
    </ToastProvider>
  )
}
