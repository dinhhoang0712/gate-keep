import { useEffect, useRef, useState } from 'react';
import jsQR from 'jsqr';
import { MAX_QR_LENGTH } from '../../services/checkinService';
import { Button, Icon } from '../../components/ui';
import { shouldSubmitFrame, validateImageFile } from './scannerRules';

/** phoneActions (Nhập tay / Lịch sử / Ngoại tuyến) only show below the lg breakpoint, where the camera takes the whole screen. */
export default function CameraScanner({ onScan, disabled, phoneActions = [] }) {
  const video = useRef(null), stream = useRef(null), scan = useRef(onScan), lastFrame = useRef(null);
  const [running, setRunning] = useState(false), [error, setError] = useState(''), [torch, setTorch] = useState(false);
  const [cameras, setCameras] = useState([]), [cameraId, setCameraId] = useState('');
  const secure = typeof window === 'undefined' || window.isSecureContext !== false;
  useEffect(() => { scan.current = onScan; }, [onScan]);
  useEffect(() => {
    if (!running || disabled) return;
    let cancelled = false, timer;
    const element0 = video.current;
    const canvas = document.createElement('canvas'), context = canvas.getContext('2d', { willReadFrequently: true });
    async function start() {
      try {
        const constraint = cameraId ? { deviceId: { exact: cameraId } } : { facingMode: { ideal: 'environment' } };
        const media = await navigator.mediaDevices.getUserMedia({ video: { ...constraint, width: { ideal: 1280 } }, audio: false });
        if (cancelled) { media.getTracks().forEach((t) => t.stop()); return; }
        stream.current = media;
        video.current.srcObject = media;
        await video.current.play();
        try { setCameras((await navigator.mediaDevices.enumerateDevices()).filter((d) => d.kind === 'videoinput')); } catch { /* labels are optional */ }
        async function frame() {
          if (cancelled) return;
          try {
            const element = video.current;
            if (element?.readyState >= 2 && element.videoWidth) {
              canvas.width = Math.min(800, element.videoWidth);
              canvas.height = Math.round(canvas.width * element.videoHeight / element.videoWidth);
              context.drawImage(element, 0, 0, canvas.width, canvas.height);
              const value = jsQR(context.getImageData(0, 0, canvas.width, canvas.height).data, canvas.width, canvas.height)?.data;
              if (value && value.length <= MAX_QR_LENGTH && !cancelled && shouldSubmitFrame(lastFrame.current, value, Date.now())) {
                lastFrame.current = { value, at: Date.now() };
                await scan.current(value, 'camera');
              } else if (value) lastFrame.current = { value, at: lastFrame.current?.value === value ? lastFrame.current.at : Date.now() };
            }
          } catch { /* A single unreadable frame must not stop the scanner. */ }
          if (!cancelled) timer = setTimeout(frame, 200);
        }
        void frame();
      } catch (e) {
        if (cancelled) return;
        const messages = {
          NotAllowedError: 'Chưa được cấp quyền camera. Hãy cho phép camera trong cài đặt trình duyệt hoặc chọn Tải ảnh / Nhập tay.',
          NotFoundError: 'Không tìm thấy camera trên thiết bị này.',
          NotReadableError: 'Camera đang được ứng dụng khác sử dụng.',
          OverconstrainedError: 'Camera đã chọn không khả dụng. Hãy chọn camera khác.',
        };
        setError(messages[e.name] || 'Không mở được camera. Kiểm tra thiết bị và sử dụng HTTPS hoặc localhost.');
        setRunning(false);
      }
    }
    void start();
    return () => {
      cancelled = true; clearTimeout(timer);
      stream.current?.getTracks().forEach((t) => t.stop()); stream.current = null; // release the camera on stop/unmount/mode change
      if (element0) element0.srcObject = null;
    };
  }, [running, disabled, cameraId]);
  async function upload(event) {
    const file = event.target.files?.[0];
    event.target.value = '';
    const problem = validateImageFile(file);
    if (problem) { setError(problem); return; }
    try {
      const bitmap = await createImageBitmap(file), canvas = document.createElement('canvas');
      const scale = Math.min(1, 2000 / Math.max(bitmap.width, bitmap.height));
      canvas.width = Math.round(bitmap.width * scale); canvas.height = Math.round(bitmap.height * scale);
      const ctx = canvas.getContext('2d'); ctx.drawImage(bitmap, 0, 0, canvas.width, canvas.height); bitmap.close();
      const result = jsQR(ctx.getImageData(0, 0, canvas.width, canvas.height).data, canvas.width, canvas.height); // decoded locally; the image is never uploaded
      if (!result) throw new Error('Không tìm thấy mã QR trong ảnh.');
      if (result.data.length > MAX_QR_LENGTH) throw new Error('Nội dung mã QR quá dài.');
      setError(''); await onScan(result.data, 'image');
    } catch (e) { setError(e.message || 'Không đọc được ảnh QR.'); }
  }
  async function toggleTorch() {
    try {
      const track = stream.current?.getVideoTracks()[0];
      if (!track?.getCapabilities?.().torch) throw new Error('Camera này không hỗ trợ đèn pin.');
      await track.applyConstraints({ advanced: [{ torch: !torch }] }); setTorch(!torch);
    } catch (e) { setError(e.message); }
  }
  const pill = 'inline-flex min-h-11 items-center justify-center gap-2 rounded-full border-[1.5px] border-gate-line bg-gate-raised px-4 text-sm font-bold text-gate-text hover:border-gate-muted focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-accent-400 disabled:cursor-not-allowed disabled:opacity-45';
  return <div className="grid gap-3 max-lg:fixed max-lg:inset-0 max-lg:z-30 max-lg:block max-lg:bg-black" data-testid="camera-stage">
    <div className="relative aspect-[4/3] max-h-80 w-full overflow-hidden rounded-2xl border-[1.5px] border-gate-line bg-black max-lg:absolute max-lg:inset-0 max-lg:aspect-auto max-lg:max-h-none max-lg:rounded-none max-lg:border-0">
      <video ref={video} muted playsInline aria-label="Camera quét mã vé" className="size-full object-cover" />
      <div className="pointer-events-none absolute inset-[14%] ci-viewfinder max-lg:inset-auto max-lg:left-[12%] max-lg:right-[12%] max-lg:top-[22%] max-lg:aspect-square" aria-hidden="true">
        {['left-0 top-0 border-l-4 border-t-4 rounded-tl-xl', 'right-0 top-0 border-r-4 border-t-4 rounded-tr-xl', 'bottom-0 left-0 border-b-4 border-l-4 rounded-bl-xl', 'bottom-0 right-0 border-b-4 border-r-4 rounded-br-xl'].map((c) => <i key={c} className={`absolute size-9 border-accent-400 max-lg:size-14 max-lg:border-white ${c}`} />)}
      </div>
      {(!running || disabled) && <div className="absolute inset-0 flex flex-col items-center justify-center gap-3 bg-gate-bg/85 px-5 text-center text-gate-text">
        <Icon name="scan" size={44} className="text-accent-400" />
        <p className="text-lg font-bold">Đưa mã QR vào khung</p>
        {!secure && <p role="alert" className="text-sm text-gate-muted">Camera cần HTTPS hoặc localhost. Hãy dùng Tải ảnh hoặc Nhập tay.</p>}
        <Button size="xl" variant="accent" icon="scan" disabled={disabled || !secure} onClick={() => { setError(''); setRunning(true); }}>Bật camera</Button>
      </div>}
    </div>
    <div className="grid gap-3 max-lg:absolute max-lg:inset-x-0 max-lg:bottom-0 max-lg:z-10 max-lg:bg-gradient-to-t max-lg:from-black/85 max-lg:via-black/60 max-lg:to-transparent max-lg:px-4 max-lg:pb-[calc(1rem+env(safe-area-inset-bottom))] max-lg:pt-10">
    <div className="flex flex-wrap gap-2 max-lg:justify-center">
      <button type="button" className={pill} aria-pressed={torch} disabled={!running || disabled} onClick={toggleTorch}><Icon name="star" size={18} />Đèn pin{torch ? ': bật' : ''}</button>
      <button type="button" className={pill} disabled={disabled || !secure} onClick={() => { setError(''); setRunning(!running); }}><Icon name="device" size={18} />{running ? 'Dừng camera' : 'Camera đang tắt'}</button>
      <label className={`${pill} cursor-pointer ${disabled ? 'pointer-events-none opacity-45' : ''} focus-within:outline-3 focus-within:outline-offset-2 focus-within:outline-accent-400`}><Icon name="ticket" size={18} />Chọn ảnh QR
        <input type="file" accept="image/png,image/jpeg" disabled={disabled} onChange={upload} className="sr-only" /></label>
      {phoneActions.map(([id, label, icon, onClick]) => <button key={id} type="button" className={`${pill} lg:hidden`} onClick={onClick}><Icon name={icon} size={18} />{label}</button>)}
    </div>
    {cameras.length > 1 && <label className="grid gap-1 text-sm font-semibold text-gate-muted">Camera
      <select value={cameraId} onChange={(e) => setCameraId(e.target.value)} className="min-h-11 rounded-md border-[1.5px] border-gate-line bg-gate-raised px-3 text-gate-text"><option value="">Camera sau (mặc định)</option>{cameras.map((c, i) => <option key={c.deviceId} value={c.deviceId}>{c.label || `Camera ${i + 1}`}</option>)}</select></label>}
    {error && <p role="alert" className="flex items-start gap-2 rounded-lg border border-gate-line bg-gate-raised px-3 py-2 text-sm text-gate-text"><Icon name="alert" size={18} className="mt-0.5 text-accent-400" />{error}</p>}
    </div>
  </div>;
}
