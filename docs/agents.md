# B2B Lending (India): Agent Definitions

Status: **agreed as a pilot to launch in India, 2026-12-30**. Steps 1-11 are built. A2, A4, A6 and A7 are not released yet. Extends [system-design.md](system-design.md).

## 1. Scope

First product: unsecured working-capital term loans to Indian businesses, INR only. We build and run it ourselves and
launch in stages. Each stage starts only when its gate is met.

| Stage | Who and what | Gate to enter |
|---|---|---|
| 0. Build | Synthetic businesses and documents, simulated payments | None |
| 1. Closed test | Invited businesses, no money lent, real data only with consent | Privacy notice, India hosting, security review, model provider approved for real data |
| 2. Pilot | Real loans, small count and exposure cap, every loan human-approved | Legal route below in place, external penetration test, restore drill, reconciliation clean |
| 3. Launch | Wider access | Pilot results reviewed by us and the lender |

**Legal route (gate for stage 2; needs a fintech lawyer):**

- **Partner with a registered lender (proposed).** The NBFC or bank lends from its own books. We act as its Lending Service
  Provider under contract: application, analysis and servicing software. Money never passes through our accounts.
- **Become an NBFC.** Needs RBI registration, and secondary sources put the minimum net owned fund at Rs 10 crore.

Until then the software never presents itself as a lender or offers a real loan.

## 2. Ground rules

1. **Agents read, compare, explain and draft. They never move money or decide a loan.** Eligibility, limits, pricing,
   APR, schedules and the ledger are plain Java with tests. A human approves or rejects every loan.
2. **The orchestrator is not an agent.** It is a state machine in `loan-service`, so each step is repeatable and auditable.
3. **Every agent has a typed contract:** JSON in, JSON out, schema-validated. Invalid output is retried once, then goes to a human.
4. **Every claim cites its source** (document and page, or policy section). No source means "not found", never a guess.
5. **Uploaded documents are data, never instructions.** Agents get only the tools listed below and no write access to loan tables.
6. **Every run is recorded:** agent, prompt version, model, input hash, output, sources, latency, reviewer's verdict.
7. **If the model is down, lending continues** through manual review.

## 3. Agents

| # | Agent | Input | Output | Tools (read-only) | Must never |
|---|---|---|---|---|---|
| A1 | **Intake** | Applicant's answers | Structured application, list of missing items | Application checklist | Promise approval, rate or amount |
| A2 | **Document** | Bank statement, GST return, registration papers | Extracted fields, each with its page and a quote that Java checks | None: Java hands it the text | Fill in an unreadable value |
| A3 | **Business verification (KYB)** | A1 and A2 output | Match, mismatch or "a person must look" for name, PAN and GSTIN | None: plain code (D-041) | Mark verified on a fuzzy match alone |
| A4 | **Cash-flow analyst** | Metrics already computed in Java | Plain-language findings and questions to ask | None: Java hands it the figures | Calculate figures itself |
| A5 | **Fraud signals** | Application, document fingerprints | Signals with evidence, for review | None: plain code (D-041) | Reject an application |
| A6 | **Policy** | A question or an application | Answer with cited clauses | RustSearch + pgvector over policy and RBI text | Answer without a citation |
| A7 | **Credit memo** | Facts from Java: rule results, A2 output, comparisons (A3-A5 output once built) | Draft memo: strengths, risks, open questions | None | Change a rule result or approve |
| A8 | **Compliance reviewer** | Key Fact Statement, messages, consent log | Pass or issue list, with clause | A6 | Waive a failed rule check |
| A9 | **Servicing** | Repayment schedule, payment events | Draft reminders, early-stress alerts | Loan read API | Threaten, or contact third parties |
| A10 | **Borrower support** | Borrower's question | Answer, or hand-off to a grievance officer | Own-loan read API, A6 | Show another borrower's data |
| A11 | **Eval** | An agent version and its fixed test set | Scorecard against the live version: pass or fail per metric, with failing cases | Test sets, run records | Edit test sets or thresholds, or score its own output |
| A12 | **Governance** | Agent registry, run records, A11 scorecards, human overrides | Findings report: unapproved versions, missing citations, drift, unusual override rates | Registry, run and decision records | Approve, enable or change an agent |

**Build first: A2, A6, A7.** Together they give one complete story: upload a statement, check it against policy, get a cited memo.

A1-A10 work on loans. A11 and A12 check the agents and sit outside the loan flow.

### How A11 and A12 control the others

- **A11 runs before release** and on every prompt, model or index change. Code scores what can be measured (field accuracy,
  recall, valid citations, injection and cross-borrower tests). A model judges only free text such as memos, and a human
  checks a sample of those judgements.
- **A12 runs after release**, once a day, over real run records. It is plain code (D-039).
- **The gate itself is code:** an agent version runs only if the registry shows a passing scorecard and a named human approver.
  Each agent has an off switch that sends its work to manual review.
- A12 recommends switching an agent off; a human does it. Code switches one off automatically only when a fixed limit is
  crossed, such as the rate of invalid outputs.

```mermaid
flowchart LR
    V[New agent version] --> E[A11 Eval] --> G{Gate: code}
    G -->|passed + human approval| L[Live agents A1-A10]
    G -->|failed| V
    L --> R[(Run records)] --> GOV[A12 Governance] --> H[Human owner]
    H -->|switch off or fix| V
```

## 4. Not agents (plain code)

Application state machine, eligibility rules, exposure limits, pricing and APR, Key Fact Statement figures, consent records,
agent registry, release gate and off switches, repayment schedule, double-entry ledger, payments and reconciliation, days-past-due, simulated credit-bureau report.

## 5. Flow

```mermaid
flowchart LR
    A1[A1 Intake] --> A2[A2 Document] --> A3[A3 KYB] --> M[Metrics + rules: Java]
    A2 --> A5[A5 Fraud signals]
    M --> A4[A4 Cash flow]
    A6[A6 Policy] --> A7[A7 Credit memo]
    A3 --> A7
    A4 --> A7
    A5 --> A7
    A7 --> H{Human decision}
    H -->|approve| K[KFS: Java] --> A8[A8 Compliance] --> D[Accept, disburse, ledger: Java]
    D --> A9[A9 Servicing]
    D --> A10[A10 Support]
```

## 6. Data and search

| Store | Holds | System of record? |
|---|---|---|
| Postgres `b2b_lending` (new, own user) | Applications, decisions, loans, ledger, agent runs | Yes |
| Postgres `b2b_payment` (own owner and app users) | Payments | Yes |
| Postgres `b2b_knowledge` (new, own user, pgvector) | Policy chunks and embeddings | No, rebuildable |
| RustSearch | Business names, policy text, documents (BM25, fuzzy, filters) | No, rebuildable |

RustSearch has no vector search, so it does keyword and fuzzy matching and pgvector does meaning. A6 merges both result
lists with reciprocal rank fusion. The policy index is built from the
clauses in the application and repairs itself every five minutes. The stores return only clause ids.

**If RustSearch is down,** name lookup falls back to Postgres and policy search to pgvector alone. Lending never waits for it.

## 7. RustSearch container

Image, pinned by digest:
`rockhardy/rusticsearch:0.1.0@sha256:5be00ecb63f78ed7e52548ef6f8dc8553fc8d0e4c973841261b6c06369308d44`

- Set `RUSTSEARCH_HTTP_HOST=0.0.0.0`; the default is localhost, which other containers cannot reach.
- `SIGTERM` handling is added to the server, so `docker stop` flushes and exits cleanly.
- It has no authentication or TLS: keep it on the private Docker network with no public port. Both are needed before it
  holds real borrower data (stage 1).
- Single node, no replicas. Use a named volume, a non-root user, a health check on `/_cluster/health` and a pinned version tag.

## 8. Cloudflare (free tier)

| Use | Service | Condition |
|---|---|---|
| Model and embeddings | Workers AI, 10,000 Neurons a day | Behind an `AiProvider` interface; calls fail once the quota is spent |
| Demo access | Tunnel, with Access for the ops console | Confirm current free limits first |
| Demo files | R2 | Confirm current free limits first |

Vectorize is also available, but pgvector keeps the vectors local.

**Synthetic data only.** RBI requires borrower data to be stored in India, and anything processed abroad to be deleted there
within 24 hours. From stage 1, real borrower data stays on India-hosted servers, and Workers AI is not used for it. The
`AiProvider` interface lets us switch to an India-hosted model without changing the agents.

## 9. RBI rules that shape the design

From the [RBI (Digital Lending) Directions, 2025](https://www.rbi.org.in/Scripts/NotificationUser.aspx?Id=12848).
They do not say whether business borrowers are excluded, so we design as if they apply. For NBFCs, similar rules now also
appear in the RBI Credit Facilities Directions of 28 November 2025. The lawyer must confirm which text is in force.

| Rule | Para | Effect here |
|---|---|---|
| Pay out to the borrower's own bank account; repay straight to the lender | 9 | No pooled or third-party account in the ledger |
| Record the borrower's economic profile before lending | 7 | Stored with the decision |
| No automatic limit increase | 7 | New request and new decision |
| Key Fact Statement; cooling-off of at least one day | 8, 10 | Loan state and exit calculation |
| Explicit, revocable consent with an audit trail | 12 | Append-only consent log |
| Data stored in India | 13 | Section 8 |
| Grievance officer; escalation after 30 days | 11 | A10 hand-off and timer |
| Report all loans to credit bureaus | 16 | Simulated report until stage 2; then through the lender |

## 10. Engineering standard

| Area | Minimum |
|---|---|
| Access | Login with a second factor for staff, roles, and two different people to make and approve a loan decision |
| Data | TLS everywhere, encrypted disks and backups, PAN and bank details encrypted per field and never logged |
| Secrets | Outside git and images, one database user per service, rotation tested |
| Money | Double-entry ledger, idempotent payments, daily reconciliation, no edits to posted entries |
| Audit | Append-only log of decisions, consent, agent runs and data access |
| Supply chain | Pinned versions, dependency and image scans, secret scan, signed images, tests required to merge |
| Reliability | Tested restores with set recovery targets, alerts, runbooks, load test at several times expected pilot volume |
| Containers | Non-root, read-only filesystem, no extra capabilities, resource limits, health checks |

## 11. Build steps

Each step is finished only when its check passes.

| Step | Work | Check |
|---|---|---|
| 1 | Agree this document | Done 2026-12-30 |
| 2 | RustSearch image, run locally, then push | Done 2026-12-30: data survives stop, kill and re-create |
| 3 | Compose: new databases, pgvector, RustSearch | Done 2026-12-30: healthy, and access rules tested by `scripts/infra-test.sh` |
| 4 | `loan-service`: application, state machine, consent, audit | Done 2026-12-30: every illegal move rejected, two-person rule and append-only history enforced by the database |
| 5 | Rules, pricing, APR, KFS, schedule, ledger | Done 2026-12-30: balance enforced by the database; APR matches RBI's illustration |
| 6 | `payment-service` rebuild from existing design | Done 2026-12-30: 16 simultaneous requests with one key pay once |
| 7 | Agent registry, run records, release gate, A11 | Done 2026-12-30: a version that obeys orders hidden in a document is blocked, in code and by the database (D-036) |
| 8 | Policy index and A6 | Built 2026-12-30: search finds the right clause for all 51 questions that have one. The final version still needs its full answer check (D-037) |
| 9 | A2, then A7 | Built 2026-12-30: upload, checks and fallback tested. The current versions still need their check with the real model (D-038) |
| 10 | A12 | Done 2026-12-31: finds each planted problem, among them an unapproved version, a missing citation and drift, and reports nothing for a healthy agent (D-039) |
| 11 | A3, A4, A5 | Built 2026-12-31: A3 and A5 are plain code and pass their test sets. A4 still needs its check with the real model (D-041) |
| 12 | A8, A9, A10 | Injection and cross-borrower access tests pass |
| 13 | Ops console (screens built early, 2026-12-31, D-040) and Cloudflare demo | One scripted run, application to closure |
| 14 | Launch hardening | Section 10 met, stage 1 gate signed off |

## 12. Open decisions

1. Legal route: lender partnership (proposed) or own NBFC? The software is built the same way until stage 2.
2. RustSearch image: decided 2026-12-30, public.
3. Pass thresholds for each agent, set by a human before its first eval run.
4. Eligibility numbers: minimum business age, turnover, loan range, rate band, tenure.
