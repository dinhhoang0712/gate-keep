import { useEffect, useId, useRef, useState } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import { IMAGE_TYPES, formatBytes, validateImageFile } from './extraLogic';

/**
 * Image picker with drag & drop, preview and validation. Does NOT upload: hands the File to onChange(file|null).
 * Props: label, onChange, accept (default PNG/JPG), maxBytes (5 MB), previewUrl (existing image), hint ("Gợi ý 1600×900, tỉ lệ 16:9"),
 *  error (external, e.g. server), disabled, onReject(message), className.
 * a11y: native <input type=file> inside a <label> (keyboard + SR for free); messages in role="alert"; preview has alt text from the file name.
 */
export default function FileDropzone({ label = 'Ảnh bìa sự kiện', onChange, accept = IMAGE_TYPES, maxBytes = 5 * 1024 * 1024, previewUrl, hint = 'Gợi ý 1600×900 (tỉ lệ 16:9).', error, disabled, onReject, className }) {
  const id = useId().replace(/:/g, '');
  const input = useRef(null);
  const [file, setFile] = useState(null);
  const [url, setUrl] = useState(null);
  const [problem, setProblem] = useState('');
  const [over, setOver] = useState(false);
  useEffect(() => () => { if (url) URL.revokeObjectURL(url); }, [url]);

  const take = (f) => {
    if (!f) return;
    const v = validateImageFile(f, { accept, maxBytes });
    if (!v.ok) { setProblem(v.message); onReject?.(v.message); return; }
    setProblem(''); setFile(f); setUrl(URL.createObjectURL(f)); onChange?.(f);
  };
  const clear = () => { setFile(null); setUrl(null); setProblem(''); if (input.current) input.current.value = ''; onChange?.(null); };
  const shown = url ?? previewUrl;
  const msg = problem || error;
  return (
    <div className={cx('flex flex-col gap-1.5', className)}>
      <span id={`${id}l`} className="text-sm font-semibold text-ink-800">{label}</span>
      <label htmlFor={id} aria-describedby={`${id}h`} onDragOver={(e) => { e.preventDefault(); if (!disabled) setOver(true); }} onDragLeave={() => setOver(false)}
        onDrop={(e) => { e.preventDefault(); setOver(false); if (!disabled) take(e.dataTransfer.files?.[0]); }}
        className={cx('relative flex cursor-pointer flex-col items-center justify-center gap-2 overflow-hidden rounded-xl border-2 border-dashed px-4 text-center transition-colors focus-within:outline-3 focus-within:outline-offset-2 focus-within:outline-brand-500',
          shown ? 'p-0' : 'min-h-40 py-8', over ? 'border-brand-600 bg-brand-50' : msg ? 'border-danger-600 bg-danger-50' : 'border-ink-300 bg-ink-50 hover:border-brand-400 hover:bg-brand-50', disabled && 'pointer-events-none opacity-55')}>
        <input ref={input} id={id} type="file" accept={accept.join(',')} disabled={disabled} className="sr-only" onChange={(e) => take(e.target.files?.[0])} />
        {shown ? (
          <>
            <img src={shown} alt={file ? `Xem trước: ${file.name}` : 'Ảnh hiện tại'} className="aspect-video w-full object-cover" />
            <span className="absolute bottom-2 left-2 rounded-full bg-white px-3 py-1 text-xs font-semibold text-ink-800 shadow-card">Bấm hoặc thả ảnh khác để thay</span>
          </>
        ) : (
          <>
            <span className="grid size-12 place-items-center rounded-full bg-brand-50 text-brand-700"><Icon name="plus" size={24} /></span>
            <span className="text-sm font-semibold text-ink-900">Kéo thả ảnh vào đây hoặc <span className="text-brand-700 underline">chọn từ máy</span></span>
          </>
        )}
      </label>
      <p id={`${id}h`} className="text-sm text-ink-500">{hint} {accept.map((t) => t.replace('image/', '').toUpperCase().replace('JPEG', 'JPG')).join(', ')}, tối đa {formatBytes(maxBytes)}.</p>
      {file && !msg && <p className="flex items-center justify-between gap-2 text-sm text-ink-700"><span className="min-w-0 truncate">{file.name} ({formatBytes(file.size)})</span><button type="button" onClick={clear} className="shrink-0 font-semibold text-danger-800 underline focus-visible:outline-3 focus-visible:outline-brand-500">Bỏ ảnh</button></p>}
      <p role="alert" className={cx(msg ? 'flex items-start gap-1.5 text-sm font-medium text-danger-800' : 'sr-only')}>{msg && <><Icon name="alert" size={16} className="mt-1" /><span>{msg}</span></>}</p>
    </div>
  );
}
