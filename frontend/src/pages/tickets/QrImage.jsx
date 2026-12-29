import { useEffect, useState } from 'react';
import QRCode from 'qrcode';
import { Skeleton } from '../../components/ui';
import { shortId } from './ticketModel';

/** Encodes the signed payload locally (never sent to an image service). High contrast black on white regardless of theme. */
export default function QrImage({ payload, ticketId, size = 232 }) {
  const [res, setRes] = useState(null);
  useEffect(() => {
    if (!payload) return undefined;
    let live = true;
    QRCode.toDataURL(payload, { errorCorrectionLevel: 'M', margin: 2, width: 512, color: { dark: '#000000', light: '#ffffff' } })
      .then((src) => live && setRes({ payload, src })).catch(() => live && setRes({ payload, error: true }));
    return () => { live = false; };
  }, [payload]);
  if (!payload) return null;
  if (res?.payload !== payload) return <Skeleton className="mx-auto aspect-square w-full" label="Đang tạo mã QR" />;
  if (res.error) return <p role="alert" className="text-sm font-medium text-danger-800">Không hiển thị được mã QR. Hãy gửi lại email vé để lấy mã.</p>;
  return <img src={res.src} width={size} height={size} role="img" alt={`Mã QR của vé ${shortId(ticketId)}`} className="mx-auto block aspect-square h-auto w-full max-w-[17rem] rounded-md bg-white" style={{ imageRendering: 'pixelated' }} />;
}
