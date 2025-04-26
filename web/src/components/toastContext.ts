import { createContext, useContext } from 'react'

export type ToastKind = 'error' | 'info' | 'success'

export interface ToastApi {
  /** Shows a short, dismissible message. */
  notify: (message: string, kind?: ToastKind) => void
}

export const ToastContext = createContext<ToastApi | null>(null)

export function useToasts(): ToastApi {
  const context = useContext(ToastContext)
  if (context === null) {
    throw new Error('useToasts must be used inside <ToastProvider>')
  }
  return context
}
