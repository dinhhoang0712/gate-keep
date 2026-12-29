#!/usr/bin/env bash
# Periodic backup of the three Development databases + globals, each restore-verified (via backup-target.sh).
# Output: D:/Dev/project-backups/audit-target-periodic (override AUDIT_BACKUP_DIR). Nothing is deleted; retention is an Owner decision.
# No off-machine copy is made (documented limitation).
set -euo pipefail
export MSYS_NO_PATHCONV=1
exec "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/backup-target.sh" "${AUDIT_BACKUP_DIR:-D:/Dev/project-backups/audit-target-periodic}"
