import { useId, useState } from 'react';
import { Input, Alert, Icon } from '../../components/ui';
import { codePointLength } from './authLogic';

/** Error alert for a form: Vietnamese text, server detail secondarily, lock/rate-limit/offline specifics via children. */
export function FailureAlert({ failure, cooldown = 0, children }) {
  if (!failure) return null;
  const title = failure.status === 423 ? 'Tài khoản đang bị khóa' : failure.status === 429 ? 'Thao tác quá nhanh' : failure.offline ? 'Không có kết nối' : 'Không thực hiện được';
  return (
    <Alert tone="danger" title={title}>
      <p>{failure.text}</p>
      {failure.status === 429 && (failure.retryAfter || cooldown > 0) && (
        <p className="mt-1 font-semibold">{cooldown > 0 ? `Thử lại sau ${cooldown} giây.` : 'Bạn có thể thử lại ngay bây giờ.'}</p>
      )}
      {failure.details.length > 0 && <ul className="mt-1 list-disc pl-5">{failure.details.map((d) => <li key={d}>{d}</li>)}</ul>}
      {failure.serverMessage && <p className="mt-1.5 text-xs text-ink-600">Máy chủ trả về ({failure.status}): {failure.serverMessage}</p>}
      {children}
    </Alert>
  );
}

/** Password input with a labelled show/hide toggle (text button, 44px target). */
export function PasswordField({ label, value, onChange, error, help, autoComplete, name, required = true, inputRef }) {
  const [shown, setShown] = useState(false);
  const toggleId = useId();
  return (
    <div className="relative">
      <Input ref={inputRef} label={label} name={name} type={shown ? 'text' : 'password'} value={value} onChange={onChange} error={error} help={help}
        autoComplete={autoComplete} required={required} spellCheck={false} autoCapitalize="none" className="pr-24" />
      <button id={toggleId} type="button" aria-pressed={shown} onClick={() => setShown((s) => !s)}
        className="absolute right-1 top-[1.65rem] inline-flex min-h-11 items-center gap-1 rounded-md px-2.5 text-sm font-semibold text-brand-700 hover:bg-brand-50">
        {shown ? 'Ẩn' : 'Hiện'}
      </button>
    </div>
  );
}

/** Live strength/length checklist (text + icon, never colour only). */
export function PasswordRules({ value }) {
  const len = codePointLength(value);
  const ok = len >= 8 && len <= 128;
  return (
    <p aria-live="polite" className="flex items-center gap-1.5 text-sm text-ink-600">
      <Icon name={ok ? 'check' : 'info'} size={16} className={ok ? 'text-success-600' : 'text-ink-500'} />
      {len === 0 ? 'Mật khẩu từ 8 đến 128 ký tự.' : ok ? `Độ dài hợp lệ (${len} ký tự).` : len < 8 ? `Cần thêm ${8 - len} ký tự.` : 'Tối đa 128 ký tự.'}
    </p>
  );
}

export function FormTitle({ title, description, eyebrow }) {
  return (
    <div className="mb-5">
      {eyebrow && <p className="mb-1 text-sm font-semibold text-brand-700">{eyebrow}</p>}
      <h1 className="text-[1.75rem] font-[650] leading-tight text-ink-950 sm:text-3xl">{title}</h1>
      {description && <p className="mt-2 text-base text-ink-600">{description}</p>}
    </div>
  );
}
