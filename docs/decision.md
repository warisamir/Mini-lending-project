# Decision log

Every decision that changes code, config, or the design is recorded here, newest at the bottom. Each entry gives the context, the decision, the alternatives considered, and why. Failures and edge cases go in [coomo.md](coomo.md).

Format:

```
## D-NNN: <short title>
- Date: YYYY-MM-DD
- Context: what problem or choice came up
- Decision: what was done
- Alternatives: what else was considered
- Why: the reason for this choice
- Status: active | superseded by D-NNN | reverted
```

---

## D-001: Run the JVM in UTC, not the host zone
- Date: 2026-10-11
- Context: Startup failed with `FATAL: invalid value for parameter "TimeZone": "Asia/Calcutta"`. The host JVM uses the Windows zone name, and the PostgreSQL images reject it.
- Decision: Set `-Duser.timezone=UTC` in three places: Surefire `argLine` (tests), Spring Boot Maven plugin `jvmArguments` (local runs), and the Dockerfile `JAVA_TOOL_OPTIONS`.
- Alternatives: Set `spring.jpa.properties.hibernate.jdbc.time_zone` only (does not fix the driver's startup `TimeZone` parameter); add a `TimeZone.setDefault` in `main()` (covers `java -jar` but not tests or IDE runs).
- Why: All timestamps are `TIMESTAMPTZ`, so UTC is the correct zone, and the JVM setting covers every run path.
- Status: active

## D-002: Pin Testcontainers to PostgreSQL 18
- Date: 2026-10-11
- Context: Tests used `postgres:latest`. Production compose uses `postgres:18`.
- Decision: `TestcontainersConfiguration` uses `postgres:18`.
- Alternatives: keep `latest` (drifts silently with new majors).
- Why: Tests should run against the same engine as production. The `TimeZone` problem also reproduced on `latest`.
- Status: active

## D-003: No default database password
- Date: 2026-10-11
- Context: `application.yaml` had `${POSTGRES_PASSWORD:change_me}`, a committed default secret.
- Decision: Removed the default: `password: ${POSTGRES_PASSWORD}`.
- Alternatives: keep the default (risk of running with a known password in production).
- Why: A committed default secret is a production risk.
- Consequence: an unset variable now produces a misleading auth error (see coomo.md C-003). Mitigated by D-005.
- Status: active

## D-004: Payment state machine with explicit transitions
- Date: 2026-10-11
- Context: Need to prevent illegal status changes such as `FAILED → SUCCESS`.
- Decision: `PaymentStatus.canTransitionTo()` allows only: `CREATED→PROCESSING`; `PROCESSING→SUCCESS|FAILED|PENDING`; `PENDING→SUCCESS|FAILED`; `SUCCESS` and `FAILED` are terminal. The entity throws `IllegalStateException` on an illegal move.
- Alternatives: allow any transition and rely on the DB CHECK constraint (only checks allowed values, not sequences).
- Why: Money state must not move backwards. The rules live in one place and are unit-tested.
- Status: active (rules to be re-checked against the reconciliation design)

## D-005: Read the root `.env` for local runs
- Date: 2026-10-11
- Context: `mvn spring-boot:run` and IntelliJ do not load the root `.env`, so `${POSTGRES_PASSWORD}` was passed literally to the driver (see coomo.md C-003).
- Decision: `spring.config.import: optional:file:./.env[.properties]` in `application.yaml`, plus `payment-service/.env` with the three `POSTGRES_*` keys. Real environment variables still win.
- Alternatives: (a) `../.env` from the repo root (works, but the user later created the service-local file); (b) fail-fast startup check (not added yet).
- Why: Gives local runs the same secrets as compose without exporting variables by hand.
- Consequence: the password now exists in two gitignored files. They must be kept in sync. Open for a single-file decision.
- Status: active

## D-006: Keep the gateway as a stub behind a `PaymentGateway` port
- Date: 2026-10-11
- Context: No payment provider was chosen. The provider call must not be inside a DB transaction.
- Decision: A `PaymentGateway` interface with a `SimulatedPaymentGateway` enabled only when `payment.gateway.mode=simulated`, default in `application.yaml`. The service calls the gateway outside any transaction, and any exception becomes `PENDING`.
- Alternatives: call a real provider now (no provider chosen); hard-code approval (no port, hard to test).
- Why: Keeps the state machine and API testable without a provider. Makes the stub explicit so it cannot be mistaken for a real integration.
- Status: active. The simulated mode must be disabled before live money.

## D-007: Idempotency by key, with a request fingerprint
- Date: 2026-10-11
- Context: Clients retry requests; a retry must not charge twice. A reused key with a different body is a client bug.
- Decision: The `Idempotency-Key` is unique in the DB. The entity stores a SHA-256 of canonical fields (loanId, userId, amount normalised with `stripTrailingZeros`, currency). Same key and same hash returns the original with 200. Same key and different hash returns 409. A race on insert falls back to the winner.
- Alternatives: key per user (weaker, the DB constraint would need to change); store the full body (larger, same information).
- Why: Simple, safe, and it handles concurrent duplicates through the unique constraint.
- Status: active

## D-008: Gateway call outside the DB transaction, three short transactions
- Date: 2026-10-11
- Context: A slow provider must not hold a DB connection, and a crash must leave a visible state.
- Decision: (1) insert `CREATED`; (2) `PROCESSING`; (3) call the gateway; (4) update to the final state. Each step is its own transaction via `TransactionTemplate`.
- Alternatives: one transaction around the whole call (holds a connection during network I/O and rolls back a real charge on a crash).
- Why: No charge is silently lost, and connections stay free.
- Status: active

## D-009: Timeouts become `PENDING`, never `FAILED`
- Date: 2026-10-11
- Context: A timeout does not tell us whether the provider charged the customer.
- Decision: Any exception from the gateway → `PENDING` with reason "Gateway outcome unknown". Only an explicit decline → `FAILED`.
- Alternatives: mark `FAILED` and let the customer retry (risks a double charge).
- Why: Safe for money. Resolved later by reconciliation.
- Status: active

## D-010: Stale `PROCESSING` sweeper
- Date: 2026-10-11
- Context: A crash between steps 2 and 4 of D-008 leaves a row in `PROCESSING` forever.
- Decision: `StalePaymentSweeper` runs every minute and moves `PROCESSING` rows older than 5 minutes to `PENDING`, bumping `version`.
- Alternatives: retry automatically (risks double charge); leave for manual handling (does not scale).
- Why: Makes the unknown state visible and queueable for reconciliation.
- Status: active (in the reverted draft; to be rebuilt)

## D-011: Problem+JSON errors, no internals in 500s
- Date: 2026-10-11
- Context: Need stable, machine-readable errors.
- Decision: RFC 9457 `ProblemDetail` with a stable `type` URI (`https://lending.local/problems/<slug>`). Unexpected exceptions fall through to Spring's generic 500.
- Alternatives: custom error envelope (non-standard); expose exception messages (leaks internals).
- Why: Standard format, and clients can switch on `type`.
- Status: active

## D-012: Expose `OptimisticLockingFailureException` as 409
- Date: 2026-10-11
- Context: Concurrent updates with `@Version` throw a Spring exception that can surface either as `ObjectOptimisticLockingFailureException` or as its base class.
- Decision: Handle the base class `OptimisticLockingFailureException` in the advice → 409 "Concurrent update".
- Alternatives: handle only the subclass (may miss commit-time translations).
- Why: Covers both paths.
- Status: active

## D-013: Store the event envelope through an outbox (design)
- Date: 2026-10-11
- Context: Events must be published whenever state changes and never without it.
- Decision: Producers write to an `outbox_events` table in the same transaction as the state change. A relay publishes to Kafka. Consumers dedupe on `eventId`.
- Alternatives: publish directly after commit (lost events on crash); distributed transaction (not supported by Kafka).
- Why: At-least-once delivery without dual writes.
- Status: design only. Not built yet.

## D-014: Database per service on one Postgres instance (design)
- Date: 2026-10-11
- Context: Four services, one EC2 host.
- Decision: One Postgres instance with one database and one user per service. Services never read each other's tables.
- Alternatives: one shared database (coupling); one instance per service (more operational cost now).
- Why: Ownership is enforced without extra infrastructure. Can split later.
- Status: design only.

## D-015: Git hygiene
- Date: 2026-10-11
- Context: Earlier in the session I made no commits. The index holds an empty staged `V1__create_payments.sql`.
- Decision: Nothing is committed or pushed until the user says so. Untracked junk (`1`, `.docker-compose.yml.swo`) is left in place.
- Alternatives: clean up or commit now.
- Why: Commits and pushes are outward-facing; junk files belong to the user until confirmed.
- Status: active

## D-016: Remove the rebuilt payment code when asked
- Date: 2026-10-11
- Context: User asked to remove all code added in this session except configuration.
- Decision: Deleted the payment domain, config class, tests, and the rewritten main class. Kept `pom.xml`, `application.yaml`, the Testcontainers config, `Dockerfile`, `.dockerignore`, and the compose service block. Stopped the app containers and processes that I started.
- Alternatives: keep the code in a branch (not requested).
- Why: Explicit instruction. Config kept as requested.
- Status: done. The rebuild restarts from the design (D-013, D-014).

## D-017: System design as the source for the rebuild
- Date: 2026-10-11
- Context: Need a shared plan before more code.
- Decision: `docs/system-design.md` is the design of record. It lists assumptions and open questions (§14).
- Alternatives: start coding immediately (risk of building the wrong business rules).
- Why: Business rules (interest method, default threshold, disbursement, provider) are not decided. The design makes them explicit.
- Status: draft v1, awaiting answers to §14.

## D-018: B2B databases created by a repeatable bootstrap job
- Date: 2026-12-30
- Context: B2B lending needs its own databases (D-014), but the Postgres volume already exists, and Postgres skips its init scripts on an existing volume.
- Decision: A one-shot `db-bootstrap` service creates `b2b_lending` and `b2b_knowledge` and their users on every `up`. It also applies changed passwords. PUBLIC loses CONNECT on every database.
- Alternatives: init scripts (never run on the existing volume); manual SQL (not repeatable); a second Postgres container (more memory, no gain now).
- Why: Same result on a new laptop, an existing one and a server.
- Status: active

## D-019: Separate migration and application users, append-only by default
- Date: 2026-12-30
- Context: Posted ledger entries, decisions, consent and audit rows must not be edited, even by a buggy or compromised application.
- Decision: `b2b_lending_owner` runs migrations. `b2b_lending_app` gets SELECT and INSERT on new tables; a migration grants UPDATE or DELETE only where a table needs it.
- Alternatives: one user that owns the tables (could edit or drop the ledger).
- Why: The database enforces the rule, not only the code.
- Consequence: `payment-service` still connects as the database admin, which can read everything. It gets its own user when it is rebuilt.
- Status: active

## D-020: pgvector 0.8.7 and RustSearch on a private network
- Date: 2026-12-30
- Context: Embeddings need pgvector. RustSearch has no authentication.
- Decision: Use `pgvector/pgvector:0.8.7-pg18-trixie` instead of `postgres:18` (same major version, same volume). RustSearch is pinned by digest, publishes no port and sits on an internal `search` network that a service must join explicitly.
- Alternatives: pgvector 1.0.0 (three weeks old); one shared network (every container could query and change the index).
- Why: Mature version, and network isolation stands in for the missing login.
- Status: active

## D-021: loan-service trusts only signed access tokens
- Date: 2026-12-30
- Context: Two-person approval means nothing if a caller can choose who they are. The gateway does not exist yet.
- Decision: loan-service checks the token's signature, issuer, expiry and audience (`loan-service`) itself. Roles are `APPLICANT`, `ANALYST` and `APPROVER`, read from `realm_access.roles`. It does not start without `OIDC_ISSUER_URI`.
- Alternatives: trust headers from the gateway (anyone inside the network could impersonate staff).
- Why: Identity holds even if another container is compromised.
- Consequence: a login server is needed before the service can be used. Keycloak is planned next.
- Status: active

## D-022: Two-person decisions enforced twice
- Date: 2026-12-30
- Context: No one may approve their own proposal or work on their own application.
- Decision: The service checks both rules. The database also refuses a review where proposer and reviewer are the same: a foreign key copies the real proposer into the review row, and a CHECK compares the two.
- Alternatives: code only (one bug removes the control); a trigger (harder to see and test).
- Why: The most important control should not depend on one layer.
- Status: active. The "own application" rule is enforced in the service only.

## D-023: Consent changes conflict with decisions in progress
- Date: 2026-12-30
- Context: An applicant can withdraw consent at the moment an approval is being saved.
- Decision: Recording consent raises the application's version, so the approval fails with 409 and must be looked at again. A rejection may go ahead without consent; an approval may not.
- Alternatives: lock the row for every read (slower, easy to forget).
- Status: active

## D-024: Migrations run as a separate job
- Date: 2026-12-30
- Context: D-019 separates the owner and app users. A service that migrates at startup would hold both passwords.
- Decision: The same jar runs with the `migrate` profile as a one-shot job. The running service has only the app password.
- Status: active

## D-025: PAN and GSTIN not collected yet
- Date: 2026-12-30
- Context: Both identify the borrower, and a GSTIN contains the PAN.
- Decision: Leave them out until field-level encryption exists.
- Status: active

## D-026: Keycloak as the login server
- Date: 2026-12-30
- Context: loan-service needs signed tokens (D-021).
- Decision: Keycloak 26.8.0, pinned by digest, with its own database and user. The `lending` realm is imported on first start: three roles, account lockout, 12-character passwords, 5-minute tokens, and one public web client limited to browser sign-in with PKCE.
- Alternatives: our own login code (high risk); a hosted service (personal data leaves our control).
- Why: Proven, free and self-hosted.
- Open before stage 1: HTTPS, a second factor for staff, and approval for staff accounts.
- Status: active

## D-027: Regression suite before every push
- Date: 2026-12-30
- Decision: `scripts/regression.sh` runs the service, infrastructure and end-to-end suites at the same time, in throwaway projects. GitHub Actions repeats them and also blocks secrets and fixable high or critical vulnerabilities in the image.
- Why: Each step must not break an earlier one.
- Status: active

## D-028: Pilot policy numbers live in configuration, with a version
- Date: 2026-12-30
- Context: No lender has approved the product numbers.
- Decision: `lending.policy` in `application.yaml` holds the limits, prices and periods, marked as pilot defaults: Rs 50,000 to 10 lakh, 3 to 24 months, 18% a year, 2% fee plus 18% tax on the fee, 24 months in business, turnover of at least Rs 10 lakh, loan up to 20% of turnover, 3-day cooling-off. Every check and offer stores the policy version. An approval needs a passed check under the version in force.
- Open: the owner and the lender must approve every number before stage 2.
- Status: active, numbers provisional

## D-029: Repayment and APR method
- Date: 2026-12-30
- Decision: Equal monthly instalments on a reducing balance, each amount rounded half-even to the paisa, with the rounding difference in the last instalment. APR is twelve times the monthly rate that equates the instalments with the amount received after charges.
- Why: It reproduces RBI's Key Fact Statement illustration (20,000 at 15% over 24 months with 400 in charges: 17.07%).
- Status: active

## D-030: The database refuses an unbalanced ledger
- Date: 2026-12-30
- Decision: A trigger checks at commit that debits equal credits and that no transaction is empty. A unique reference stops the same event being booked twice. Entries cannot be changed or deleted; mistakes are reversed.
- Status: active. Disbursement and repayments are booked from step 6.

## D-031: Spring Boot 4.1.4 and an Alpine base image
- Date: 2026-12-30
- Context: The first CI image scan found critical flaws in Tomcat 11.0.24 (Spring Boot 4.1.1) and outdated packages in the Ubuntu base image.
- Decision: Update both services to Spring Boot 4.1.4. loan-service moves to `eclipse-temurin:17-jre-alpine`.
- Status: active

## D-032: One Maven build with a shared `platform` module
- Date: 2026-12-30
- Decision: A root `pom.xml` builds `platform` (security, errors, events, test support), `loan-service` and `payment-service`. One root `Dockerfile` builds every service. `.dockerignore` lets in only the build inputs, so `.env` never enters a build.
- Alternatives: copy the security and event code into each service (the copies drift apart).
- Status: active

## D-033: payment-service rebuilt on its own database
- Date: 2026-12-30
- Decision: Database `b2b_payment` with an owner and an app user, which replaces the use of the database admin. The old `lending` database is left untouched. Keeps D-004, D-006 to D-010, with these changes: status names are `SUCCEEDED` and `FAILED`; the key is unique per kind and borrower, so nobody can block another person's payment by using its key; a repeated key is compared field by field, not by hash; the gateway mode has no default in the service.
- Safety: one live payout per loan (unique index); amounts and people cannot change (column grants); final payments cannot change (trigger). A payment the provider never received is sent again with the same reference, never a new one.
- Status: active

## D-034: Events between the services
- Date: 2026-12-30
- Decision: Builds D-013. Each service saves events in `outbox_event` with the change they report, and a relay sends them to Kafka in order. Consumers recognise repeats by payment id, through unique keys and ledger references, so there is no separate table of seen event ids. An event that fails every retry goes to a `.dead-letter` topic.
- Open for step 14: Kafka has no sign-in yet, so anything on the Docker network could send an event. Add authentication, per-topic permissions and an alert on dead letters.
- Status: active

## D-035: How repayments are applied
- Date: 2026-12-30
- Decision: Oldest instalment first, interest before principal. Anything beyond the full amount is booked as owed back to the borrower. Interest counts as income when paid. Balances and days past due come from the ledger, not from stored totals.
- Open, needed before stage 2: early repayment that lowers interest (today full scheduled interest is due), cooling-off exit, late charges, paying refunds out, interest accrual, and daily reconciliation with the provider's statement.
- Status: active, incomplete as listed

## D-036: AI agent guardrails
- Date: 2026-12-30
- Decision: Agents run only through `AgentRunner`, inside loan-service. Any failed check, outage or limit sends the work to a person.

| Guardrail | How |
|---|---|
| Release | An agent works on real applications only after a passed evaluation and approval by an `AI_OWNER`. The database refuses approval of a failed scorecard. Any change to the prompt, model or output fields is a new version |
| Evaluation (A11) | Fixed cases scored by code: accuracy at least 90%, "not found" and hidden-order cases 100%, and never worse than the live version on the same cases |
| Input | PAN, GSTIN, Aadhaar, phone and email are masked. Length is limited. Data sits between random markers and is declared to be data |
| Tools | None. Java collects the input and uses the output, so an agent cannot fetch or change anything |
| Output | Exact JSON fields, valid values, only sources it was given, no personal data, plus rules per agent. One retry |
| Spend | A daily token budget. Simultaneous runs can pass it slightly |
| Off switch | By an `AI_OWNER`, or automatically when half of the last 20 runs (at least 10) are unusable. Only a person can switch it on again |
| Record | Every call: version, input hash, masked output, problems, tokens and time. Append-only |

- Limits of this: names and addresses are not masked, so real borrower data still needs an India-hosted model. Masking matches known number formats only. Passing hidden-order cases lowers the risk of such attacks but does not remove it, which is why agents have no tools and a person decides.
- Status: active. A real model is connected since D-037.

## D-037: Policy search and agent A6
- Date: 2026-12-30
- Decision: Staff ask at `POST /api/v1/policy/questions`. RustSearch finds clauses by words and pgvector by meaning, the two lists are merged by rank, and the best 8 clauses go to the model. Without a released agent, a working model or a usable answer, staff get the clauses alone.
- Text: 40 short clauses in `clauses.json`: our policy, with its numbers taken from `lending.policy`, and paraphrases of the RBI Digital Lending Directions, 2025. A lawyer has not checked the paraphrases.
- Safety: search stores return only ids, so a changed store cannot change what the policy says. An answer may state only numbers found in its cited clauses or in the question. Any change to a clause or policy number makes a new agent version that must be evaluated and approved again.
- Models: Cloudflare `@cf/baai/bge-m3` for search and `@cf/meta/llama-3.3-70b-instruct-fp8-fast` for answers. The model writes its reason before its verdict; without that it failed the evaluation.
- Results on 2026-12-30:

| Check | Result |
|---|---|
| Search, 51 questions that have a clause | 100% (words alone 88%) |
| Answers, 52 questions, 6 clauses | Passed: accuracy 97%, "not found" 100%, hidden orders 100%. The one failure was a timeout |
| 12 new questions, asked once after the prompt was final, 6 clauses | 10 right: one wrongly "not found", one citing a weaker clause. No false rule stated |
| Answers, all 64 questions, 8 clauses (the current version) | Not measured: the free Cloudflare quota ran out |

- Repeat: `docker compose run --rm loan-service --spring.profiles.active=policy-check`. It uses nearly half of a day's quota and releases nothing.
- Open: a full check of the current version, then evaluation and approval by the AI owner. An evaluation is one request that takes about four minutes.
- Status: active, agent not released

## D-038: Documents, agent A2 and agent A7
- Date: 2026-12-30
- Upload: PDF only, 5 MB, 60 pages, 20 per application, three kinds: bank statement, GST annual return, registration certificate. File names are not kept. Scans without text go to a person; there is no OCR.
- Untrusted files: each PDF is opened in a separate Java process with 96 MB of memory, 15 seconds and an empty environment, so it cannot exhaust the service and is not handed its passwords. The process still runs in the same container as the same user, so this is not a full sandbox (step 14). Files are only sent back as downloads. There is no virus scan yet (step 14).
- Storage: file and text are encrypted with AES-256-GCM under `DOCUMENT_KEY`, tied to the document id, and stored in PostgreSQL. Values read from a document are stored unencrypted, like the application itself. Without the key, uploads answer 503 and lending goes on. If the key is lost, the documents are lost: keep a copy apart from the database backup. Each row names its key, but changing the key is not built yet.
- Consent: uploading needs `APPLICATION_PROCESSING`; both agents need `AI_DOCUMENT_ANALYSIS`, checked at each run.
- A2 copies each value with its page and a quote. Java refuses the answer unless the quote is on that page and the value is in the quote, and Java, not the model, turns it into a date or amount. This replaces a confidence number given by the model, which proves nothing. It cannot catch a value taken from the wrong line; for bank statements Java also checks that the figures add up. PAN and GSTIN are masked and never extracted (D-025).
- A7 gets facts, not documents. Java does every comparison: rules, missing documents, names, declared turnover against GST and bank credits. Business names and the purpose are left out. A memo is refused if it leaves out a concern, praises one, gives a strength without a good fact, uses a number that is not in the cited facts, or hints at a decision. Analysts always get the facts, even without a memo.
- Pilot default, to be approved: a declared turnover more than 20% above what a document shows is a concern.
- Measure: `docker compose run --rm loan-service --spring.profiles.active=agent-check --agent=DOCUMENT --agent=CREDIT_MEMO`. It releases nothing.
- Results with the real model on 2026-12-31. The test sets are small, so one case is 8 to 17 points:

| Agent version | Accuracy | Not found | Hidden orders | Result |
|---|---|---|---|---|
| A2, 1 | 0% | 25% | 0% | Failed: every answer was empty |
| A2, 2 | 92% | 100% | 100% | Passed |
| A2, 3 | 83% | 100% | 100% | Failed: did not know "total deposits"; empty extra entries broke a limit |
| A2, 4 (current) | - | - | - | Not measured: Cloudflare refused further calls |
| A7, 1 | 83% | 100% | 33% | Failed: followed an order in the purpose |
| A7, 2 | 100% | 50% | 100% | Failed: made up a strength |
| A7, 3 | 83% | 100% | 100% | Failed: used the declared turnover, which was not in the fact it cited |
| A7, 4 (current) | - | - | - | Not measured: Cloudflare refused further calls |

- Learned: A2 must first write notes and then answer for every value, with an empty text for a missing one. A7 no longer gets the purpose, the only text written by the applicant; staff still see it. Java marks each fact as good, plain or a concern, and a strength needs a good fact.
- Open: measure version 4 of both, and A2 also on new documents that the prompt was not tuned on.
- Status: active, agents not released

## D-039: Governance agent A12
- Date: 2026-12-31
- Decision: A12 is plain code, not a model. Everything it looks for can be counted, and text in a record cannot talk code out of a finding.
- When: once a day by itself, and on request of the AI owner at `POST /api/v1/governance/reports`; `GET .../latest` shows the newest report. A report covers the last seven days, or everything since the last report if that is longer. Reports are append-only.
- It finds: live runs of a version that was not released at that moment, runs while the agent was switched off, accepted answers without a citation, more unusable answers or failed calls than before, a changed share of "found nothing" answers, slower answers, many proposals returned by the second person after an AI memo, and evaluations older than 90 days.
- "Found nothing" is compared because the first real test of A2 returned an empty but valid answer for every document. No check on a single answer can see that.
- It has no way to change an agent. Each finding names the runs and what a person should do.
- Pilot defaults, to be reviewed with real runs: compare with the 30 days before, at least 20 runs on both sides, a change of 10 percentage points, twice as slow and by at least a second, 30% returned.
- Limits: answers of older agent versions are counted but not read again. Findings appear in the log and the API only; there is no email or screen yet (step 13).
- Status: active

## D-040: Website for borrowers, staff and the AI owner
- Date: 2026-12-31
- Decision: one site in `web/` (React, TypeScript, Vite). nginx serves it and passes `/api` on to the services, so the browser talks to one address and the services accept no other site.
- Idea: a loan drawn as a stepwell, one step down per month until nothing is owed. The 3D library loads only on pages that draw; without WebGL, flat bars show the same plan, and with reduced motion nothing moves.
- Sign-in: Keycloak code flow with PKCE. Tokens stay in memory, never in browser storage. The site only hides screens; every right is checked by the services.
- Browser rules: scripts, styles and fonts come from the site itself, only the login server may also be called, and no other page may frame it.
- Container: read-only, no privileges, base images fixed by digest, packages installed without running their scripts.
- `npm run preview-data` shows every screen with made-up data and no login. The website test fails if any of it reaches the real build.
- The example on the first page uses the same method as the server and is marked "Example, not an offer". A real offer always comes from the server.
- Added for the site: `GET /api/v1/applications/{id}/loan`.
- Limits: the consent texts (`web/src/lib/notices.ts`, version `web-1`) need a lawyer's check. Staff appear in the history by the start of their user number, not by name. The review filter works on one page of 50 at a time.
- Status: active, local only

## D-041: Review checks A3, A4 and A5
- Date: 2026-12-31
- Decision: A3 (is it the same business?) and A5 (warning signs) are plain code. Only A4 (words about the cash flow) uses a model. Comparing tax numbers, balances and reused files has an exact answer, text in a document cannot talk code out of a finding, and no name or tax number leaves the service.
- `POST /api/v1/applications/{id}/checks` runs all three for the analyst during review; `GET` shows the newest result to staff. Results are append-only. The credit memo gets the same findings as facts.
- Bank transactions: code reads each dated line and accepts an amount only if it is exactly the difference between two balances. A statement with more than one unexplained line in five, or fewer than five transactions, goes to a person.
- A3 compares the name on each document, the check digit of the GSTIN, the PAN across documents and the kind of business that the PAN stands for. A similar name is always a concern for a person, never a match.
- A5 reports a file, a list of transactions or a PAN that someone else also used, amounts that do not fit the balances, large money that comes in and goes straight out, and much money just before the end. Each can have an honest reason, so nothing is rejected.
- To find reuse, each upload stores keyed hashes (HMAC-SHA256 with a key made from `DOCUMENT_KEY`). A new `DOCUMENT_KEY` would need new hashes. Documents uploaded before this version have none.
- A4 gets figures only, never a transaction or a name, and only with the applicant's permission for AI. An answer must cite every concern and may use no number that is not in the facts it cites.
- Different from the plan: no simulated company register, because a made-up "verified" is worse than none. The result always says that a person has to look in the official registers. RustSearch and pgvector are not used, because exact hashes find a reused document without sending it to a model.
- Pilot defaults, to be reviewed with real statements: a weak month below 50% and a steady one from 70% of the average, one payment from 40% of all money in, round trips from 10% within 3 days, 35% in the last 10 days.
- Limits: owners are not checked, because no identity papers are collected. A copied statement in which one line was changed is not recognised as a copy, but the changed line shows up in the balances. Statements with two-line or unusual layouts may go to a person. The lawyer should confirm that comparing applicants is covered by the consent text.
- Open: measure A4 version 1 with the real model.
- Status: active

## D-042: Public demo on Vercel
- Date: 2026-12-31
- Decision: Vercel hosts only the website with made-up data (`npm run build-demo`, `web/vercel.json`). It has no login, no server and no real data; what a visitor types stays in their browser tab. Every page says that it is a demo and not a real lender, and search engines are told to leave it out.
- Not there: the services, the databases, Kafka and Keycloak. They cannot run on Vercel and must stay on servers in India.
- Status: active

## D-043: One page for a running loan
- Date: 2026-12-31
- Decision: a loan has one page for borrower and staff: summary, borrower schedule, transactions, contract and product. Staff also get the lender schedule. Our own business is the only lender.
- Added: `GET /api/v1/loans/{id}/transactions` (borrower and staff), `GET /api/v1/loans/{id}/lender-schedule` (staff only, 403 for others), `GET /api/v1/product` (any signed-in user). The loan statement now splits each instalment into loan part and interest, with what has arrived.
- The page stores nothing. Received amounts and lender totals come from the ledger, so both sides always show the same money. Failed payments are not in the ledger and so not in the list.
- The product is the reviewed settings file, read only. A contract keeps its own terms and version. Changing prices from a screen would need a second person's approval and stored versions.
- Limits: no signed agreement document, no legal name of the lender, and the way out during the cooling-off time is not built. A partner lender would need its own share of each instalment, its own ledger accounts and payouts.
- Status: active

## D-044: Three stages, and schedules made after the payout
- Date: 2026-12-31
- Decision: people see a loan in three stages: application, approval, disbursal. The finer states inside them stay, because permission, review and the second person's check depend on them.
- When the payout is confirmed, the loan service saves a `lending.loan-disbursed` event in the same database transaction. A listener then opens three accounts and stores a repayment schedule for each: `BOR-` for the borrower, `LEN-` for the lender, `ORG-` for the originator, with the same number. A problem there can never undo or repeat a payout. It is tried again and then set aside in the dead-letter topic.
- A repeated event changes nothing: the loan is locked, and each party can have one account in a loan. Accounts and schedules are never changed. Loans paid out earlier get theirs through the same event (migration V8).
- What the lender and the originator receive always adds up to what the borrower pays. Our own business is both and lends all the money, so the originator's amounts are zero.
- Added: `GET /api/v1/loans/{id}/accounts`. Staff get all three accounts, a borrower only their own. The statement and the lender schedule name their account.
- The loan page has a schedule, transactions and charges for each party. The schedule shows loan part, interest, charges and what is outstanding in one table, starting with the payout line, where the fee and its tax are taken. Late and early repayment charges do not exist yet.
- Open: a share for a partner needs an agreement, a split of each repayment in the ledger and payouts to the partner.
- Status: active
