# Storage acceptance report — BATCH-03 (RustFS object storage for event images)

Written for: Technical Lead (final acceptance review). Every row cites executed evidence; scenarios without evidence are listed in section 3.

## 1. Evidence matrix

| Area | Result | Evidence (executed) |
|---|---|---|
| RustFS version and digest | PASS | `docker-compose.yml`: `rustfs/rustfs@sha256:69bd3c4d8d79b74723bfd68c9fbd9085155d4d4b44a5a136d87502f3075cc68c` (1.0.7, multi-arch index; amd64 manifest `sha256:d56a18b7…db8774`). Provenance attestation names source `github.com/rustfs/rustfs`, revision `03c8a1733d57a6ffc3095f63f765d396f5d04a3a` (ADR-B03-10). Running container image id `69bd3c4d8d79`. |
| License and provider provenance | PASS (documented) | Apache-2.0; no license key required — verified by running the pinned image (ADR-B03-10). MinIO Community, MinIO AIStor Free rejected with reasons; SeaweedFS stays the fallback behind the same `ObjectStoragePort`. |
| Security configuration | PASS | Ports bound to `127.0.0.1` only (9000 S3, 9001 console); `mem_limit: 512m`; root credentials come only from the git-ignored `.env` (compose fails when unset); logger level `error`; health check on `/health`. Console is enabled for development on loopback only. |
| Application credential isolation | PASS | `S3StorageAdapterRustFsIT#applicationCredentialsCannotTouchAnotherBucketOrAdministerStorage`; `scripts/object-storage/provision.ps1` creates ONE application user limited to object read/write/delete in `ticketing-public-media`; root credentials never leave the container; app secret read from `.env`, never printed. |
| Private bucket enforcement | PASS | `S3StorageAdapterRustFsIT#privateBucketsRejectAnonymousAndBadlySignedRequests`. Browsers never see storage endpoints: images are served through `GET /api/event-images/{id}` (`CanonicalEventImageIT`, `EventImageStorageIT#publicGetServesBannerAndThumbnailFromObjectStorageWithSecurityHeaders`). |
| S3 compatibility | PASS | `S3StorageAdapterRustFsIT`: round trip preserves bytes/content-type/length; repeated PUT idempotent; wrong SHA-256 rejected and nothing stored; missing object reported and delete idempotent; delete removes; unsafe keys refused before any network call (10 tests, real RustFS). |
| V15 migration | PASS | `MigrationV15StorageIT#legacyRowsKeepTheirBytesAndIdentifiersAndStayLegacy`, `#theNewShapeIsEnforcedByConstraints` (isolated PostgreSQL container); `EventImageStorageIT#legacyRowsStayServableAtTheirOriginalUrl`. |
| Object and metadata consistency | PASS | `EventImageStorageIT`: upload stores normalised banner+thumbnail with verified metadata; `#aMetadataFailureAfterTheObjectsAreWrittenIsCompensated`; `#cleanupReclaimsOnlyOldUnfinishedRowsAndNeverReadyOnes`; `#readyMetadataWithAMissingObjectIsNotFoundAndAnOutageIsServiceUnavailable`. Live: `seed-standard-ticketing-dataset.ps1 -Mode validate` → 60 READY banners, 60 thumbnails, 60 distinct checksums, 0 image problems (re-run after the Docker restart of 2026-12-11). |
| Failure handling and compensation | PASS | `EventImageStorageIT#storageOutageFailsTheUploadWithoutAnyFallbackToPostgres` (503, no fallback); `S3StorageAdapterRustFsIT#unreachableStorageIsReportedAsUnavailable`; compensation test above; `CanonicalEventImageIT` (invalid files, limits, no rows for rejected uploads), `CanonicalUploadLimitIT` (413). |
| Restart persistence | PASS | Test: `S3StorageAdapterRustFsIT#objectsSurviveAServerRestart`. Live: the Docker engine and the `object-storage` container were restarted on 2026-12-11; afterwards dataset `validate` still found all 60 banners/thumbnails READY with unchanged checksums. |
| Actual resource consumption (idle, live) | MEASURED | `docker stats` (idle, 2026-12-11): CPU 0.09 %, memory 61.5 MiB of the 512 MiB limit (12 %). Data volume `/data` 22 MB for 60 banners + 60 thumbnails (+ test remnants). Image size 139 MB. |

## 2. Contract deviations recorded under ADR-B03-10

- Stored and served rendition is a normalised **JPEG** (banner ≤ 1600×900, thumbnail ≤ 480×270); the canonical input may be PNG. Content validation is by decoding (not by file extension or declared type).
- `POST /api/manage/event-images` answers `201 Created` with `Location` (changed in the closure round to follow the canonical TC-EVT-09-01).

## 3. Scenarios WITHOUT evidence (stated explicitly)

- Resource consumption **under load** (upload/read throughput, latency, memory growth) was not measured; only idle consumption above.
- No vulnerability scan of the pinned image was executed here (the ADR records the advisory review done at selection time).
- Backup/restore and disaster recovery of the object-storage volume were not tested (development single node, no erasure coding; not a production topology).
- Multi-node/HA behaviour is out of scope (single node, development only).
- Console hardening (disabling `RUSTFS_CONSOLE_ENABLE`) was not exercised; it is reachable on loopback only.
