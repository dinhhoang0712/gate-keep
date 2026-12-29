// Wave BUY: ticket selection, checkout, payment gateway hand-off and payment result (new shell, no legacy header/footer).
import { Route } from "react-router-dom";
import PrivateRoute from "../PrivateRoute";
import CheckoutPage from "../../pages/buy/CheckoutPage";
import TicketSelectPage from "../../pages/buy/TicketSelectPage";
import PaymentGatewayPage from "../../pages/buy/PaymentGatewayPage";
import PaymentResultPage from "../../pages/buy/PaymentResultPage";

export const groups = [{
  shell: 'customer',
  routes: [
    <Route key="select" path="/checkout/new/:eventId" element={<TicketSelectPage />} />,
    <Route key="checkout" path="/checkout/:id" element={<PrivateRoute><CheckoutPage /></PrivateRoute>} />,
    <Route key="gateway" path="/payment-gateway" element={<PrivateRoute><PaymentGatewayPage /></PrivateRoute>} />,
    <Route key="result" path="/payment-result" element={<PrivateRoute><PaymentResultPage /></PrivateRoute>} />,
    <Route key="result2" path="/payment/result" element={<PrivateRoute><PaymentResultPage /></PrivateRoute>} />,
  ],
  legacyRoutes: [],
}];
