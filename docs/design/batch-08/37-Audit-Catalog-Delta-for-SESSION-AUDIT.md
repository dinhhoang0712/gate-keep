# BATCH-08 audit catalog delta (for SESSION-AUDIT; audit-contract is NOT edited by BATCH-08)

Requested by SESSION-AUDIT: exact action names, outcomes, actor types and allowlisted keys. SESSION-AUDIT applies this only after BATCH-08 is accepted; until then the AE-OFF rows stay DEFERRED_FEATURE. Names follow D-B08-34 (states GRANTED, ACTIVE, REVOKED, EXPIRED, CLOSED; resolution UNRESOLVED, RECONCILED, CESSATION).

| ID | Action | Outcomes | Actor type | after / before keys | metadata keys |
|---|---|---|---|---|---|
| AE-OFF-001 | OFFLINE_AUTHORITY_DESIGNATED | SUCCESS, DENIED | USER (admin/organizer) | after: state=GRANTED, epoch | designation_id, device_id, event_scope |
| AE-OFF-002 (rename of OFFLINE_AUTHORITY_TERMINATING) | OFFLINE_AUTHORITY_STATE_CHANGED | SUCCESS | USER or SYSTEM | before: state; after: state, epoch | designation_id, device_id, reason (ACTIVATED, REVOKED, EXPIRED) |
| AE-OFF-003 | OFFLINE_AUTHORITY_CLOSED | SUCCESS | USER or SYSTEM | before: state; after: state=CLOSED, resolution (RECONCILED or CESSATION) | designation_id, evidence_kind (E1, E2), evidence_ref |
| AE-OFF-004 | OFFLINE_SNAPSHOT_CREATED (replaces CERTIFICATE_ISSUED) | SUCCESS, DENIED | SYSTEM or USER | after: version, denied_count | designation_id, snapshot_id, deny_digest |
| AE-OFF-007 | LOCAL_PROVISIONAL_ADMISSION_OBSERVED | OBSERVED only | DEVICE | after: local_decision | source (OFFLINE_SYNC), offline_seq, designation_id, client_reported_at, server_received_at, local_reason, ticket_id |
| AE-OFF-008 | SYNC_BATCH_RECEIVED | SUCCESS, FAILURE | DEVICE | after: item_count | batch_id, designation_id, authority_epoch |
| AE-OFF-009 | SYNC_BATCH_REJECTED | DENIED | DEVICE | reason (DEVICE_REVOKED, AUTHORITY_NOT_ACTIVE, BATCH_CONFLICT) | batch_id, designation_id |

Rules: observation events are client-reported claims (OBSERVED) and are never used as an admission authorization source; authoritative admissions keep AE-ADM-001/002/003/006 from the existing check-in insert path, with provenance keys `source=OFFLINE_SYNC`, `offline_seq`, `designation_id`, `client_reported_at`, `server_received_at` (D-B08-32). No QR payload, API key, holder name or e-mail is copied.
