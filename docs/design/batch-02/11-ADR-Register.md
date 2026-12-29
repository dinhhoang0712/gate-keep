# BATCH-02 ADR Register

All decisions below are approved design decisions or recommendations, not implemented.

| ADR | Decision | Status | Rationale / consequences |
| --- | --- | --- | --- |
| ADR-01 | Resolve current account status/roles on protected requests; Identity is source of truth. | Approved | Satisfies stale-token requirement; adds per-protected-request dependency and latency. |
| ADR-02 | Ticketing calls a protected Identity authority endpoint with both user JWT and separate service credential. | Approved | Smallest cross-service mechanism found; production TLS, secret storage/rotation, and route isolation must be supplied. |
| ADR-03 | Fail closed with 503 on authority service failure; no stale-role fallback/cache. | Approved | Protects authority correctness; public browsing stays independent. |
| ADR-04 | Use one PostgreSQL transaction-level advisory lock for every mutation that can reduce ACTIVE ADMIN count, including automatic lockout; recheck current actor authority and invariant in-transaction with consistent lock order. | Approved | Serializes the cross-row invariant across Identity instances; every writer must participate. |
| ADR-05 | Persist successful actor/target/action/before/after admin mutations in additive append-only audit storage atomically; security failure events are a separate sanitized stream. | Approved | Makes audit and mutation atomic; identity audit retention policy remains to be set. |
| ADR-06 | Consume single-use tokens with conditional UPDATE and exact affected-row check. | Approved | Database arbitration is direct; shared user→token→refresh lock order protects related state. |
| ADR-07 | Serialize account lockout and successful counter reset on the user row under the shared admin-count guard when the mutation can reduce ACTIVE ADMIN count; never hold an outer user lock while calling REQUIRES_NEW failure recording. | Approved | Prevents lost increments and establishes ordering for concurrent good/bad attempts. |
| ADR-08 | Apply CR-IDN-001: ordinary accounts lock after five failures; ADMIN locks only if another ACTIVE ADMIN remains; final ADMIN stays ACTIVE under fixed 15-minute 429 password throttle with Retry-After. No extension, tokens, or attacker-triggered session revoke; expiry resets window; reset clears state. | Approved | Resolves the lockout/invariant conflict and retains targeted DoS risk. |
| ADR-09 | Use a dedicated self-profile projection with exactly six approved fields. | Approved | Avoids leaking lockout/creation metadata from shared ADMIN response. |
| ADR-10 | Clamp oversized ADMIN page size to 100; reject invalid page and nonpositive size. | Approved | Deterministic behavior that preserves contract absent contrary API documentation. Verify compatibility before implementation. |
| ADR-11 | Align to a supported Spring Boot/Security release, then use Argon2id for new/reset credentials, legacy BCrypt verify-and-upgrade with explicit scheme marker. | Approved design; dependency migration and parameter benchmark required | Requires exact format vectors, Bouncy Castle provider dependency, hash-column capacity check, benchmark, and careful rollback support. Existing Boot 3.3.10 manages Security 6.3.8 in the resolved Maven tree and is affected by CVE-2025-22234. Recommend Spring Boot 4.2.0 with its managed Spring Security 7.2.0 after compatibility assessment; see vendor source review in ADR-11. |
| ADR-12 | Enforce PD-18 server-side; clients mirror validation; flow-specific invalid-token mapping. | Approved | Prevents mutation on invalid requests and preserves refresh 401 vs verify/reset 400. |
| ADR-13 | Web/Mobile clear local session on all logout outcomes and report server revocation only after 204. | Approved | Avoids trapping users offline and prevents false confirmation. |
| ADR-14 | Payment lookup reads persisted operational histories only; no provider call or derived/fabricated alerts. | Approved | Preserves read-only semantics; BATCH-05 must define source-of-truth alert/disposition data. |
| ADR-15 | Split WP-08A (current ADMIN, stale JWT, existing read-only lookup, no provider calls) into BATCH-02 and WP-08B (durable alert/risk/disposition/evidence projection) into BATCH-05. | Approved dependency | Do not fabricate data; AC-PAY-09-01 history and FR-PAY-09 are not fully verified until source contract, owner and closure evidence exist. |


## Dependency evidence reviewed 2026-12-10
Resolved `backend/identity-service` dependency tree: Spring Boot 3.3.10 manages Spring Security 6.3.8, including `spring-security-crypto`, `core`, `config`, OAuth2 resource server and `spring-security-test`. Spring's CVE-2025-22228 covers BCrypt >72-character prefix-equivalence; CVE-2025-22234 identifies Security 6.3.8 as affected and 6.3.9 as fixed. Recommended target alignment is Spring Boot 4.2.0 / its Spring Security 7.2.0 BOM-managed line (official release records dated November 19/20, 2026), without pinning individual Security modules outside the Boot BOM. Boot 4 is a major migration: verify Springdoc compatibility, API changes, Java 21 build, and all modules before adopting. No dependency upgrade was performed here.

For password storage, use framework-supported Argon2id, m=19,456 KiB (19 MiB), t=2, p=1, unique random salt; benchmark throughput and peak concurrency before final production parameters. Store explicit scheme marker and complete encoded value. Verify legacy BCrypt only within its safe 72-byte UTF-8 boundary; reject longer ambiguous legacy inputs and provide password-reset recovery. On successful legacy login, upgrade atomically to Argon2id. New registrations and resets use Argon2id. Rollback must retain an Argon2id-capable reader; never roll application binaries back to BCrypt-only code after Argon2id hashes exist. Inspect hash column capacity. No custom prehash or cryptographic primitive.


## Official source references
- Spring Security advisory CVE-2025-22228: https://spring.io/security/cve-2025-22228/
- Spring Security advisory CVE-2025-22234: https://spring.io/security/cve-2025-22234/
- Spring Boot support policy and current releases: https://spring.io/projects/spring-boot
- OWASP Password Storage Cheat Sheet: https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html

Spring Security's `Argon2PasswordEncoder` requires Bouncy Castle at runtime; the resolved current Identity dependency tree contains no Bouncy Castle provider. Add and review the maintained `org.bouncycastle:bcprov-jdk18on` dependency during IMPLEMENTATION-00 using the compatible supported version (do not rely on an unpinned transitive dependency). Spring Boot 4.2.0's published dependency BOM manages Spring Security 7.2.0; the exact BOM was read from Maven Central on 2026-12-10. The resolved project dependency tree itself is Boot 3.3.10/Security 6.3.8. No upgrade was performed.

Spring Security's `Argon2PasswordEncoder` requires Bouncy Castle at runtime; the resolved current Identity dependency tree contains no Bouncy Castle provider. Add and review the maintained `org.bouncycastle:bcprov-jdk18on` dependency during IMPLEMENTATION-00 using the compatible supported version (do not rely on an unpinned transitive dependency). Spring Boot 4.2.0's published dependency BOM manages Spring Security 7.2.0; the exact BOM was read from Maven Central on 2026-12-10. The resolved project dependency tree itself is Boot 3.3.10/Security 6.3.8. No upgrade was performed.
