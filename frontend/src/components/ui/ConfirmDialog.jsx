import { useId, useState } from 'react';
import { Modal } from './Overlay';
import Button from './Button';
import Icon from './Icon';
import { CONTROL } from './Input';
import { cx } from './cx';
import { matchesTypedConfirm } from './extraLogic';

/**
 * Confirmation for destructive / irreversible actions. Props: open, onClose, onConfirm (may be async; the dialog stays open and shows loading until it settles),
 *  title, description, consequences (string[] — say what will happen), confirmLabel ("Xác nhận"), cancelLabel ("Giữ lại"), tone ('danger'|'primary'),
 *  typedConfirm (phrase the user must type, e.g. the event name), error (shown inside; nothing is closed on failure).
 * Focus starts on the SAFE action (cancel). The confirm button is aria-disabled (not removed) until the phrase matches.
 */
export default function ConfirmDialog({ open, onClose, onConfirm, title, description, consequences = [], confirmLabel = 'Xác nhận', cancelLabel = 'Giữ lại', tone = 'danger', typedConfirm, error }) {
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const id = useId().replace(/:/g, '');
  const ok = matchesTypedConfirm(typed, typedConfirm);
  const run = async () => {
    if (!ok || busy) return;
    setBusy(true);
    try { await onConfirm?.(); } finally { setBusy(false); }
  };
  const close = () => { if (!busy) { setTyped(''); onClose?.(); } };
  return (
    <Modal open={open} onClose={close} dismissible={!busy} size="sm" title={title} description={description}
      footer={(
        <>
          <Button variant="secondary" data-autofocus onClick={close} disabled={busy}>{cancelLabel}</Button>
          <Button variant={tone === 'danger' ? 'danger' : 'primary'} loading={busy} loadingLabel="Đang xử lý" aria-disabled={!ok || busy || undefined} onClick={run}>{confirmLabel}</Button>
        </>
      )}>
      <div className="grid gap-4">
        {tone === 'danger' && <p className="flex items-center gap-2 text-sm font-semibold text-danger-800"><Icon name="alert" size={18} />Hành động này không thể hoàn tác.</p>}
        {consequences.length > 0 && <ul className="grid list-disc gap-1.5 pl-5 text-sm text-ink-800">{consequences.map((c) => <li key={c}>{c}</li>)}</ul>}
        {typedConfirm && (
          <div className="grid gap-1.5">
            <label htmlFor={`${id}-t`} className="text-sm font-semibold text-ink-800">Gõ <code className="rounded bg-ink-100 px-1.5 py-0.5 font-mono text-[0.8125rem]">{typedConfirm}</code> để xác nhận</label>
            <input id={`${id}-t`} value={typed} onChange={(e) => setTyped(e.target.value)} autoComplete="off" spellCheck={false} aria-invalid={typed !== '' && !ok ? true : undefined} className={cx(CONTROL, 'min-h-11 py-2')} />
          </div>
        )}
        {error && <p role="alert" className="flex items-start gap-1.5 text-sm font-medium text-danger-800"><Icon name="alert" size={16} className="mt-1" /><span>{error}</span></p>}
      </div>
    </Modal>
  );
}
