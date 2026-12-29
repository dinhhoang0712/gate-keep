import { useEffect, useRef } from 'react';
import { Link } from 'react-router-dom';
import { Icon } from '../../components/ui';
import Button from '../../components/ui/Button';

export default function NotFoundPage() {
  const h1 = useRef(null);
  useEffect(() => { h1.current?.focus(); }, []);
  return (
    <section className="mx-auto grid max-w-lg justify-items-center gap-4 py-16 text-center">
      <span className="grid size-16 place-items-center rounded-2xl border-2 border-dashed border-ink-300 bg-surface text-ink-500"><Icon name="ticket" size={32} /></span>
      <p className="num-display text-5xl font-bold text-brand-700" aria-hidden="true">404</p>
      <h1 ref={h1} tabIndex={-1} className="text-3xl font-bold text-ink-950 outline-none">Không tìm thấy trang này</h1>
      <p className="text-ink-600">Địa chỉ có thể sai hoặc nội dung đã được gỡ.</p>
      <div className="flex flex-wrap justify-center gap-3">
        <Link to="/" className="no-underline"><Button icon="home">Về trang chủ</Button></Link>
        <Link to="/events" className="no-underline"><Button variant="secondary">Khám phá sự kiện</Button></Link>
      </div>
    </section>
  );
}
