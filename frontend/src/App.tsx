import { Route, Routes } from 'react-router-dom';
import { Header } from './components/Header';
import { EmailVerificationBanner } from './components/EmailVerificationBanner';
import { ManagerRoute } from './components/ManagerRoute';
import { ProtectedRoute } from './components/ProtectedRoute';
import { AdminUsersPage } from './pages/AdminUsersPage';
import { CheckinScannerPage } from './pages/CheckinScannerPage';
import { CheckoutPage } from './pages/CheckoutPage';
import { EventDetailPage } from './pages/EventDetailPage';
import { EventListPage } from './pages/EventListPage';
import { ForgotPasswordPage } from './pages/ForgotPasswordPage';
import { LoginPage } from './pages/LoginPage';
import { ManageEventPage } from './pages/ManageEventPage';
import { ManageEventsPage } from './pages/ManageEventsPage';
import { MyTicketsPage } from './pages/MyTicketsPage';
import { NotFoundPage } from './pages/NotFoundPage';
import { PaymentResultPage } from './pages/PaymentResultPage';
import { RegisterPage } from './pages/RegisterPage';
import { ResetPasswordPage } from './pages/ResetPasswordPage';
import { VerifyEmailPage } from './pages/VerifyEmailPage';

export function App() {
  return (
    <div className="app-shell">
      <Header />
      <EmailVerificationBanner />
      <main className="app-main">
        <Routes>
          <Route path="/" element={<EventListPage />} />
          <Route path="/events/:eventId" element={<EventDetailPage />} />
          <Route
            path="/checkout/:reservationId"
            element={
              <ProtectedRoute>
                <CheckoutPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/my-tickets"
            element={
              <ProtectedRoute>
                <MyTicketsPage />
              </ProtectedRoute>
            }
          />
          <Route
            path="/payment/result"
            element={
              <ProtectedRoute>
                <PaymentResultPage />
              </ProtectedRoute>
            }
          />
          <Route path="/checkin" element={<CheckinScannerPage />} />
          <Route path="/login" element={<LoginPage />} />
          <Route path="/register" element={<RegisterPage />} />
          <Route path="/verify-email" element={<VerifyEmailPage />} />
          <Route path="/forgot-password" element={<ForgotPasswordPage />} />
          <Route path="/reset-password" element={<ResetPasswordPage />} />
          <Route
            path="/manage"
            element={
              <ManagerRoute>
                <ManageEventsPage />
              </ManagerRoute>
            }
          />
          <Route
            path="/manage/events/:eventId"
            element={
              <ManagerRoute>
                <ManageEventPage />
              </ManagerRoute>
            }
          />
          <Route
            path="/admin/users"
            element={
              <ManagerRoute adminOnly>
                <AdminUsersPage />
              </ManagerRoute>
            }
          />
          <Route path="*" element={<NotFoundPage />} />
        </Routes>
      </main>
      <footer className="app-footer">
        <p>GateKeep</p>
      </footer>
    </div>
  );
}
