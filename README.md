# My Site

_Personal portfolio site (Angular + Spring Boot), doubling as a practice ground for multi-agent development workflows._

## Status

**Phases 0-4 complete.** Spec and OpenAPI contract; backend foundation; core domain features (project CRUD, tags, contact form, JWT auth, password reset); frontend foundation (Angular app, routing, generated API client, auth, admin CRUD pages); and a Playwright end-to-end suite covering five critical journeys.

**Phase 6 (content & polish) is in progress** - a performance pass, a project date period, the content-rendering work real portfolio copy depends on, and a substantial hardening pass across both forms have landed. Two defects found by using the deployed site were fixed on 2026-09-04: a spent password-reset link rendered a working form and then silently swallowed the refusal (#185, #187). September added the things a reader actually sees: project descriptions are Markdown with a live admin preview (#206), the card thumbnails and detail-page gallery were resized after measuring that every image on the site painted at under a fifth of its natural size (#205, #211), and there is an editable About page (#213), which is now the site's landing page at `/`, with the project list at `/projects`. Three fixes merged to `dev` on 2026-09-30 were released on 2026-10-03. An admin session that runs out no longer breaks public pages: it used to log the visitor out and send them to the login page from a page that needs no login. A lapsed session also no longer gets into the admin editors (#151). The reset page no longer raises a red error toast beside its own calmer notice (#191). A property test that timed out under load now runs in milliseconds (#209). A separate CI-only flake (#203) has not recurred since a precondition fix on 2026-09-06 (#204). It was closed after 41 green runs, though its cause was never confirmed. The owner approved the five projects' copy on 2026-08-17, confirmed it as published on 2026-10-14 (#49), and that day settled what else was waiting on decisions. To build next: per-image alt text (#97). Released on 2026-11-04: a featured flag that pins the owner's chosen projects to the top of the public list, with the rest ordered by period, ongoing work first and undated projects last (#88), and a GitHub link on the contact page, which does not depend on the contact endpoint (#118). An email on the contact page waits until the owner has a domain. The Markdown XSS boundary, guarded by comments alone until now, has lint rules that fail CI on the calls that would open it, in code and in templates. They were released on 2026-10-03 (#210).

**Phase 7a (GitHub webhook auto-sync) is complete** - a `githubsync` package that verifies GitHub's signature against the raw request bytes, records deliveries idempotently, syncs only the fields GitHub is authoritative for, and creates unpublished drafts for repositories it has not seen. It is feature-flagged off and not yet pointed at a live endpoint. That used to wait on Phase 5. Phase 5 is complete, so turning it on is now the owner's decision. The gap it left is closed: a draft the sync creates can be saved from the edit form, because a tag is now required to publish, not to save (#148), and an admin save no longer writes stale values over a concurrent sync's (#304).

**Phase 7c (custom analytics) is complete, behind a flag** - the site counts its own page views and project link clicks, with no cookies and no third-party service. A visitor is counted once per page and day under a salt held only in memory, Do Not Track and Global Privacy Control are honoured, and a privacy page says so. The admin has a dashboard of the counts. Nothing is counted until `ANALYTICS_ENABLED` is set on the server. It was released on 2026-11-04, and the owner switched it on in production on 2026-11-05. Phases 7b and 7d remain, in an order not yet decided.

**Phase 7e (review inbox) is built, behind a flag** - a content change can arrive as a proposal, sent with a key that can do nothing else, and nothing on the site changes until the admin approves it. The admin sees each one beside the current text, can edit it, and approves or rejects it. It is off until `PROPOSALS_ENABLED` is set on the server. It is the first of three pieces the owner chose on 2026-12-22. The other two follow.

**Phase 7f (curator) is built, behind a flag** - when the README of a synced public repository changes, Claude reads it beside the site's current text and drafts a proposal for the inbox. It cannot change the site. Off by default, and it needs an Anthropic API key.

**Phase 7g (guest helper) is built, behind a flag** - a visitor can ask a question on the About page, and Claude answers from the published content alone. Nothing asked or answered is stored, and there is a daily limit. Off by default, and it uses the same API key. It is the last of the three pieces.

**Phase 8 (polishing and cleaning) has started** with the visual design the site never had (#152) - a token layer where every colour that needs a different value on each ground gets one, with its measured contrast ratio recorded beside it, a real type scale, self-hosted faces rather than the Google Fonts CDN, and a card grid that generates per-project artwork where no image exists. Three small fixes from using the site on a phone were released on 2026-10-03. The header no longer pushes a narrow phone's page wider than the screen (#228). The About editor's Save button is no longer the one grey primary action on the site (#222). The nav now tells screen readers which page is current (#225). A Content-Security-Policy for the site and the API went out in the same release (#122). What remains of the security hardening deferred from Phases 1-3 is the JavaScript-readable admin JWT (#123), which the policy narrows but does not close. The owner chose to move it into an `HttpOnly` cookie, which waits until the site and the API share a domain: across today's two sites the cookie would be third-party, and Safari and Brave block those. The visual work also turned up two design questions, and the owner answered both on 2026-10-14. A dead image on the detail page keeps its muted box with alt text (#160). The two weak contrast pairings over a card, which nothing paints today, are accepted (#165). Five smaller fixes went out in the same release: the error toast's phone-width gutter and its repeats (#236), a second toast when two requests fail on an expired session (#237), a stale token blocking login (#246), the security headers missing from requests the API's firewall refuses (#243), and a 500 instead of a 400 for a header value the firewall refuses (#252). The frontend's `npm audit` reached 0 on 2026-10-01 (#235). Two advisories published later that day, both in build tooling, turned it red again. Overrides for both brought it back to 0 on 2026-10-02 (#244), and both fixes were released on 2026-10-03. Five more advisories, all in developer tooling, were reviewed into GitHub's database between 2026-10-02 and 2026-10-06. Audit has been at 0 on `dev` again since 2026-10-08 (#265, #267), and both were released on 2026-10-09. `@angular/build` now pins the piscina fix itself, so that override is retired. Released on 2026-10-09: the API knows it is served over HTTPS, so it sends HSTS and builds `https://` URLs (#260, #256), which started a year-long HSTS commitment, and the contract describes the bearer-token 401 as the empty challenge it is (#255). Angular moved from 21.2.24 to 21.2.25, a router-hardening patch that came with #267's tooling fix. The backend moved to Spring Boot 4.1.1, with Tomcat and Jackson overridden past it, clearing 16 advisories that had accumulated against production's libraries, none of them reachable here (#272). Nothing alerted on such advisories, on either half, until a weekly audit arrived (#273). The owner chose Dependabot alerts, a repository setting that is theirs to switch on, plus that audit, which runs from `dev`, the default branch, since #295: every Monday it checks all three dependency trees and keeps one issue up to date. Released on 2026-11-05: the site's text covers 70% of the screen, reversing an earlier 528px cap (#333). Released on 2026-11-04: `index.html` no longer carries a static `og:url`. Facebook and LinkedIn would take that tag as every shared project link's identity, making each one the same object as the home page (#251). The Playwright suite now runs in CI on pull requests that can affect it (#250). Before that no CI job ran it, and a stale locator went unnoticed on `dev` for four weeks (#268). Also released on 2026-11-04: the contact form's rate limit moved into memory, so a sender's address is no longer stored with the message (#309), and the rate limits and the visitor count take an IPv6 client's whole /64 as one client (#314). A release on 2026-11-06 dropped the emptied column (#318). Released on 2026-11-27: a link to the contact messages from the admin's project list, and a messages list that fits a phone (#338, #339). Merged into `main` on 2026-12-08 but not yet live, because the frontend's deploy was refused the Netlify token: a heading word too long for a phone's line breaks instead of widening the page (#342). On `dev`, not yet released: the admin forms and the analytics page fit a phone (#345, #349); a lockfile-only audit fix in development tooling clears a critical advisory, while `tar`'s high ones wait on the owner (#344); and the backend is on Spring Boot 4.1.3, which needs no version overrides (#352).

**Phase 5 (deployment) is complete**, except a Dockerfile deferred on purpose (#41): the site is live and deploys itself. Both deploy pipelines ran green and had their rollback proven on 2026-09-24. They have shipped ten releases since (#218, #220, #226, #229, #258, #277, #332, #335, #337, #343), and any merge to `main` now deploys. `https://tarka1939.bieda.it/actuator/health` answers from the public internet, with Flyway's migrations applied against Postgres on a self-managed VPS, and the Netlify site serves the promoted frontend against it. The host is a NAT'd LXC container whose ports 80 and 443 belong to the provider, so TLS is terminated upstream rather than by us - the reasoning, and the Caddy/Let's-Encrypt plan it replaced, are an ADR in `docs/DECISIONS.md`. CORS (#44) and forwarded-header handling (#168) are verified against the live host: a preflight from the Netlify origin is answered, an unlisted origin is refused with 403, and the login limiter returns 429 on the sixth attempt.

**The automated half exists and has run.** CI runs both suites, the API-client staleness check and, since #245, the frontend lint on every pull request (#193), and was proven to go red on a deliberately broken test and green on the revert. Both deploy workflows are written (#196): the backend jar ships over a restricted SSH key that can run exactly one script, with a host-key pin and a rollback that keeps the failed build; the frontend build asserts the SPA fallback survived before publishing. Structured logging is in and off by default (#48), and `docker compose up` provides the local database (#42). The owner-side setup in `docs/DEPLOY_PIPELINE_SETUP.md` is done, and on 2026-09-24 both workflows were dispatched green against `main` and the backend rollback was proven against a deliberately broken build. The first promotion through the pipelines followed the same evening (#218): 87 commits (52 excluding merges), one migration, backend healthy 39s after the swap, no rollback - sequencing in `docs/CI_PLAN.md` §8.

`PROJECT_TODO.md` carries the authoritative per-phase status; this section summarises it and can lag.

## Overview

- **What it is:** A personal portfolio site (Angular + Spring Boot) hosting a project portfolio, doubling as a deliberate practice ground for multi-agent development workflows (spec-first, parallel agents, documented review).
- **Who it's for:** Visitors browsing the portfolio and submitting contact messages; a single site-owner admin managing project content.
- **Live URLs:** frontend `https://krzysztof-tarka.netlify.app`, backend `https://tarka1939.bieda.it`. Both serve `main`, which is promoted from `dev` by pull request and deployed on merge. Five portfolio projects are published (checked 2026-09-24).

## How this is built

The second goal of this project, stated in `SPEC.md`, is to be a practice ground for multi-agent development. That's the part worth reading - the site itself is a portfolio site.

**Contract first, and it means something here.** `docs/openapi.yaml` is written and validated *before* implementation. When the `Project` model gained a date period, the contract, data model and ADR landed as one commit; only then was the backend built against it, and only after the backend passed its gates was the frontend dispatched. Neither implementation session was shown the other's code - the backend agent was told to stop and report if it thought the contract was wrong rather than quietly diverging, and it confirmed the contract was implementable as written. Both halves matched on the first attempt with no integration round.

Worth being precise about what that does and doesn't demonstrate: the two sessions ran sequentially in the *same* worktree, so the separation was a prompt-level instruction, not a filesystem boundary - and `docs/AGENT_WORKFLOW.md` is explicit that those are not the same thing. The frontend's client is also *generated* from the contract, so its agreement is partly mechanical rather than independent. The genuinely isolated exercise has since run, in Phase 7a: an agent forbidden from reading `/backend` found that the admin list called the *public* endpoint, which filters to published projects, while the edit form called one that 404s for drafts - so the feature could not have worked. See `AGENT_LOG.md`, 2026-08-21.

**`dev` integrates, `main` ships.** Feature branches are cut from `dev` and merge back into it; only a promotion PR merges `dev` into `main`, which is what Netlify and the VPS deploy. `dev` is also GitHub's *default* branch, and that part is forced rather than chosen: GitHub links and closes a PR's issues only when the PR's base is the default branch, so leaving `main` as the default would silently void every feature PR's `Closes #N` - exactly what a stale `master` default already did to four PRs earlier in this project. See `docs/DECISIONS.md`, 2026-08-27.

**One task, one worktree, one branch, one session.** Concurrent sessions never share a working directory - each gets its own `git worktree`, which is what makes simultaneous commits safe. Two `PreToolUse` hooks cover the mechanically checkable parts: force-pushes, hard resets and direct checkouts of `main`/`master`/`dev` are denied unconditionally from the `Bash` and `PowerShell` tools, and `Edit`/`Write` calls outside a session's assigned worktree are denied when that session opts in by exporting `CLAUDE_WORKTREE_ROOT`. The second is opt-in by design, so it doesn't restrict ordinary single-session work - which means it's a guard rail, not a guarantee.

That last paragraph was **false from 2026-08-07 to 2026-08-27** - the hooks were added in commit `7bd9b86` partway through Phase 4 and were inert from that moment until Phase 8, which is worth stating rather than quietly fixing. (An earlier draft of this correction said "the first eight phases"; the hooks did not exist for Phases 1-3, and overclaiming inside a correction is the same fault being corrected.) Both hooks parsed their input with `jq`, which is not installed on the machine this repo is developed on - so both fell through to "allow" for every command they were written to deny, while this file called them unconditional. They were rewritten on 2026-08-27 to parse with Python, to deny rather than permit when they cannot read their input, and to compare real filesystem paths instead of string prefixes. Neither had a test, and nothing had ever tried a command they were supposed to block. `docs/AGENT_WORKFLOW.md` carries the full account; the transferable part is that a guard which fails open is worse than no guard, because the documentation describing it becomes the thing people trust.

It was **incomplete until 2026-10-13**, too. "Unconditionally" held only for the `Bash` tool. The `PowerShell` tool, the primary shell in the Windows desktop app, never reached the hook, so the same commands typed there ran (#283). It was found because the guard was then refusing every Bash call, failing closed as designed, after Windows' Store aliases for `python` and `python3` came back ahead of the real interpreter (#282). PR #284 fixed both.

**Three roles.** A coordinator session plans and dispatches but doesn't implement; a fresh session per task writes the code; and since 2026-08-02, **every PR is reviewed by a separate session with no shared context** - only the diff and the standing docs. Reviewers are given the PR pointer and told nothing about why an approach was taken.

**Nothing merges on a report.** Every gate is re-run by the coordinator before review is requested, and the review layer has no "unavailable" fallback. That last rule exists because a merge gate phrased as "every *available* check passed" fails open when nothing runs.

### What the process actually catches

The point of `AGENT_LOG.md` is that this is recorded honestly, including when the process caught its author. A representative sample:

- **A 1,370-line test suite that had never been executed once.** Thoroughly commented and citing the plan by section - the browser binary was never installed, so nothing in it had ever run. Caught by re-running the gate rather than accepting the branch on how well-written it was.
- **An agent that died mid-mutation-test**, leaving a deliberate defect in the working tree beneath a comment stating the opposite. Committing it would have shipped the exact bug the tests existed to prevent.
- **A CSS declaration that no test asserted**, where deleting it left every test green and the feature completely inert in a real browser.
- **A merge gate that couldn't fail** - `mvn test | tail` captures `tail`'s exit status, so it reported success regardless of the tests.
- **Documentation citing a line number from a stale checkout**, inside a pull request whose other half was about stale-branch confusion.

The recurring theme is not "agents write buggy code". It is that **tooling reports success by doing nothing** - an unfired build budget, an issue-closing keyword that linked nothing, a migration that silently never ran. The corresponding discipline is to verify the *effect*, not the exit code.

The same applies to the claims in this section. An earlier draft of it asserted that the two implementation sessions "could not read each other's code" and that the never-run test suite was "green in the report" - neither was true, and both were caught by the cold review of the pull request that added them. That is the process working, and it is also the reason this section is shorter and more hedged than it started.

### What it costs

Roughly one independent review session per PR, plus re-running every gate at the coordinator level. Every review round so far has found real defects, including in the coordinator's own work - most usefully, three separate cases of a confident *explanation* invented for a real observation, which reads as insight and is therefore more dangerous than a wrong fact.

See `docs/AGENT_WORKFLOW.md` for the mechanics and `docs/AUTONOMOUS_WORKFLOW.md` for the role model.

## Stack

| Layer | Choice |
|---|---|
| Frontend framework | Angular - standalone components, signals for state, no NgRx - **confirmed** |
| Frontend hosting | **Netlify** (static build) - **confirmed**, overrides the TODO's GitHub Pages default; native SPA routing, no non-commercial ToS restriction |
| Backend | Spring Boot, package-by-feature + **Spring Modulith** (enforced module boundaries): `project/`, `contact/`, `auth/`, `about/`, `githubsync/` (Phase 7a), `analytics/` (Phase 7c), `proposal/` (Phase 7e), `curator/` (Phase 7f), `guesthelper/` (Phase 7g); Phase 7 still plans `agentlog/`, `dspdemo/` |
| Backend hosting | Self-managed VPS (Mikrus, a NAT'd LXC container; TLS terminated by the provider's proxy) - **overrides** the TODO's Render/Railway/Fly.io PaaS default |
| Database | PostgreSQL |
| ORM / migrations | Spring Data JPA + Hibernate; Flyway (never `hibernate.ddl-auto=update` outside local scratch) |
| API contract | OpenAPI 3.0, written before implementation; Angular client generated via `openapi-generator-cli` |
| Auth | JWT admin login (1 hour expiry) + password reset via Resend - **confirmed in scope**, gates write endpoints (see `SPEC.md` → Auth scope decision) |
| Cross-origin | CORS on Spring Boot, allowlisting the exact Netlify origin `https://krzysztof-tarka.netlify.app` (`CORS_ALLOWED_ORIGINS` to override). Exact origins rather than patterns, so a fork's deploy preview cannot become a trusted origin |
| CI/CD | GitHub Actions - `ci.yml` runs backend tests, frontend tests, a frontend lint and an API-client staleness check on every PR, and `e2e.yml` runs the Playwright suite on PRs that touch `frontend/`, `backend/`, `e2e/` or the contract; separate deploy workflows for Netlify (frontend) and a jar shipped over a restricted SSH key (backend), live on `main` - any push or merge to `main` deploys |
| Testing | JUnit 5 + Mockito unit tests, Testcontainers integration tests against real Postgres, Vitest component tests, and a deliberately thin Playwright E2E suite (5 journeys - see `PROJECT_TODO.md`'s testing-strategy note on why it stays small) |
| Task tracking | GitHub Projects board (Backlog → Ready → In Progress → In Review → Done) |

See `docs/DECISIONS.md` for full reasoning.

## Repo structure

```
/backend
  /project        Project CRUD (title, description, tags, links, images)
  /contact        Contact form + rate limiting
  /auth           JWT admin login, password reset
  /about          Editable About page (singleton)
  /analytics      Phase 7c - page views and link clicks, no cookies (behind a flag)
  /githubsync     Phase 7a - GitHub webhook auto-sync
  /proposal       Phase 7e - review inbox for proposed content changes (behind a flag)
  /curator        Phase 7f - drafts proposals with Claude when a repository changes (behind a flag)
  /guesthelper    Phase 7g - answers visitors' questions with Claude (behind a flag)
  /agentlog       Phase 7b, planned (no package yet) - rendered agent build-log page
  /dspdemo        Phase 7d, planned (no package yet) - live DSP/audio demo (built last)
/frontend         Angular app (standalone components, signals, generated API client, admin CRUD)
/e2e              Playwright end-to-end suite - its own package, deliberately not inside /frontend
/content-seed     Portfolio content as data, plus a script that applies it through the real API
/deploy           deploy.sh - the one script the backend deploy key may run on the VPS
/docs             SPEC, data model, decisions, OpenAPI contract, agent workflow, deployment runbooks
.github/workflows CI on every PR, E2E on PRs that can affect it; separate deploy workflows for Netlify (frontend) and the jar (backend)
```

`/e2e` sits at the top level rather than under `/frontend` because it drives the backend as much as the frontend, and because Phase 5 deploys `/frontend` to Netlify - a browser-automation framework in that package would be installed on every production build for no benefit.

Backend is package-by-feature with Spring Modulith enforcing boundaries between packages, not a single layered controller/service/repository split - each Phase 7 extension is meant to be an isolated, boundary-checked module.

## Constraints & caveats

- **Frontend hosting (Netlify) only ever hosts the Angular frontend** - the backend needs a separate host (self-managed VPS) regardless.
- **Backend hosting is a self-managed VPS**, not a managed PaaS - the free-tier "spins down on inactivity" caveat from the TODO doesn't apply, but in exchange you own things a PaaS would otherwise handle: OS patching and process supervision (systemd). On the host actually provisioned, TLS and the public reverse proxy belong to the provider rather than to us - see `docs/DECISIONS.md`, 2026-09-03.
- Phase 7's sequencing (ship one extension before starting the next) is a discipline call, not something the architecture enforces on its own.
- The live DSP demo (7d) carries the most hosting-cost/reliability risk - budget for the possibility it needs more resources or a queue/backpressure mechanism sooner than the others.

## Getting started

### Prerequisites

- JDK 25, Node 24 (see note below), Docker
- No custom domain yet - frontend serves from `krzysztof-tarka.netlify.app`. One is planned, and the admin token's move into a cookie (#123) and a contact email (#118) wait on it. Netlify serves from root, so `--base-href` uses the Angular default (`/`) - no repo-name subpath needed, unlike the GitHub Pages project-page setup originally planned.

> **Note on versions:** JDK 21 / Node 20 were floated initially as "current LTS," but that's stale as of mid-2026 - Node 20 is past its recommended window (Node 24 is the current active LTS; Node 22 is maintenance-only), and JDK 21 permissive-license updates end September 2026 (JDK 25 is the current LTS). Updated to JDK 25 + Node 24 accordingly - override if you have a specific reason to pin older versions.

### Local development

```bash
# Postgres 16, matching production, with the values the dev profile defaults to (#42):
docker compose up -d --wait

# Backend (dev profile, needs Postgres reachable - see above):
cd backend && mvn spring-boot:run -Dspring-boot.run.profiles=dev

# Frontend (separate terminal):
cd frontend && npm install && npm start
```

`ng serve`'s dev-server proxy (`frontend/proxy.conf.json`) forwards `/api/*` to `localhost:8080`,
so the browser sees same-origin requests - the backend's CORS allowlist holds only the deployed
Netlify origin, not `localhost`. See `backend/CLAUDE.md` and `frontend/CLAUDE.md` for the
full command reference (tests, builds, regenerating the API client, etc.).

### End-to-end tests

```bash
cd e2e && npm install && npm run install:browsers   # one-time (~115 MB browser download)
cd e2e && npm test
```

Playwright starts the backend and frontend itself (and reuses them if already running), so only
Postgres needs to be up first. JDK 25 and Maven must be on `PATH` - the runner shells out to
`mvn spring-boot:run`. Full prerequisites, the five covered journeys, and why the suite provisions
its own throwaway admin account are in `e2e/README.md`.

## Documentation

- [`SPEC.md`](./SPEC.md) - scope, non-goals
- [`docs/DATA_MODEL.md`](./docs/DATA_MODEL.md) - entities and relationships
- [`docs/DECISIONS.md`](./docs/DECISIONS.md) - locked-in decisions and rationale
- [`docs/openapi.yaml`](./docs/openapi.yaml) - API contract (source of truth for the generated Angular client)
- [`AGENT_LOG.md`](./AGENT_LOG.md) - what each agent session got wrong, how it was caught, and what changed as a result. Opens with an index grouping the cases by *which layer of verification failed to catch them*
- [`docs/AGENT_WORKFLOW.md`](./docs/AGENT_WORKFLOW.md) - worktree isolation, hook enforcement, task distribution
- [`docs/AUTONOMOUS_WORKFLOW.md`](./docs/AUTONOMOUS_WORKFLOW.md) - the coordinator/implementer/reviewer model and its escalation rules
- [`PROJECT_TODO.md`](./PROJECT_TODO.md) - phased build plan, per-phase status, and a Definition of Done derived from recurring review findings
- [`CHANGELOG.md`](./CHANGELOG.md) - notable changes over time

## License

All rights reserved.
