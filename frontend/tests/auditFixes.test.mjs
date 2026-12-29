import test from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'vite';

test('audit export URL and AdminAudit optional [[...]] templates', async () => {
  const server = await createServer({ server: { middlewareMode: true }, appType: 'custom', logLevel: 'silent' });
  try {
    const { buildAuditExportUrl } = await server.ssrLoadModule('/src/services/auditService.js');
    assert.equal(
      buildAuditExportUrl('/', { format: 'csv', action: 'LOGIN' }, 'http://localhost:5173').href,
      'http://localhost:5173/api/admin/audit/export?format=csv&action=LOGIN',
    );
    assert.equal(
      buildAuditExportUrl('', { format: 'json' }, 'https://events.example.vn').href,
      'https://events.example.vn/api/admin/audit/export?format=json',
    );
    assert.equal(
      buildAuditExportUrl('http://localhost:8091/', { format: 'csv' }, 'http://localhost:5173').href,
      'http://localhost:8091/api/admin/audit/export?format=csv',
    );

    const { sentence, sentenceText } = await server.ssrLoadModule('/src/pages/AdminAudit/model.js');
    const event = {
      action: 'LOGIN',
      outcome: 'SUCCESS',
      actorType: 'USER',
      actorId: '11111111-1111-4111-8111-11111111abcd',
    };
    const withoutDetail = sentenceText(event, null);
    assert.doesNotMatch(withoutDetail, /\[object Object\]/);
    assert.match(withoutDetail, /đăng nhập$/);

    const withSuppressed = sentence(event, { metadata: { suppressed_count: 3 } });
    const text = withSuppressed.map((s) => s.t).join('');
    assert.doesNotMatch(text, /\[object Object\]/);
    assert.match(text, /gộp thêm 3 lần tương tự/);
    assert.ok(withSuppressed.some((s) => s.t === '3' && s.b === true));

    const zeroSuppressed = sentenceText(event, { metadata: { suppressed_count: 0 } });
    assert.doesNotMatch(zeroSuppressed, /gộp thêm/);
  } finally {
    await server.close();
  }
});
