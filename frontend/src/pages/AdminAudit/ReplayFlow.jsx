import { useCallback, useState } from 'react';
import { Alert, Button, Icon, Modal } from '../../components/ui';
import { ConfirmDialog } from '../../components/ui/extra';
import { auditService } from '../../services/auditService';
import { auditError } from './model';
import ReplayResult from './ReplayResult';


/**
 * Guided replay: confirm (what will and will not happen) -> progress -> per-id result. POST /replay answers 200 with `results{id: code}` even when some ids
 * could not be replayed, so the outcome is shown per id. Errors: 409 REPLAY_ALREADY_RUNNING, 422 REPLAY_TOO_LARGE, 503 REPLAY_UNAVAILABLE / SELF_AUDIT_UNAVAILABLE.
 */
export function useReplayFlow({ onDone } = {}) {
  const [flow, setFlow] = useState(null); // { phase: confirm|running|done|error, ids, result, error }
  const start = useCallback((ids) => setFlow({ phase: 'confirm', ids }), []);
  const close = useCallback(() => { setFlow((f) => { if (f?.phase === 'done') onDone?.(); return null; }); }, [onDone]);
  const run = useCallback(async () => {
    const ids = flow.ids;
    setFlow({ phase: 'running', ids });
    try {
      const result = await auditService.replay(ids);
      setFlow({ phase: 'done', ids, result });
    } catch (e) {
      setFlow({ phase: 'error', ids, error: auditError(e) });
    }
  }, [flow]);

  const n = flow?.ids?.length || 0;
  const dialogs = flow && (
    <>
      <ConfirmDialog open={flow.phase === 'confirm'} onClose={close} onConfirm={run} tone="primary" confirmLabel={`Phát lại ${n} bản ghi`} cancelLabel="Hủy"
        title={`Phát lại ${n} bản ghi?`} description="Trung tâm sẽ lấy lại đúng các bản ghi audit gốc từ dịch vụ nguồn."
        consequences={[
          'Chỉ sao chép bản ghi audit về trung tâm. Không thu tiền, không phát vé, không lặp lại giao dịch nào.',
          'Không đụng đến mục lệch khác, mục xung đột hay bản ghi thừa.',
          'Yêu cầu này được ghi lại trong nhật ký (AUDIT_REPLAY_REQUESTED) trước khi chạy.',
          'Mỗi lúc chỉ chạy một lần phát lại; tối đa 1.000 bản ghi một lần.',
        ]} />
      <Modal open={['running', 'done', 'error'].includes(flow.phase)} onClose={close} dismissible={flow.phase !== 'running'} size="lg"
        title={flow.phase === 'running' ? 'Đang phát lại…' : flow.phase === 'done' ? 'Kết quả phát lại' : 'Chưa phát lại được'}
        footer={flow.phase === 'running' ? null : <Button onClick={close}>Xong</Button>}>
        {flow.phase === 'running' && (
          <div role="status" className="grid gap-4">
            <ol className="grid gap-2 text-sm text-ink-800">
              {['Kiểm tra yêu cầu', 'Ghi nhận vào nhật ký', `Lấy lại ${n} bản ghi từ nguồn`].map((s, i) => <li key={s} className="flex items-center gap-2"><Icon name={i < 2 ? 'check' : 'refresh'} size={16} className={i < 2 ? 'text-success-600' : 'animate-spin text-brand-600 motion-reduce:animate-none'} />{s}</li>)}
            </ol>
            <div className="h-2 overflow-hidden rounded-full bg-ink-100"><div className="h-full w-1/3 animate-pulse rounded-full bg-brand-600 motion-reduce:animate-none" /></div>
            <p className="text-xs text-ink-600">Máy chủ xử lý một lượt rồi trả kết quả, không có phần trăm. Đừng đóng trang.</p>
          </div>
        )}
        {flow.phase === 'error' && (
          <Alert tone="danger" title={flow.error.message}>
            {flow.error.code === 'REPLAY_TOO_LARGE' && 'Hãy chọn ít bản ghi hơn (tối đa 1.000) rồi thử lại.'}
            {flow.error.code === 'REPLAY_ALREADY_RUNNING' && 'Chờ lần phát lại kia xong rồi thử lại.'}
            {flow.error.code === 'REPLAY_UNAVAILABLE' && 'Đối soát (và quyền truy cập nguồn) chưa được bật ở môi trường này. Báo đội vận hành.'}
            {flow.error.code && <span className="mt-1 block font-mono text-xs">Mã lỗi: {flow.error.code}</span>}
          </Alert>
        )}
        {flow.phase === 'done' && <ReplayResult result={flow.result} />}
      </Modal>
    </>
  );
  return { start, dialogs, active: Boolean(flow) };
}
