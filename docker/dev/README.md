# docker/dev — Development Compose layers

Supported entry point: `scripts/audit-cutover/dev-compose.sh <docker compose args>` (full guide: `docs/operations/dev-deployment.md`).

| File | Role | In Git |
|---|---|---|
| `../../docker-compose.yml` | authoritative base (3 backends, one PostgreSQL with 3 databases, ZooKeeper, Broker, Kafka UI, object storage, frontend/NGINX, one-shot provisioning jobs) | yes |
| `compose.local.yml` | machine-specific: attaches EXISTING data volumes and local image tags; optional for a new install | no (git-ignored); template `compose.local.example.yml` |
| `compose.dev-importer.yml` | images for the historical importer, used only with `docker compose run --no-deps` | yes |
| `../qa/compose.isolated.yml`, `../qa/compose.b08.yml`, `../qa/compose.b09.yml` | isolated QA stacks (own project name, ports 55xxx/56xxx/58xxx, no fixed container names) | yes |

Superseded overrides (`compose.dev-auth3.yml`, `compose.auth4-importer.yml`, `compose.dev.yml`) were archived in `docs/qa/centralized-audit/phase13/archive-compose/`; nothing references them any more.
Never run `down`, `docker volume prune` or `docker system prune` against the Development project; the wrapper refuses them.
