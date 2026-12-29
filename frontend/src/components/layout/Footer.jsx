import { Link } from 'react-router-dom';
import { Brand } from './shell-parts';

// Legacy pages draw their own chrome; this footer shares the dark ink look of the new shells.
export default function Footer() {
    return (
        <footer className="mt-12 bg-brand-950 font-sans text-sm leading-normal text-brand-200">
            <div className="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-x-8 gap-y-4 px-4 py-8 sm:px-6 lg:px-8">
                <Brand to="/home" dark compact />
                <p>Thanh toán thử nghiệm: chưa phát sinh giao dịch thật.</p>
                <p className="text-xs">&copy; 2026 Gate-Keep. <Link to="/login" className="font-medium text-white underline underline-offset-4">Đăng nhập</Link></p>
            </div>
        </footer>
    );
}
