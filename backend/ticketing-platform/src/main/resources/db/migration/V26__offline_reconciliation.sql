-- BATCH-08 Phase 05: reconciliation state of observations and the closing-sync candidate flag.
-- AFTER_AUTHORITY: claimed by the device after its authority ended (never handed to the Admission Engine).
-- RECOVERED_FOR_REVIEW: imported by an administrator from a REVOKED device's queue (never an admission, never auto-reconciled).
ALTER TABLE offline_observations
    ADD COLUMN reconciliation_status VARCHAR(24) NOT NULL DEFAULT 'NONE'
        CONSTRAINT chk_offline_observation_recon CHECK (reconciliation_status IN ('NONE', 'AFTER_AUTHORITY', 'RECOVERED_FOR_REVIEW', 'REVIEWED')),
    ADD COLUMN recovered_by VARCHAR(255),
    ADD CONSTRAINT chk_offline_observation_recovered CHECK ((reconciliation_status = 'RECOVERED_FOR_REVIEW') = (recovered_by IS NOT NULL));
ALTER TABLE offline_sync_batches ADD COLUMN close_candidate BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX idx_offline_observations_recon ON offline_observations (designation_id, reconciliation_status) WHERE reconciliation_status <> 'NONE';
