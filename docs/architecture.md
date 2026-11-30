# InternRadar v2 architecture

This is the canonical architecture for the greenfield build in `v2/`. The [Phase A checkpoint](phase-a.md) and [former proposal](archive/architecture-2026-11-24.md) describe the separate legacy app. No data migration or production cutover is implied.

## Service boundaries

| Component | Responsibility | Deployment |
|---|---|---|
| Frontend | Onboarding, recommendations, saved jobs and outreach UI. Calls one same-origin API. | React + TypeScript + Vite, served by Spring Boot |
| Core | Google OIDC, sessions, profiles, saves and API authorization. | Spring Boot web app |
| Recommendation | Select and rank shared jobs against each student's interests; explain matches. | Web module |
| Research | Scheduled public source discovery, job normalization and deduplication, company and funding evidence. | Separate Spring Boot worker |
| Applying | Student-reviewed application and outreach drafts. No automatic submission or sending. | Future web module |
| Email | Optional inbox processing and, later, explicitly approved sends. Private leads never become public listings. | Future isolated worker |

## Data and work flow

```text
Browser ── HTTPS / Coder proxy ──► Web (React + Spring Boot)
                                      │ synchronous reads and writes
                                      ▼
                                  PostgreSQL ◄── Research writes public results
                               shared / private / jobs         ▲
                                      │ outbox                 │
                                      ▼                        │
                                   Kafka ─────────────────────┘
                               background dispatch           Public ATS / funding
```

PostgreSQL is the source of truth; Kafka transports asynchronous work. Signing in, editing interests, ranking a shortlist and saving jobs do not trigger a source search. The research worker creates one PostgreSQL task and outbox entry per source/window, publishes to Kafka before marking the outbox row delivered, then acknowledges consumption only after a durable result or retry. Retries are bounded; terminal failures go to a dead-letter topic. Duplicate delivery is expected and must not create duplicate listings. Funding announcements are evidence to investigate, not proof of hiring or a trigger to send email.

## Current implementation

- Scaffold: Maven reactor (Java 25, Spring Boot), React shell, PostgreSQL/Flyway schema and role bootstrap, and Kafka topic registration. The React shell deliberately does not show fictional feeds or offer an authentication bypass.
- Research import code: a configured Stripe Greenhouse board, half-hour tasks, a PostgreSQL outbox, and a Kafka consumer with task leases, bounded source retries, a dead-letter topic, and idempotent listing writes. Local Compose verification passed: the worker imported the live Stripe board through Kafka into PostgreSQL, then committed a replay of the completed task without changing listings or sightings. A separate fixture-driven integration test uses real Kafka and PostgreSQL to verify recovery after an interrupted source fetch, duplicate replay, and one dead letter after four HTTP 503 responses without changing the catalogue. It interrupts the consumer thread rather than killing a container.

- Student experience: Google OIDC sign-in, onboarding with editable preferences, a ranked "For you" feed with match reasons, and private saved jobs. Ranking is a synchronous read of the shared catalogue (role match, internship signal, freshness) and never enqueues research. Preferred locations are a hard filter: a personalized feed shows only listings in those places (aliases such as Bangalore/Bengaluru match), plus remote listings when the student includes remote work. A remote listing counts only if it is open to India, APAC, Asia, or worldwide; an unstated region and "US-Remote" are not positive India-compatibility evidence. Eligibility is shown as not specified because listings have no structured eligibility yet. The research worker polls 13 public Greenhouse boards; the first local import completed all 13 (2,845 active listings, 52 with an internship title). The frontend uses shadcn/ui on Tailwind CSS v4 (Base UI primitives, Lucide icons, Sonner toasts).

## Frontend design system

- **Identity:** dark-first editorial UI. Black background (`#000000`), layered near-black surfaces, white text, and deep cobalt (`#2C3480`) as the signature accent for active navigation, primary actions, selected controls, focus, and key metrics. Cobalt text on black uses a lighter tint for contrast. Light and System themes remain available.
- **Type:** Instrument Serif for display headings only (welcome line, page titles, section heads, landing); Geist for all functional UI, with tabular numerals for metrics.
- **Layout:** hash routes (`#/discover`, `#/browse`, `#/saved`, `#/deadlines`, `#/funding`, `#/sources`, `#/profile`) so the Spring server serves only `/`. The sidebar groups them as Discover (Discover, Browse all); My workspace (Saved, Deadlines); Intelligence (Funding Radar, Sources); Account (Profile). Desktop uses a sticky left navigation, a central discovery feed, and a right intelligence rail (profile completeness, career focus, upcoming deadlines, eligibility breakdown, funding radar, feed composition, recently discovered). Below 1280px the rail moves under the feed as collapsible sections; below 1024px navigation moves into a drawer.
- **Data honesty:** every number comes from the API (catalogue size, matches, internships in matches, saves, a computed relevance score). Eligibility is shown as "insufficient information" because sources do not publish it. Hide/read state, applications, notes, academic details, skills, stipends, logos, and job descriptions are not available in v2 yet, so the UI omits them rather than showing placeholders.

## Sources, deadlines, and funding radar

- **Job sources:** the worker reads company boards only through documented public posting APIs: 13 Greenhouse, 13 Ashby, and 5 Lever boards (plus boards discovered by the funding radar). Each adapter validates the whole snapshot; a failed or malformed fetch never closes listings. A listing seen on several sources stays one listing, and its source kinds are shown as provenance.
- **Platform registry:** `catalogue.platforms` records every evaluated platform with its integration method and status. Greenhouse, Lever, Ashby, and four funding RSS feeds are active. SmartRecruiters and Workable have public posting endpoints and are planned pending a verified company list. LinkedIn, Naukri, Indeed, Glassdoor, Internshala, Wellfound, YC Work at a Startup and the other job platforms have no official public listings API for this use, so they are listed as not integrated with the reason. Workday has no public API.
- **Source health:** the Sources page reads the `catalogue.source_status` view, built from each source's latest scheduled task: healthy, degraded (stale or retrying), failing, pending, or disabled. It never reports health from mere existence and exposes no private data.
- **Deadlines:** `closes_at` is written only from a published deadline (currently Greenhouse `application_deadline`); it is never inferred from posting age. In practice the current boards rarely publish one, so the Deadlines page shows the few real deadlines plus a count of matches and saved listings without one. Groups use the Asia/Kolkata calendar.
- **Funding radar:** four public startup-news RSS feeds (Entrackr, Inc42, YourStory funding, Indian Startup News) are parsed every 6 hours with rule-based headline parsing that rejects rumours, fund closes, stake sales, IPOs, and results. Repeated article URLs are ignored; separate reports merge only when one dated candidate for that normalized company within 21 days has a matching amount and no known round or investor conflict. Existing events are not rewritten. INR amounts carry an approximate USD conversion. A separate verification task checks whether a funded company has a Greenhouse, Lever, or Ashby board that names the company and lists a role open to India; verified boards become sources. Hiring status is derived only from that data: funded → careers board verified → verified open roles → verified internships. Funding is never presented as proof of hiring.

See the [source evidence audit](source-evidence-v2.md) for the checked access methods, employer coverage probes, and permission gaps. No additional ATS adapter is enabled by that audit.

Discover shows at most 50 recommendations after ranking a 5,000-listing shortlist. Browse searches the stored catalogue server-side; Saved is owner-scoped and paginated. Deadlines checks a broader bounded match set plus saved listings, so its totals are not directly comparable with Discover. New source checks record actual attempt and completion times separately from scheduled windows; historical completion times are unknown. Job details link to the original publicly observed postings and show source IDs and last observation times. They do not assert eligibility or guarantee the listing is still accepting applications.

## Build phases and acceptance gates

| Phase | Remaining work | Done when |
|---|---|---|
| 1. Research and Kafka | Complete: Java 25 tests, live import/replay, and a fixture-driven recovery and dead-letter test passed locally. | A public import reaches PostgreSQL; replay does not change the catalogue; repeated HTTP failures leave existing jobs unchanged; an interrupted claim recovers through its lease. |
| 2. Student experience | Sign-in, onboarding, recommendations, saves, and the redesign are verified in the browser. Added: profile autocomplete, Deadlines, Sources, Lever and Ashby boards. | Two accounts rank the same catalogue differently and cannot read or change one another's saved jobs. Opening a feed does not enqueue research. |
| 3. Funding and outreach | Funding radar ingestion, careers-board verification, and the Funding Radar page are implemented. Next: reviewed outreach drafts. | A verified round surfaces as a company lead, not proof of hiring. Students can edit drafts and send them from their own email client. |
| 4. Inbox and applications | Add opt-in private mailbox processing, application tracking, and disconnect/deletion flows. | Placement leads and updates are visible only to their owner. Uncertain matches require review. No automatic submission or outbound mail. |
| 5. Release verification | Browser journeys, account isolation, queue and API load, restart recovery, and backup restore. | End-to-end checks pass without depending on Coder. Only then select and verify the Coder deployment separately. |

## Local Google sign-in

Reuse your existing development OAuth client if its type is **Web application** and it is used for sign-in. In Google Auth Platform → **Clients**, add `http://localhost:8080/login/oauth2/code/google` under **Authorized redirect URIs**. Keep the legacy callback if you still use the old app. If you set `WEB_PORT` to another port, use that same port in the redirect URI. If the consent screen is in Testing, keep both Google accounts in the test-user list for that project. A desktop Gmail OAuth client is not interchangeable with the Web client.

Set `INTERNRADAR_GOOGLE_CLIENT_ID` and `INTERNRADAR_GOOGLE_CLIENT_SECRET` in your ignored `v2/.env`. Use `http://localhost:8080/` in the browser, not the IP address. Without credentials, Google sign-in is unavailable and private endpoints stay protected. The app requests only `openid email profile`; it does not get Gmail access. Local sessions are server-side and end when the web process restarts; profiles persist in PostgreSQL.

To smoke-test with your two Google accounts, sign in with the first and save preferences. In another browser profile, sign in with the second account and confirm onboarding starts fresh. Skip or save different preferences, then return to the first browser and confirm its preferences are unchanged. Sign out and confirm private endpoints require sign-in again.

## Local startup and Coder

For backend verification outside Docker, point `JAVA_HOME` at a Java 25 JDK and put `$JAVA_HOME/bin` first on `PATH`. Confirm `java -version`, then run `./mvnw -B verify` from `v2/backend/`. The Java 25 verification passed locally (29 Greenhouse adapter tests); this does not replace the live Kafka replay check below.

From `v2/`, copy `.env.example` to `.env`, set a distinct random password for each role, then run `docker compose up --build -d`. Open `http://127.0.0.1:8080/` (or the configured `WEB_PORT`). Check `docker compose ps -a` and `/actuator/health`. The one-shot Flyway container should exit successfully; the PostgreSQL role bootstrap runs only on a fresh volume. Changing `.env` after initialization does not rotate database passwords. Kafka and PostgreSQL ports are not published. The pinned Flyway image runs as AMD64 and requires emulation on ARM hosts.

For the Phase 1 import/replay check, use a fresh disposable Compose project: from `v2/`, run `docker compose -p internradar-v2-smoke up --build -d` (set a free `WEB_PORT` in `.env` if needed), then `bash scripts/smoke-research.sh --local-smoke`. The check waits for a real Stripe import, republishes its completed Kafka task, waits for the consumer group to commit the replay, and checks that its source sightings and listings are unchanged. Run away from the half-hour scheduling boundary to avoid a new poll during the comparison. When done, stop the disposable project with `docker compose -p internradar-v2-smoke down`.

For the recovery and dead-letter integration test, run `bash v2/scripts/test-research-recovery.sh` from the repository root with Java 25 selected. It starts a fresh test-only Compose project with temporary storage and loopback listeners, runs the test against real PostgreSQL and Kafka with a simulated upstream response, and stops the project on exit. If port 29092 is occupied, set `RESEARCH_TEST_KAFKA_PORT` to a free port. Ordinary Maven verification skips this integration test unless its test endpoints and credentials are supplied.

For Coder, use the same Compose stack only after confirming the workspace and Docker access. Route the Coder app to the web port from the workspace, keep the broker and DB private, and verify HTTPS and OAuth callback registration before enabling real login. Named volumes provide persistence on one workspace host, not high availability; verify the volume backing and test backups outside the workspace before a pilot.
