import { useState } from 'react';
import { TICKETING_SERVICE_URL } from '../../services/axiosClient';
import { imageSrcSet, imageUrl } from '../../utils/eventPresentation';

// Event image with the right rendition, lazy loading and a neutral fallback when the image is missing or the
// storage backend is unavailable. `variant` is 'thumbnail' (cards) or 'banner' (event detail / preview).
export default function EventImage({ bannerUrl, alt = '', variant = 'thumbnail', eager = false, className = '', sizes }) {
  const [failedSrc, setFailedSrc] = useState('');
  const src = imageUrl(bannerUrl, variant, TICKETING_SERVICE_URL);
  if (!src || failedSrc === src) {
    return <div role={alt ? 'img' : undefined} aria-label={alt ? `Ảnh sự kiện không khả dụng: ${alt}` : undefined} aria-hidden={alt ? undefined : true}
      data-testid="event-image-fallback" className={`flex items-center justify-center bg-gradient-to-br from-indigo-500 via-violet-600 to-slate-800 text-white/80 ${className}`}>
      <svg className="w-10 h-10 opacity-80" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.4" aria-hidden="true"><path d="M4 4h16v5a3 3 0 0 0 0 6v5H4v-5a3 3 0 0 0 0-6V4Zm8 0v3m0 3v4m0 3v3" /></svg>
    </div>;
  }
  return <img src={src} srcSet={variant === 'thumbnail' ? imageSrcSet(bannerUrl, TICKETING_SERVICE_URL) : undefined} sizes={sizes}
    alt={alt} width="1600" height="900" loading={eager ? 'eager' : 'lazy'} decoding="async" className={className} onError={() => setFailedSrc(src)} />;
}
