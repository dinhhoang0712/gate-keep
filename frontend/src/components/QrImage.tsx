import { useEffect, useState } from 'react';
import QRCode from 'qrcode';

export function QrImage({ payload, size = 240 }: { payload: string; size?: number }) {
  const [dataUrl, setDataUrl] = useState<string | null>(null);

  useEffect(() => {
    QRCode.toDataURL(payload, { width: size, margin: 1 }).then(setDataUrl);
  }, [payload, size]);

  return dataUrl ? <img src={dataUrl} width={size} height={size} alt="Ticket QR code" /> : null;
}
