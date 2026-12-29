import { useState } from 'react';
import { Icon } from '../../components/ui';
import { cx } from '../../components/ui/cx';
import { imageSrcSet, imageUrl } from '../../utils/eventPresentation';
import { TICKETING_SERVICE_URL } from '../../services/axiosClient';
import '../../components/ui/StubCard.css';

/** Event banner (16:9). Missing/broken image => the branded ticket placeholder (never a stock photo). */
export default function Banner({ bannerUrl, className, dim = false }) {
  const src = imageUrl(bannerUrl, 'banner', TICKETING_SERVICE_URL);
  const [failed, setFailed] = useState('');
  const ok = src && failed !== src;
  return (
    <div className={cx('xd-banner aspect-video w-full overflow-hidden rounded-2xl border border-ink-200 shadow-card', !ok && 'xd-banner-ph', dim && 'grayscale', className)}>
      {ok ? <img src={src} srcSet={imageSrcSet(bannerUrl, TICKETING_SERVICE_URL)} sizes="(min-width: 1024px) 720px, 100vw" alt="" onError={() => setFailed(src)} fetchPriority="high" />
        : <Icon name="ticket" size={56} className="opacity-70" />}
    </div>
  );
}
