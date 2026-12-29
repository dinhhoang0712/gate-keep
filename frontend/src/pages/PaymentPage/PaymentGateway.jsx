import { useState, useEffect, useMemo } from "react";
import { useLocation, useNavigate, Link } from "react-router-dom";
import Header from "../../components/layout/Header";
import Footer from "../../components/layout/Footer";

export default function PaymentGateway() {
    const location = useLocation();
    const navigate = useNavigate();

    const bookingData = useMemo(() => location.state || {}, [location.state]);
    const txnRef        = bookingData.txnRef || null;
    const paymentUrl    = bookingData.paymentUrl || null;
    const amountCents   = bookingData.amountCents || 0;

    const eventName     = bookingData.eventName || "Sự kiện";
    const quantity      = bookingData.quantity || 1;
    const orderCode     = txnRef || bookingData.orderCode || "—";

    const displayAmount = amountCents > 0
        ? new Intl.NumberFormat("vi-VN", { maximumFractionDigits: 2 }).format(amountCents / 100) + "đ"
        : "0đ";

    const expiresAt = Date.parse(bookingData.expiresAt);
    const [now, setNow] = useState(Date.now);
    const timeLeft = Number.isFinite(expiresAt) ? Math.max(0, Math.ceil((expiresAt - now) / 1000)) : null;

    useEffect(() => {
        const t = setInterval(() => setNow(Date.now()), 1000);
        return () => clearInterval(t);
    }, []);

    const formatCountdown = (s) => {
        const m = Math.floor(s / 60).toString().padStart(2, "0");
        const sec = (s % 60).toString().padStart(2, "0");
        return `${m}:${sec}`;
    };

    if (!txnRef && !paymentUrl) {
        return (
            <div className="min-h-screen bg-[#F8FAFC] flex flex-col justify-between">
                <Header />
                <div className="flex-1 flex flex-col items-center justify-center gap-4 px-4 text-center">
                    <h2 className="text-xl font-bold text-slate-800">Không tìm thấy giao dịch</h2>
                    <p className="text-sm text-slate-500">Vui lòng bắt đầu lại từ trang đặt vé.</p>
                    <Link to="/home" className="px-6 py-2.5 rounded-xl bg-[#4353ff] text-white font-semibold text-sm hover:bg-indigo-700 transition">
                        Về trang chủ
                    </Link>
                </div>
                <Footer />
            </div>
        );
    }

    const hasValidPaymentUrl = Boolean(paymentUrl && /^https?:\/\//i.test(paymentUrl));

    return (
        <div className="bg-[#F8FAFC] text-slate-800 antialiased min-h-screen flex flex-col justify-between">
            <Header />

            <main className="max-w-5xl w-full mx-auto px-4 sm:px-6 lg:px-8 py-8 flex-1">
                <div className="mb-6">
                    <h1 className="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">Cổng thanh toán an toàn</h1>
                    <p className="text-xs sm:text-sm text-slate-500 mt-1">Bấm mở trang thanh toán VNPay để chọn ngân hàng, thẻ hoặc quét QR. Hệ thống sẽ tự động đối soát khi bạn quay về từ VNPay.</p>
                </div>

                <div className="grid grid-cols-1 lg:grid-cols-12 gap-8 items-start">
                    <div className="lg:col-span-7 bg-white rounded-3xl p-6 border border-slate-100 shadow-xl space-y-6">
                        <div className="bg-amber-50/80 border border-amber-200/70 rounded-2xl p-4 flex items-center justify-between">
                            <div>
                                <p className="text-[11px] font-bold text-amber-700 uppercase">Thời gian còn lại</p>
                                <p className="text-lg font-black text-amber-800 font-mono">{timeLeft === null ? 'Theo thời hạn trên VNPay' : formatCountdown(timeLeft)}</p>
                            </div>
                            <span className="text-xs font-semibold text-amber-700 bg-amber-100 px-3 py-1 rounded-full">Chờ mở VNPay</span>
                        </div>

                        <div className="flex flex-col items-center justify-center p-6 bg-slate-50/60 rounded-2xl border border-slate-100 space-y-4">
                            <div className="w-full max-w-sm bg-white p-5 rounded-2xl border-2 border-[#4353ff] shadow-md flex flex-col items-center justify-center gap-3 text-center">
                                {hasValidPaymentUrl ? (
                                    <a
                                        href={paymentUrl}
                                        className="w-full py-3 px-4 rounded-xl bg-gradient-to-r from-[#4353ff] to-indigo-600 text-white font-bold text-sm shadow hover:from-indigo-700 hover:to-indigo-800 transition"
                                    >
                                        Mở trang thanh toán VNPay
                                    </a>
                                ) : (
                                    <p className="text-xs text-slate-400">Chưa có đường dẫn thanh toán hợp lệ. Vui lòng kiểm tra lại đơn.</p>
                                )}
                                <p className="text-xs text-slate-500">
                                    Sau khi hoàn tất thanh toán trên VNPay, bạn sẽ được chuyển về trang kết quả để hệ thống xác nhận giao dịch và phát hành vé.
                                </p>
                            </div>
                            <div className="text-center space-y-1">
                                <p className="text-xs font-bold text-slate-700">Số tiền: <span className="text-base font-black text-[#4353ff]">{displayAmount}</span></p>
                                <p className="text-[11px] text-slate-400 font-mono">Mã giao dịch: <span className="font-bold text-slate-700">{orderCode}</span></p>
                            </div>
                        </div>

                        <div className="pt-2 flex flex-col sm:flex-row items-center justify-end gap-3">
                            <button onClick={() => navigate(-1)} className="w-full sm:w-auto px-5 py-3 rounded-2xl border border-slate-200 bg-white text-xs font-bold hover:bg-slate-50 transition" type="button">Quay lại</button>
                        </div>
                    </div>

                    <div className="lg:col-span-5 space-y-4">
                        <div className="bg-white rounded-3xl p-6 border border-slate-100 shadow-sm space-y-3 text-xs">
                            <h3 className="text-sm font-extrabold text-slate-900 pb-3 border-b border-slate-100">Chi tiết đơn hàng</h3>
                            <div className="flex justify-between"><span>Mã đơn</span><span className="font-mono font-bold">#{orderCode}</span></div>
                            <div className="flex justify-between"><span>Sự kiện</span><span className="font-bold">{eventName}</span></div>
                            <div className="flex justify-between"><span>Số lượng</span><span className="font-bold">{quantity} vé</span></div>
                            <div className="pt-3 border-t flex justify-between items-baseline"><span className="font-extrabold">Tổng tiền</span><span className="text-xl font-black text-[#4353ff]">{displayAmount}</span></div>
                        </div>
                    </div>
                </div>
            </main>

            <Footer />
        </div>
    );
}
