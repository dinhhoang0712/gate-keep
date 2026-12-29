import { createContext, useContext } from 'react';

export const ToastContext = createContext(null);
/** const toast = useToast(); toast({ tone: 'success', title: 'Đã lưu' }) */
export function useToast() {
  const ctx = useContext(ToastContext);
  if (!ctx) throw new Error('useToast phải được dùng bên trong ToastProvider');
  return ctx;
}
