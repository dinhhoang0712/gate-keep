# -*- coding: utf-8 -*-
"""Builds event-catalog.json/.md, the SYNTHETIC-but-contract-grounded sample dataset and prototypes/{catalog,data}.js.
Live Dev data could not be read (login returned 401), so volumes/ids/names are generated, deterministic (seeded) and labelled synthetic."""
import csv, json, random, hashlib, uuid, sys, os, datetime as dt
from collections import Counter
sys.path.insert(0, os.path.dirname(__file__))
from catalog_def import *
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
REPO = os.path.abspath(os.path.join(ROOT, '..', '..', '..', '..'))
CSV = os.path.join(REPO, 'backend/audit-contract/src/main/resources/contract/audit-event-catalog.csv')
ALLOW = json.load(open(os.path.join(REPO, 'backend/audit-contract/src/main/resources/contract/payload-allowlist.json'), encoding='utf-8'))['actions']
rows = list(csv.DictReader(open(CSV, encoding='utf-8')))
assert set(r['action'] for r in rows) == set(A), (set(r['action'] for r in rows) ^ set(A))

# ---------------- catalog
cat = {}
for r in rows:
    a = A[r['action']]; outs = r['outcomes'].split('|')
    sv = dict(zip(['SUCCESS', 'FAILURE', 'DENIED', 'OBSERVED'], [SEV[c] for c in a['sev']]))
    al = ALLOW[r['action']]
    allowed = {'before': al['before'], 'after': al['after'], 'metadata': al['metadata']}
    for f in a['facts']:
        part, key = f[0].split('.', 1); part = {'meta': 'metadata'}.get(part, part)
        assert key in allowed[part], (r['action'], f)
    cat[r['action']] = dict(id=r['id'], action=r['action'], domain=r['domain'],
        sourceService={'identity': 'identity-service', 'ticketing': 'ticketing-platform', 'audit': 'audit-service'}[r['source_service']],
        resourceType=r['resource_type'], outcomes=outs, mandatory=r['class'] == 'MANDATORY', label=a['label'], explain=a['explain'], icon=a['icon'],
        severity={o: sv[o] for o in outs}, template=a['t'], templateDetail=a['td'], templateByOutcome=a['tf'],
        keyFacts=[dict(path=p, label=l, format=f) for p, l, f in a['facts']], technical=a['tech'], allowlist=allowed, designOnly='DESIGN ONLY' in r['existing_evidence'])
meta = dict(outcomes={k: dict(label=v[0], icon=v[1], explain=v[2]) for k, v in OUTCOMES.items()}, outcomePhrase=OUTCOME_PHRASE, reasons=REASONS,
    domains={k: dict(label=v[0], icon=v[1]) for k, v in DOMAINS.items()}, sources=SOURCES, actorTypes={k: dict(label=v[0], icon=v[1]) for k, v in ACTOR_TYPES.items()},
    resourceTypes=RESOURCE_TYPES, fields=FIELDS, enums=ENUMS,
    failureKinds={k: dict(label=v[0], severity=SEV[v[1][4]], explain=v[2], action=v[3]) for k, v in FAILURE_KINDS.items()},
    itemKinds={k: dict(label=v[0], severity=SEV[v[1][4]], explain=v[2], action=v[3], replayable=(k == 'MISSING_IN_CENTRAL')) for k, v in ITEM_KINDS.items()},
    runStatus={k: dict(label=v[0], icon=v[1], tone=v[2]) for k, v in RUN_STATUS.items()},
    reviewStates={k: dict(label=v[0], icon=v[1], explain=v[2]) for k, v in REVIEW_STATE.items()},
    replayResults={k: dict(label=v[0], icon=v[1], tone=v[2]) for k, v in REPLAY_RESULTS.items()}, apiErrors=API_ERRORS,
    severity={'info': dict(label='Thông tin', icon='info'), 'notice': dict(label='Lưu ý', icon='eye'), 'warning': dict(label='Cảnh báo', icon='alert'), 'critical': dict(label='Nghiêm trọng', icon='stop')},
    fallback=dict(label='Hành động chưa có trong từ điển', icon='scroll', severity='notice', explain='Mã này chưa có tên tiếng Việt. Giao diện hiển thị mã gốc và toàn bộ dữ liệu thô.'))
full = dict(version=1, generatedFrom='backend/audit-contract/src/main/resources/contract/audit-event-catalog.csv + payload-allowlist.json', actionCount=len(cat), actions=cat, **meta)
json.dump(full, open(os.path.join(ROOT, 'event-catalog.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)

# ---------------- markdown
esc = lambda s: s.replace('|', '\\|')
md = ["# Từ điển sự kiện audit (event-catalog)", "",
 "Nguồn sự thật: `backend/audit-contract/.../audit-event-catalog.csv` (%d action) và `payload-allowlist.json`. Bản máy đọc được: `event-catalog.json`. Mọi action trong CSV đều có mục ở đây (kiểm bằng `tools/build_data.py`)." % len(cat), "",
 "Cách dùng: mã gốc (ví dụ `ADMISSION_DUPLICATE`) luôn hiển thị phụ; tên tiếng Việt và câu tóm tắt là lớp đọc cho người. **Action lạ** (nguồn thêm action mới, chưa có trong từ điển) hiển thị: biểu tượng `scroll`, nhãn = mã gốc, mức `notice`, câu = `{actor} · {mã gốc} · {kết quả}`, payload ở dạng thô. Không bao giờ lỗi trắng trang.", "",
 "## 1. Quy ước câu tóm tắt", "",
 "- `{actor}`, `{target}`, `{reason}`, `{outcome}` lấy từ DTO danh sách (luôn có). `{after.x}`, `{before.x}`, `{meta.x}` chỉ có ở DTO chi tiết (`GET /events/{id}`). **Dòng danh sách không có payload**, nên mỗi action có hai mẫu: *mẫu danh sách* (chỉ actor/target/reason) và *mẫu chi tiết* (thêm số liệu payload). Đoạn `[[...]]` chỉ hiện khi đủ dữ liệu.",
 "- Kết quả không phải SUCCESS dùng mẫu riêng nếu có; nếu không: `{actor} · <nhãn> · không thành công | bị từ chối | được ghi nhận, chưa xác thực — {reason}`.",
 "- Mức: **info** bình thường, **notice** nên biết, **warning** cần xem, **critical** cần xử lý ngay. Cột *Mức* theo thứ tự SUCCESS/FAILURE/DENIED/OBSERVED (chỉ các kết quả action cho phép).", "",
 "## 2. Bảng action", "", "| Mã gốc | Nhãn | Giải thích | Mức | Biểu tượng | Câu danh sách | Câu chi tiết | Facts chính | Chỉ kỹ thuật |", "|---|---|---|---|---|---|---|---|---|"]
for k, c in cat.items():
    sv = '/'.join('%s=%s' % (o[0], c['severity'][o][0]) for o in c['outcomes'])
    md.append("| `%s`%s | %s | %s | %s | `%s` | %s | %s | %s | %s |" % (k, ' (chưa phát)' if c['designOnly'] else '', c['label'], c['explain'], sv, c['icon'], esc(c['template']),
        esc(c['templateDetail']) if c['templateDetail'] != c['template'] else '(như danh sách)', ', '.join(f['label'] for f in c['keyFacts']) or '(không có)', ', '.join(t.split('.')[1] for t in c['technical']) or '-'))
md += ["", "Ghi chú: `S/F/D/O` = SUCCESS/FAILURE/DENIED/OBSERVED; `i/n/w/c` = info/notice/warning/critical. \"(chưa phát)\" = catalog ghi *DESIGN ONLY* (BATCH-08), chưa xuất hiện trong dữ liệu nhưng UI phải sẵn sàng.", "",
 "## 3. Kết quả (outcome)", "", "| Mã | Nhãn | Biểu tượng | Ý nghĩa |", "|---|---|---|---|"] + ["| `%s` | %s | `%s` | %s |" % (k, v[0], v[1], v[2]) for k, v in OUTCOMES.items()]
md += ["", "DENIED (bát giác) khác FAILURE (tam giác). OBSERVED luôn kèm nhãn \"chưa xác thực\".", "", "## 4. Lý do (reasonCode)", "", "Mã lạ: hiện nguyên mã trong chip xám.", "", "| Mã | Tiếng Việt |", "|---|---|"] + ["| `%s` | %s |" % kv for kv in REASONS.items()]
md += ["", "## 5. Miền, nguồn, tác nhân, đối tượng", "", "| Miền | Nhãn | Biểu tượng |", "|---|---|---|"] + ["| `%s` | %s | `%s` |" % (k, v[0], v[1]) for k, v in DOMAINS.items()]
md += ["", "| Nguồn | Nhãn |", "|---|---|"] + ["| `%s` | %s |" % kv for kv in SOURCES.items()]
md += ["", "| Loại tác nhân | Nhãn | Biểu tượng | Ghi chú |", "|---|---|---|---|"] + ["| `%s` | %s | `%s` | %s |" % (k, v[0], v[1], 'id luôn null' if k == 'UNAUTHENTICATED' else '') for k, v in ACTOR_TYPES.items()]
md += ["", "| Loại đối tượng | Tên gọi |", "|---|---|"] + ["| `%s` | %s |" % kv for kv in RESOURCE_TYPES.items()]
md += ["", "## 6. Lỗi tiếp nhận (ingestion-failures.kind)", "", "| Mã | Nhãn | Mức | Giải thích | Việc cần làm |", "|---|---|---|---|---|"] + ["| `%s` | %s | %s | %s | %s |" % (k, v[0], SEV[v[1][4]], v[2], v[3]) for k, v in FAILURE_KINDS.items()]
md += ["", "## 7. Mục đối soát (reconciliation items.kind)", "", "| Mã | Nhãn | Mức | Giải thích | Việc cần làm |", "|---|---|---|---|---|"] + ["| `%s` | %s | %s | %s | %s |" % (k, v[0], SEV[v[1][4]], v[2], v[3]) for k, v in ITEM_KINDS.items()]
md += ["", "Chỉ `MISSING_IN_CENTRAL` phát lại được (`POST /replay` trả `NOT_ELIGIBLE` cho loại khác).", "", "## 8. Trạng thái lần chạy, rà soát, kết quả phát lại", "", "| Nhóm | Mã | Nhãn |", "|---|---|---|"]
md += ["| Lần chạy | `%s` | %s |" % (k, v[0]) for k, v in RUN_STATUS.items()] + ["| Rà soát | `%s` | %s: %s |" % (k, v[0], v[2]) for k, v in REVIEW_STATE.items()] + ["| Phát lại | `%s` | %s |" % (k, v[0]) for k, v in REPLAY_RESULTS.items()]
md += ["", "## 9. Nhãn trường payload", "", "Khóa không phải fact chính vẫn hiện trong \"Chi tiết đầy đủ\" với nhãn dưới đây; khóa lạ hiện nguyên khóa.", "", "| Khóa | Nhãn |", "|---|---|"] + ["| `%s` | %s |" % kv for kv in FIELDS.items()]
md += ["", "## 10. Mã lỗi API sang thông báo", "", "| Mã | Thông báo |", "|---|---|"] + ["| `%s` | %s |" % kv for kv in API_ERRORS.items()]
open(os.path.join(ROOT, 'event-catalog.md'), 'w', encoding='utf-8').write('\n'.join(md) + '\n')

# ---------------- synthetic dataset
R = random.Random(20261217)
NOW = dt.datetime(2026, 12, 17, 9, 41, 0, tzinfo=dt.timezone.utc)
def u(): return str(uuid.UUID(int=R.getrandbits(128), version=4))
def hx(n=8): return uuid.UUID(int=R.getrandbits(128)).hex[:n]
names = ['Minh Anh', 'Thu Hà', 'Quốc Bảo', 'Lan Phương', 'Đức Huy', 'Ngọc Trâm', 'Hoàng Nam', 'Bích Ngọc', 'Văn Tài', 'Khánh Linh', 'Gia Hân', 'Tuấn Kiệt', 'Mai Chi', 'Thanh Sơn', 'Yến Nhi', 'Bảo Châu', 'Phúc Lâm', 'Diệu Linh', 'Thế Vinh', 'Hải Yến']
users = []
for i, n in enumerate(names):
    role = 'ADMIN' if i == 0 else 'ORGANIZER' if i in (1, 2, 3) else 'USER'
    users.append(dict(id=u(), name='Quản trị viên' if i == 0 else n, email=('admin' if i == 0 else 'u%02d' % i)[0] + '***@example.com', role=role))
admin, orgs, buyers = users[0], users[1:4], users[4:]
devices = [dict(id=u(), name='Cổng ' + c) for c in 'ABCD']
events = [dict(id=u(), title=t) for t in ['Đêm nhạc Hồ Gươm', 'Lễ hội ẩm thực Sài Gòn', 'Hội thảo Công nghệ Đà Nẵng', 'Giải chạy Hạ Long 10K', 'Triển lãm Sơn mài Huế', 'Stand-up Comedy Đêm Hà Nội']]
tickets = [dict(id=u(), code='EH-%s-%04d' % (hx(6).upper(), i + 1)) for i in range(60)]
D = {}
for x in users: D[x['id']] = dict(kind='USER', name=x['name'], hint=x['email'], role=x['role'])
for x in devices: D[x['id']] = dict(kind='DEVICE', name=x['name'])
for x in events: D[x['id']] = dict(kind='EVENT', name=x['title'])
for x in tickets: D[x['id']] = dict(kind='TICKET', name=x['code'])
fp = lambda s: hashlib.sha256(s.encode()).hexdigest()
evs = []; seq = Counter()
def mk(action, outcome, t, actor, rtype=None, rid=None, scope=None, corr=None, reason=None, before=None, after=None, md_=None):
    c = cat[action]; seq[c['sourceService']] += 1
    e = dict(eventId=u(), occurredAt=t.strftime('%Y-%m-%dT%H:%M:%S.') + '%03dZ' % R.randint(0, 999), sourceService=c['sourceService'], domain=c['domain'], action=action, outcome=outcome, reasonCode=reason,
        actor=dict(type=actor[0], id=actor[1], roles=[D[actor[1]]['role']] if actor[0] == 'USER' else []), resource=dict(type=rtype or c['resourceType'], id=rid or u()),
        scopeEventId=scope, correlationId=corr or 'req-' + hx(8), requestId='r-' + hx(8), origin='LIVE')
    e['fingerprint'] = fp(json.dumps([e['eventId'], action, outcome]))
    e['_p'] = dict(before=before, after=after, metadata=md_, sourceSeq=seq[c['sourceService']])
    evs.append(e); return e
USER = lambda x: ('USER', x['id']); DEV = lambda x: ('DEVICE', x['id']); SYS = ('SYSTEM', 'system'); ANON = ('UNAUTHENTICATED', None)
W = [('LOGIN', 'SUCCESS', 22), ('TOKEN_REFRESHED', 'SUCCESS', 12), ('LOGIN', 'FAILURE', 2.6), ('LOGIN', 'DENIED', .5), ('RESERVATION_CREATED', 'SUCCESS', 10), ('RESERVATION_CREATED', 'DENIED', .7),
 ('PAYMENT_CAPTURED_OR_CONFIRMED', 'SUCCESS', 6.5), ('PAYMENT_CAPTURED_OR_CONFIRMED', 'FAILURE', .7), ('RESERVATION_CONFIRMED', 'SUCCESS', 6.2), ('TICKET_ISSUED', 'SUCCESS', 7),
 ('RESERVATION_EXPIRED_OR_CANCELLED', 'SUCCESS', 3), ('ADMISSION_ACCEPTED', 'SUCCESS', 8), ('ADMISSION_DUPLICATE', 'DENIED', 1.1), ('ADMISSION_REJECTED', 'DENIED', .9), ('DEVICE_AUTHENTICATED', 'SUCCESS', 3.5),
 ('EVENT_UPDATED', 'SUCCESS', .8), ('EVENT_CREATED', 'SUCCESS', .3), ('EVENT_PUBLISHED', 'SUCCESS', .2), ('TICKET_TYPE_CREATED', 'SUCCESS', .4), ('COUPON_UPDATED', 'SUCCESS', .4), ('TICKET_TRANSFERRED', 'SUCCESS', .8),
 ('TICKET_RESENT', 'SUCCESS', .9), ('USER_REGISTERED', 'SUCCESS', 1.6), ('EMAIL_VERIFIED', 'SUCCESS', 1.3), ('EMAIL_VERIFICATION_REQUESTED', 'SUCCESS', 1.4), ('PASSWORD_RESET_REQUESTED', 'SUCCESS', .5),
 ('ACCOUNT_LOCKED', 'SUCCESS', .12), ('ROLE_CHANGED', 'SUCCESS', .1), ('ACCOUNT_STATUS_CHANGED', 'SUCCESS', .15), ('DEVICE_REGISTERED', 'SUCCESS', .08), ('DEVICE_REVOKED', 'SUCCESS', .04),
 ('AUDIT_SENSITIVE_READ', 'SUCCESS', .9), ('AUDIT_EXPORT_CREATED', 'SUCCESS', .1), ('REPORT_EXPORTED', 'SUCCESS', .25), ('FINANCIAL_CASE_OPENED', 'SUCCESS', .1), ('WAITLIST_ENTRY_CHANGED', 'SUCCESS', .7),
 ('REFRESH_TOKEN_REVOKED', 'SUCCESS', 1.1), ('PAYMENT_REFUND_REQUESTED', 'SUCCESS', .2), ('TICKET_REFUNDED', 'SUCCESS', .2), ('ADMISSION_IDEMPOTENT_REPLAY', 'SUCCESS', .5),
 ('ADMISSION_REJECTED_UNAUTHENTICATED', 'DENIED', .15), ('ADMIN_PASSWORD_THROTTLED', 'SUCCESS', .03)]
def payload(a, o, ev, tk):
    n = R.choice([1, 1, 2, 2, 3, 4]); tid = hx(8)
    P = lambda b=None, af=None, m=None: (b, af, m)
    return {
     'USER_REGISTERED': P(None, dict(status='ACTIVE', roles=['USER'], email_verified=False), dict(window_seconds=60)),
     'LOGIN': P(None, None, dict(auth_method='PASSWORD', failed_attempts=0 if o == 'SUCCESS' else R.choice([1, 3]), suppressed_count=R.choice([0, 0, 2, 5]), window_seconds=300)),
     'TOKEN_REFRESHED': P(None, None, dict(auth_method='REFRESH', suppressed_count=R.choice([0, 3, 8]), window_seconds=300)),
     'RESERVATION_CREATED': P(None, dict(status='RESERVED', ticket_count=n, total_cents=n * R.choice([15000000, 25000000, 45000000]), discount_cents=R.choice([0, 0, 0, 2000000]), coupon_applied=R.random() < .2), dict(source='WEB')),
     'PAYMENT_CAPTURED_OR_CONFIRMED': P(None, dict(status='CAPTURED' if o == 'SUCCESS' else 'FAILED', provider='MOCK', amount_cents=R.choice([15000000, 30000000, 45000000, 90000000])), dict(reservation_id=u())),
     'RESERVATION_CONFIRMED': P(dict(status='RESERVED'), dict(status='CONFIRMED'), dict(ticket_count=R.choice([1, 2, 3]))),
     'RESERVATION_EXPIRED_OR_CANCELLED': P(dict(status='RESERVED'), dict(status='CANCELLED'), dict(ticket_count=R.choice([1, 2]))),
     'TICKET_ISSUED': P(None, dict(status='ISSUED', source='PURCHASE'), dict(reservation_id=u(), ticket_type_id=u())),
     'ADMISSION_ACCEPTED': P(None, dict(entry_no=1, outcome='ACCEPTED'), dict(record_id=R.randint(4000, 9000), request_fingerprint_prefix=tid, ticket_id=tk['id'])),
     'ADMISSION_DUPLICATE': P(None, dict(outcome='DUPLICATE'), dict(record_id=R.randint(4000, 9000), request_fingerprint_prefix=tid, ticket_id=tk['id'])),
     'ADMISSION_REJECTED': P(None, dict(outcome='REJECTED'), dict(record_id=R.randint(4000, 9000), request_fingerprint_prefix=tid, ticket_id=tk['id'])),
     'EVENT_UPDATED': P(dict(title=ev['title']), dict(title=ev['title']), dict(changed_fields=['description', 'startsAt'])),
     'EVENT_CREATED': P(None, dict(title=ev['title'], status='DRAFT', category='MUSIC'), None), 'EVENT_PUBLISHED': P(dict(status='DRAFT'), dict(status='PUBLISHED'), None),
     'TICKET_TYPE_CREATED': P(None, dict(name=R.choice(['Phổ thông', 'VIP', 'Early bird']), price_cents=R.choice([15000000, 45000000]), quota=200, max_entries=1, bundle_size=1), None),
     'COUPON_UPDATED': P(dict(active=True), dict(active=False), None), 'TICKET_TRANSFERRED': P(dict(status='ISSUED'), dict(status='VOID'), dict(new_ticket_id=u(), transfer_count=1)),
     'TICKET_RESENT': P(None, None, dict(requester_role=R.choice(['USER', 'ORGANIZER']))),
     'ACCOUNT_LOCKED': P(dict(status='ACTIVE', failed_attempts=5), dict(status='LOCKED', sessions_revoked=2), dict(trigger='FAILED_LOGINS')),
     'ADMIN_PASSWORD_THROTTLED': P(dict(failed_attempts=8), dict(throttle_seconds=900), dict(trigger='FAILED_LOGINS')),
     'ROLE_CHANGED': P(dict(roles=['USER']), dict(roles=['ORGANIZER']), None), 'ACCOUNT_STATUS_CHANGED': P(dict(status='LOCKED'), dict(status='ACTIVE', sessions_revoked=0), None),
     'REFRESH_TOKEN_REVOKED': P(None, dict(revoked=True), dict(reason='LOGOUT')), 'EMAIL_VERIFIED': P(dict(email_verified=False), dict(email_verified=True), None),
     'EMAIL_VERIFICATION_REQUESTED': P(None, None, dict(window_seconds=300, suppressed_count=0)), 'PASSWORD_RESET_REQUESTED': P(None, None, dict(window_seconds=300, suppressed_count=0)),
     'DEVICE_REGISTERED': P(None, dict(status='ACTIVE'), None), 'DEVICE_REVOKED': P(dict(status='ACTIVE'), dict(status='REVOKED'), None),
     'AUDIT_SENSITIVE_READ': P(None, None, dict(target_kind='EVENT', result_count=1)), 'AUDIT_EXPORT_CREATED': P(None, None, dict(format='csv', row_count=R.choice([312, 1840, 96]), filter_names='from,to,outcome')),
     'REPORT_EXPORTED': P(None, None, dict(report_kind='SALES', format='csv')), 'FINANCIAL_CASE_OPENED': P(None, dict(state='OPEN', case_type='LATE_CAPTURE', severity='HIGH'), dict(payment_request_id=u())),
     'WAITLIST_ENTRY_CHANGED': P(dict(status='WAITING'), dict(status='NOTIFIED'), dict(quantity=R.choice([1, 2]))), 'PAYMENT_REFUND_REQUESTED': P(None, dict(refund_state='REQUESTED', refund_kind='FULL'), dict(reservation_id=u())),
     'TICKET_REFUNDED': P(dict(status='ISSUED'), dict(status='REFUNDED'), dict(reservation_id=u())),
    }.get(a, (None, None, None))
DOORS = ('ADMISSION_ACCEPTED', 'ADMISSION_DUPLICATE', 'ADMISSION_REJECTED', 'DEVICE_AUTHENTICATED', 'ADMISSION_IDEMPOTENT_REPLAY')
SYSACT = ('ACCOUNT_LOCKED', 'ADMIN_PASSWORD_THROTTLED', 'TICKET_ISSUED', 'RESERVATION_CONFIRMED', 'RESERVATION_EXPIRED_OR_CANCELLED', 'FINANCIAL_CASE_OPENED')
ORGACT = ('EVENT_CREATED', 'EVENT_UPDATED', 'EVENT_PUBLISHED', 'TICKET_TYPE_CREATED', 'COUPON_UPDATED')
ADMACT = ('ROLE_CHANGED', 'ACCOUNT_STATUS_CHANGED', 'DEVICE_REGISTERED', 'DEVICE_REVOKED', 'AUDIT_SENSITIVE_READ', 'AUDIT_EXPORT_CREATED', 'REPORT_EXPORTED')
for _ in range(5200):
    a, o, _w = R.choices(W, weights=[w[2] for w in W])[0]
    d = int(min(29, R.expovariate(1 / 11))) if R.random() < .55 else R.randrange(30)
    hr = int(max(15, min(23, R.gauss(18.5, 1.5)))) if a in DOORS else int(max(0, min(23, R.gauss(14, 4.5))))
    t = (NOW - dt.timedelta(days=d)).replace(hour=hr, minute=R.randrange(60), second=R.randrange(60), microsecond=0)
    if t > NOW: t -= dt.timedelta(days=1)
    c = cat[a]; ev = R.choice(events); tk = R.choice(tickets[1:]); usr = R.choice(buyers); dv = R.choice(devices)
    if a in DOORS: actor = DEV(dv)
    elif a == 'ADMISSION_REJECTED_UNAUTHENTICATED' or (a == 'LOGIN' and o != 'SUCCESS' and R.random() < .6): actor = ANON
    elif a in SYSACT: actor = SYS
    elif a in ORGACT: actor = USER(R.choice(orgs))
    elif a in ADMACT: actor = USER(admin)
    else: actor = USER(usr)
    rt = c['resourceType']
    rid = {'USER': (actor[1] if actor[0] == 'USER' and a not in ADMACT else R.choice(users)['id']), 'EVENT': ev['id'], 'TICKET': tk['id'], 'DEVICE': dv['id']}.get(rt)
    reason = None
    if o == 'DENIED': reason = {'LOGIN': 'ACCOUNT_LOCKED', 'ADMISSION_REJECTED': R.choice(['INVALID_SIGNATURE', 'WRONG_EVENT', 'EXPIRED_WINDOW', 'TICKET_VOIDED']), 'ADMISSION_DUPLICATE': 'DUPLICATE',
        'RESERVATION_CREATED': R.choice(['SOLD_OUT', 'ACTIVE_RESERVATION_LIMIT']), 'ADMISSION_REJECTED_UNAUTHENTICATED': R.choice(['DEVICE_NOT_FOUND', 'DEVICE_REVOKED'])}.get(a, 'ACCESS_DENIED')
    if o == 'FAILURE': reason = 'INVALID_CREDENTIALS' if a == 'LOGIN' else 'PROVIDER_DECLINED'
    b, af, m = payload(a, o, ev, tk)
    mk(a, o, t, actor, rt, rid, ev['id'] if c['domain'] in ('CATALOG', 'CHECKIN', 'PAYMENT') and rt != 'USER' else None, None, reason, b, af, m)
# curated stories
S = {}; tk = tickets[0]; ev = events[0]; buyer = buyers[0]; dvA, dvB = devices[0], devices[1]; corr = 'req-7c41a9d2'; t0 = NOW - dt.timedelta(days=2, hours=3)
resv = u()
mk('RESERVATION_CREATED', 'SUCCESS', t0, USER(buyer), 'RESERVATION', resv, ev['id'], corr, None, None, dict(status='RESERVED', ticket_count=2, total_cents=90000000, discount_cents=0, coupon_applied=False), dict(source='WEB', ticket_type_id=u()))
mk('PAYMENT_CAPTURED_OR_CONFIRMED', 'SUCCESS', t0 + dt.timedelta(minutes=3), USER(buyer), 'PAYMENT', u(), ev['id'], corr, None, None, dict(status='CAPTURED', provider='MOCK', amount_cents=90000000), dict(reservation_id=resv))
mk('RESERVATION_CONFIRMED', 'SUCCESS', t0 + dt.timedelta(minutes=3, seconds=2), SYS, 'RESERVATION', resv, ev['id'], corr, None, dict(status='RESERVED'), dict(status='CONFIRMED'), dict(ticket_count=2))
mk('TICKET_ISSUED', 'SUCCESS', t0 + dt.timedelta(minutes=3, seconds=4), SYS, 'TICKET', tk['id'], ev['id'], corr, None, None, dict(status='ISSUED', source='PURCHASE'), dict(reservation_id=resv, ticket_type_id=u()))
ta = NOW - dt.timedelta(hours=1, minutes=12)
mk('ADMISSION_ACCEPTED', 'SUCCESS', ta, DEV(dvA), 'ADMISSION', u(), ev['id'], 'req-9f3c41ab', None, None, dict(entry_no=1, outcome='ACCEPTED'), dict(record_id=7711, request_fingerprint_prefix='a1b2c3d4', ticket_id=tk['id']))
dup = mk('ADMISSION_DUPLICATE', 'DENIED', ta + dt.timedelta(minutes=19), DEV(dvB), 'ADMISSION', u(), ev['id'], 'req-9f3c41aa', 'DUPLICATE', None, dict(outcome='DUPLICATE'), dict(record_id=7719, request_fingerprint_prefix='e5f6a7b8', ticket_id=tk['id']))
corr2 = 'req-3be0d5c7'; tt = NOW - dt.timedelta(minutes=47); b2 = buyers[3]; resv2 = u(); ev2 = events[1]
mk('LOGIN', 'SUCCESS', tt, USER(b2), 'USER', b2['id'], None, corr2, None, None, None, dict(auth_method='PASSWORD', failed_attempts=1, suppressed_count=0, window_seconds=300))
mk('RESERVATION_CREATED', 'SUCCESS', tt + dt.timedelta(seconds=41), USER(b2), 'RESERVATION', resv2, ev2['id'], corr2, None, None, dict(status='RESERVED', ticket_count=3, total_cents=135000000, discount_cents=0, coupon_applied=False), dict(source='WEB', ticket_type_id=u()))
pf = mk('PAYMENT_CAPTURED_OR_CONFIRMED', 'FAILURE', tt + dt.timedelta(minutes=2, seconds=10), USER(b2), 'PAYMENT', u(), ev2['id'], corr2, 'PROVIDER_DECLINED', None, dict(status='FAILED', provider='MOCK', amount_cents=135000000), dict(reservation_id=resv2))
mk('RESERVATION_EXPIRED_OR_CANCELLED', 'SUCCESS', tt + dt.timedelta(minutes=12), SYS, 'RESERVATION', resv2, ev2['id'], corr2, None, dict(status='RESERVED'), dict(status='CANCELLED'), dict(ticket_count=3))
S = dict(ticket=tk['id'], buyer=buyer['id'], duplicate=dup['eventId'], traceCorrelation=corr2, paymentFailure=pf['eventId'], traceBuyer=b2['id'], ticketCorrelation=corr)
evs.sort(key=lambda e: (e['occurredAt'], e['eventId']), reverse=True)

# ---------------- aggregates
cnt = lambda f: dict(Counter(f(e) for e in evs).most_common())
stats = dict(synthetic=True, window=dict(from_=(NOW - dt.timedelta(days=30)).isoformat(), to=NOW.isoformat()), total=len(evs), byDomain=cnt(lambda e: e['domain']), byAction=cnt(lambda e: e['action']),
    byOutcome=cnt(lambda e: e['outcome']), bySource=cnt(lambda e: e['sourceService']), byActorType=cnt(lambda e: e['actor']['type']), byReason=cnt(lambda e: e['reasonCode'] or '(none)'),
    distinctActors=len({e['actor']['id'] for e in evs}), distinctCorrelations=len({e['correlationId'] for e in evs}))
day = {}; hour = {}; cut = (NOW - dt.timedelta(hours=24)).strftime('%Y-%m-%dT%H')
for e in evs:
    day.setdefault(e['occurredAt'][:10], Counter())[e['outcome']] += 1
    if e['occurredAt'][:13] >= cut: hour.setdefault(e['occurredAt'][:13], Counter())[e['outcome']] += 1
actorc = Counter(e['actor']['id'] for e in evs if e['actor']['id'])
agg = dict(byDay={k: dict(v) for k, v in sorted(day.items())}, byHour={k: dict(v) for k, v in sorted(hour.items())}, topActors=[dict(id=k, n=n) for k, n in actorc.most_common(6)])
ranges = {}
for key, hrs in (('24h', 24), ('7d', 168), ('30d', 720)):
    lim = (NOW - dt.timedelta(hours=hrs)).strftime('%Y-%m-%dT%H:%M:%S')
    sub = [e for e in evs if e['occurredAt'][:19] >= lim]
    ranges[key] = dict(total=len(sub), byOutcome=dict(Counter(e['outcome'] for e in sub)), byAction=dict(Counter(e['action'] for e in sub).most_common(12)),
        byAO=dict(Counter(e['action'] + '|' + e['outcome'] for e in sub)), bySeverity=dict(Counter(cat[e['action']]['severity'][e['outcome']] for e in sub)), byActorType=dict(Counter(e['actor']['type'] for e in sub)),
        topActors=[dict(id=k, n=n) for k, n in Counter(e['actor']['id'] for e in sub if e['actor']['id']).most_common(5)], byDomain=dict(Counter(e['domain'] for e in sub)))
agg['ranges'] = ranges
fmt = lambda t: t.strftime('%Y-%m-%dT%H:%M:%S.000Z')
runs = []
for i in range(10):
    for sv in ('identity-service', 'ticketing-platform'):
        st = NOW - dt.timedelta(hours=6 * i + (0 if sv == 'identity-service' else 1)); status = 'SOURCE_UNAVAILABLE' if (i == 3 and sv == 'ticketing-platform') else 'COMPLETED'
        sc = 900 + 40 * (10 - i) if sv == 'identity-service' else 3200 + 140 * (10 - i); dis = 3 if (i == 0 and sv == 'ticketing-platform') else 0
        runs.append(dict(runId=u(), sourceService=sv, status=status, startedAt=fmt(st), finishedAt=fmt(st + dt.timedelta(seconds=R.randint(6, 40))),
            sourceCount=None if status != 'COMPLETED' else sc, matchedCount=None if status != 'COMPLETED' else sc - dis, discrepancyCount=None if status != 'COMPLETED' else dis))
latest_run = next(r for r in runs if r['sourceService'] == 'ticketing-platform')['runId']
missing = [u() for _ in range(2)]
it = lambda i, run, sv, ev_, kind, det, op, cl, rv: dict(itemId=i, runId=run, sourceService=sv, eventId=ev_, kind=kind, detail=det, openedAt=fmt(op), closedAt=fmt(cl) if cl else None, reviewState=rv)
items = [it(41, latest_run, 'ticketing-platform', missing[0], 'MISSING_IN_CENTRAL', 'PUBLISHED_OLDER_THAN_INGEST_SLA', NOW - dt.timedelta(hours=7), None, None),
         it(42, latest_run, 'ticketing-platform', missing[1], 'MISSING_IN_CENTRAL', 'PUBLISHED_OLDER_THAN_INGEST_SLA', NOW - dt.timedelta(hours=7), None, 'INVESTIGATING'),
         it(43, latest_run, 'ticketing-platform', u(), 'PUBLISHED_NOT_INGESTED', 'WITHIN_INGEST_SLA', NOW - dt.timedelta(minutes=22), None, None),
         it(38, runs[8]['runId'], 'identity-service', u(), 'MISSING_IN_CENTRAL', 'PUBLISHED_OLDER_THAN_INGEST_SLA', NOW - dt.timedelta(days=2), NOW - dt.timedelta(days=1, hours=18), 'ACKNOWLEDGED'),
         it(37, runs[9]['runId'], 'ticketing-platform', u(), 'NOT_YET_PUBLISHED', 'PENDING', NOW - dt.timedelta(days=2, hours=2), NOW - dt.timedelta(days=2), None)]
fl = lambda i, k, sv, rc, inc, sto, n, f, l, rs=None, rb=None: dict(failureId=i, kind=k, eventId=u(), sourceService=sv, reasonCode=rc, incomingFingerprint=inc, storedFingerprint=sto, occurrences=n, firstSeenAt=fmt(f), lastSeenAt=fmt(l), resolvedAt=fmt(rs) if rs else None, resolvedBy=rb)
fails = [fl(19, 'INVALID_SCHEMA', 'ticketing-platform', 'SCHEMA_VIOLATION', fp('a'), None, 3, NOW - dt.timedelta(hours=9), NOW - dt.timedelta(hours=2)),
         fl(18, 'INTEGRITY_CONFLICT', 'identity-service', 'FINGERPRINT_DIFFERS', fp('b'), fp('c'), 1, NOW - dt.timedelta(days=1, hours=4), NOW - dt.timedelta(days=1, hours=4)),
         fl(17, 'DESERIALIZATION', 'ticketing-platform', 'NOT_JSON', None, None, 1, NOW - dt.timedelta(days=4), NOW - dt.timedelta(days=4), NOW - dt.timedelta(days=3, hours=20), 'system')]
def fresh(sv, n_open, kinds, run, cs, cc):
    ne = next(e for e in evs if e['sourceService'] == sv)
    return dict(sourceService=sv, newestEvent=dict(occurredAt=ne['occurredAt'], ingestedAt=fmt(NOW - dt.timedelta(seconds=4))),
        checkpoint=dict(lastCompleteRunId=run['runId'], lastCompleteStartedAt=run['startedAt'], sourceEventCount=cs, centralEventCount=cc, openDiscrepanciesAtThatRun=n_open, updatedAt=run['finishedAt']), latestRun=run, openItemsByKind=kinds)
ri = next(r for r in runs if r['sourceService'] == 'identity-service'); rt_ = next(r for r in runs if r['sourceService'] == 'ticketing-platform')
status = dict(asOf=dict(queriedAt=fmt(NOW), completeness='NOT_ASSERTED', sources=[fresh('identity-service', 0, {}, ri, 1260, 1260), fresh('ticketing-platform', 3, {'MISSING_IN_CENTRAL': 2, 'PUBLISHED_NOT_INGESTED': 1}, rt_, 4600, 4597),
    dict(sourceService='audit-service', newestEvent=dict(occurredAt=fmt(NOW - dt.timedelta(minutes=3)), ingestedAt=fmt(NOW - dt.timedelta(minutes=3))), checkpoint=None, latestRun=None, openItemsByKind={})]), openIngestionFailures=2)
recon = dict(status=status, runs=runs, items=items, failures=fails, reviews={'42': [dict(reviewId=u(), status='INVESTIGATING', justification='Đã hỏi đội vé: bản ghi gửi lúc 02:10, chờ kiểm tra hàng đợi Kafka.', reviewerUserId=admin['id'], reviewedAt=fmt(NOW - dt.timedelta(hours=3)))]})
clean = [{k: v for k, v in e.items() if not k.startswith('_')} for e in evs]
details = {e['eventId']: dict({k: v for k, v in e.items() if not k.startswith('_')}, sourceSeq=e['_p']['sourceSeq'], schemaVersion='1.0', ingestedAt=e['occurredAt'], before=e['_p']['before'], after=e['_p']['after'], metadata=e['_p']['metadata']) for e in evs}
WR = lambda n, o: json.dump(o, open(os.path.join(ROOT, 'data', n), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
WR('events-sample.synthetic.json', dict(synthetic=True, note='Generated by tools/build_data.py (seeded). NOT live data. Shape = list items of GET /api/admin/audit/events.', count=min(400, len(clean)), items=clean[:400]))
WR('event-details-sample.synthetic.json', dict(synthetic=True, note='Shape = GET /events/{id}. One example per action/outcome.', items=list({(d['action'], d['outcome']): d for d in details.values()}.values())))
WR('stats.synthetic.json', dict(stats=stats, aggregates=agg)); WR('reconciliation.synthetic.json', recon)
WR('directory.synthetic.json', dict(note='PROPOSED API response (id -> display). Not in the current backend.', items=D))
keep = {e['eventId'] for e in clean[:260]} | {e['eventId'] for e in clean if e['correlationId'] in (corr, corr2, 'req-9f3c41ab', 'req-9f3c41aa') or e['resource']['id'] == tk['id'] or e['action'] == 'AUDIT_EXPORT_CREATED'}
proto = [details[e['eventId']] for e in clean if e['eventId'] in keep]
open(os.path.join(ROOT, 'prototypes', 'catalog.js'), 'w', encoding='utf-8').write('window.CATALOG=%s;\n' % json.dumps(full, ensure_ascii=False))
open(os.path.join(ROOT, 'prototypes', 'data.js'), 'w', encoding='utf-8').write('window.AUDIT=%s;\n' % json.dumps(dict(now=NOW.strftime('%Y-%m-%dT%H:%M:%SZ'), events=proto, stats=stats, agg=agg, recon=recon, directory=D, stories=S, admin=admin, devices=devices, eventDir=events), ensure_ascii=False))
print('actions', len(cat), 'events', len(evs), 'proto', len(proto), stats['byOutcome'])
