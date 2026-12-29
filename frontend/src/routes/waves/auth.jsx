// Wave AUTH. Auth shell: login/register/recovery/verify. Customer shell: profile.
import { Navigate, Route, useLocation } from "react-router-dom";
import PrivateRoute from "../PrivateRoute";
import LoginPage from "../../pages/auth/LoginPage";
import RegisterPage from "../../pages/auth/RegisterPage";
import ForgotPasswordPage from "../../pages/auth/ForgotPasswordPage";
import ResetPasswordPage from "../../pages/auth/ResetPasswordPage";
import VerifyEmailPage from "../../pages/auth/VerifyEmailPage";
import ProfilePage from "../../pages/auth/ProfilePage";

/** Alias that keeps the query string and hash (DEC-M18). */
function Alias({ to }) {
  const { search, hash } = useLocation();
  return <Navigate to={{ pathname: to, search, hash }} replace />;
}

export const groups = [
  {
    shell: 'auth',
    routes: [
      <Route key="login" path="/login" element={<LoginPage />} />,
      <Route key="register" path="/register" element={<RegisterPage />} />,
      <Route key="forgot" path="/forgot-password" element={<ForgotPasswordPage />} />,
      <Route key="reset" path="/reset-password" element={<ResetPasswordPage />} />,
      <Route key="verify" path="/verify-email" element={<VerifyEmailPage />} />,
    ],
    legacyRoutes: [],
  },
  {
    shell: 'customer',
    routes: [
      <Route key="profile" path="/me/profile" element={<PrivateRoute><ProfilePage /></PrivateRoute>} />,
      <Route key="profile-alias" path="/profile" element={<Alias to="/me/profile" />} />,
    ],
    legacyRoutes: [],
  },
];
