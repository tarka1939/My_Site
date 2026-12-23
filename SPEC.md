# SPEC - My Site

Source of truth for scope. Update this **before** changing code, not after.

## Purpose

Personal portfolio site (Angular + Spring Boot) that hosts your project portfolio, doubling as a deliberate practice ground for multi-agent development workflows (spec-first, parallel agents, documented review). Built solo, agentic-tool-assisted, budget-conscious (free/cheap hosting tiers), no real scale requirements - a portfolio, not a product. Full priority-ordered goals and constraints: `PROJECT_TODO.md` §Goals/Constraints.

## In scope

- [x] Portfolio: browse projects, view project detail (title, description, tags, links, images, dates), with pagination/filtering built in from the start
  - Public project order (#88, owner decisions 2026-10-14 and 2026-10-19). The admin can mark a
    project **featured**, and featured projects list first. Within featured and within the rest:
    ongoing projects (started, no completion date), then completed ones with the latest
    completion date first, then projects with no dates at all. Ties go to the latest start date,
    then the newest entry, then the id, so the order is total and pages never overlap. The order
    is the same with or without a tag filter.
  - Featured only moves a project up the list: the public site shows no label or marker for it.
    The admin projects list is not reordered: it stays newest-entered first, as a queue in which
    a draft that GitHub sync has just created is at the top.
- [x] Tag/category system (many-to-many with Project)
- [x] Contact form, with basic rate limiting
- [x] Editable About page (singleton, Markdown) - added 2026-09-20 with #213; recorded here after it was built, not before. See `docs/DECISIONS.md`, 2026-09-20
- [x] Admin content management (login-gated) - JWT admin auth confirmed in scope, see Auth scope decision below
- [x] Four sequenced backend extension features (Phase 7, one shipped before the next starts):
  - 7a. GitHub webhook auto-sync (repo metadata → `Project` records)
  - 7b. Rendered agent build-log page (reads `AGENT_LOG.md` or a DB-backed equivalent)
  - 7c. Custom analytics (privacy-respecting: no fingerprinting, no third-party trackers, hashed/no-store IPs)
  - 7d. Live DSP/audio demo (async, polling or WebSocket response - last in sequence, highest hosting risk)

- [x] Site publishing pieces (Phase 7e-7g, chosen by the owner 2026-12-22, one shipped before the next starts). See `docs/DECISIONS.md`, 2026-12-22:
  - 7e. Review inbox: a content change arrives as a proposal, and nothing changes on the site until the admin approves it (#356)
  - 7f. Curator agent: writes proposals for the inbox when a synced repository changes (#360)
  - 7g. Guest helper: answers visitors' questions from the published content only (#362)

## Explicit non-goals

- No multi-user support in the initial build - flagged as a possible future extension (basic multi-user support as a proof-of-concept), not implemented in Phase 1-3
- No real-time features, beyond what 7d specifically needs (polling/WebSocket for async job results)
- No NgRx - Angular signals are sufficient at this scale
- No microservices - a single Spring Boot monolith is correct here
- No Kubernetes - Docker Compose locally / a PaaS free tier is enough
- No hand-rolled auth/crypto - use Spring Security's established JWT support if auth is in scope at all
- No fingerprinting or third-party trackers in analytics (Phase 7c)
- Not built for real scale - free/cheap tiers, solo maintenance
- No blog/writeups - confirmed out of scope 2026-07-21 (was floating in the data-model draft as `BlogPost`/`Writeup`; cut to keep scope to portfolio + contact form + Phase 7 extensions)

## User stories

Draft, based on the feature list above - **review and edit these**, they're inferred, not dictated by you:

1. As a visitor, I want to browse and filter projects by tag, so I can find relevant work quickly.
2. As a visitor, I want to view a project's detail page, so I can evaluate it in depth.
3. As a visitor, I want to send a message via a contact form, so I can reach out directly.
4. As the site owner, I want new GitHub repos/releases to sync into my project list automatically, so I don't re-enter metadata I already maintain on GitHub.
5. As a visitor, I want to see a rendered log of what agents got wrong during development, so I can evaluate the multi-agent workflow directly, not just take your word for it.
6. As the site owner, I want basic privacy-respecting analytics per project, so I can see engagement without third-party trackers.
7. As a visitor, I want to try a live DSP/audio demo, so I can interact with your signal-processing work directly.
8. As the site owner, I want content changes written elsewhere to arrive on the site as proposals I can edit, approve or reject, so I can keep the site current without retyping text into forms or giving anything else the right to publish.

## Auth scope decision

**Decision (confirmed 2026-07-21):** Include JWT-based admin login. Write endpoints (Project CRUD, Tag management, and any admin-facing views) are gated behind it via Spring Security's established JWT support - no hand-rolled token signing/verification.

**Reasoning:** Kept for interview/learning value and as a multi-agent-orchestration test case - auth logic is exactly where agents get subtly wrong, so it's a deliberate practice target. This does add real scope/risk versus the "edit a config file and redeploy" alternative `PROJECT_TODO.md` floated; if Phase 2 timelines slip, this is the first thing to reconsider cutting.

## Entities (high level)

See `docs/DATA_MODEL.md` for the full data model. Core:

- `Project`
- `Tag`
- `ContactMessage`
- `AdminUser`

Phase 7 extensions add entities of their own (analytics events, GitHub sync records, agent log entries, DSP job records) - see `docs/DATA_MODEL.md`. GitHub sync records (7a), analytics events (7c), content proposals (7e) and curator tasks (7f) are built; the other two are marked there as inferred and not yet confirmed against actual implementation needs.

## API contract

The full OpenAPI 3.0 spec lives at `docs/openapi.yaml` (written 2026-07-24, validated against `openapi-spec-validator`). Covers the core endpoints (Project, Tag, Contact, Auth), the About page (#213), Phase 7a's GitHub webhook (`/webhooks/github`), and Phase 7c's analytics (`/analytics/page-views`, `/analytics/link-clicks`, `/admin/analytics`; #58, #59), and Phase 7e's review inbox (`/proposals`, `/admin/proposals`; #356), and Phase 7g's guest helper (`/guest-helper`, `/guest-helper/questions`; #362). Endpoints for the remaining Phase 7 extensions, 7b and 7d, are deliberately excluded until each sub-phase starts, since those entities are still draft/unconfirmed (see `docs/DATA_MODEL.md`).

- `docs/openapi.yaml`

## Open questions

- ~~Which VPS provider~~ - **resolved 2026-09-03:** Mikrus, a NAT'd LXC container behind the provider's HTTPS proxy (see `docs/DECISIONS.md`, "Backend exposure")
- Multi-user support (2026-07-24) - no longer a hard non-goal, flagged as a possible future POC/extension. Not scoped or designed yet: `docs/DATA_MODEL.md`'s `AdminUser` table, `docs/DECISIONS.md`'s "Auth flow" ADR, and `docs/openapi.yaml`'s login-only auth contract all still assume a single admin account with no registration endpoint. Revisit those three before actually building multi-user support.
- ~~Exact Netlify site subdomain~~ - **resolved (#44):** `https://krzysztof-tarka.netlify.app`, the backend's CORS allowlist default

**Superseded 2026-07-25:** frontend hosting moved from GitHub Pages to Netlify (see `docs/DECISIONS.md`) - the GitHub Pages URL/`--base-href /My_Site/`/CORS-origin note previously here no longer applies. `--base-href` simplifies to the default `/` (Netlify serves from root, not a repo-name subpath); the CORS origin was then an open question, since resolved (above).
