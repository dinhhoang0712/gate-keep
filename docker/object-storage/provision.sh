#!/bin/sh
# Idempotent provisioning of the RustFS object store (compose service object-storage-provision; the manual twin is scripts/object-storage/provision.ps1).
# Creates the private bucket, a least-privilege policy and ONE application user that can only read/write/delete objects in that bucket.
# Root credentials come from the environment of this one-shot container only; the application secret is never printed. Safe to re-run:
# existing bucket/policy/user are left in place and the user's secret is not rotated.
set -eu
BUCKET="${OBJECT_STORAGE_BUCKET:-ticketing-public-media}"
rc alias set local "$OBJECT_STORAGE_ENDPOINT" "$RUSTFS_ACCESS_KEY" "$RUSTFS_SECRET_KEY" >/dev/null
if rc ls "local/$BUCKET" >/dev/null 2>&1; then echo "bucket $BUCKET: exists"; else rc mb "local/$BUCKET" >/dev/null && echo "bucket $BUCKET: created"; fi
cat > /tmp/policy.json <<POLICY
{"Version":"2012-10-17","Statement":[
 {"Effect":"Allow","Action":["s3:ListBucket","s3:GetBucketLocation"],"Resource":["arn:aws:s3:::$BUCKET"]},
 {"Effect":"Allow","Action":["s3:GetObject","s3:PutObject","s3:DeleteObject"],"Resource":["arn:aws:s3:::$BUCKET/*"]}]}
POLICY
rc admin policy create local/ ticketing-media-rw /tmp/policy.json >/dev/null && echo "policy: applied"
if rc admin user info local/ "$OBJECT_STORAGE_APP_ACCESS_KEY" >/dev/null 2>&1; then echo "user: exists (secret unchanged)"; else rc admin user add local/ "$OBJECT_STORAGE_APP_ACCESS_KEY" "$OBJECT_STORAGE_APP_SECRET_KEY" >/dev/null && echo "user: created"; fi
rc admin policy attach local/ ticketing-media-rw --user "$OBJECT_STORAGE_APP_ACCESS_KEY" >/dev/null 2>&1 || true
echo "policy attached to user"
