I'm a Computer Science student at Gdańsk University of Technology (2022 - present), based in Gdańsk and Elbląg, looking for my first role as a **Junior Developer** - somewhere I can grow as a software engineer inside a team, work on code that others depend on, and learn how professional projects are run.

Most of what I've built so far sits between software and signal processing: algorithms tuned for time and memory, numerical methods, desktop applications, and real-time audio.

## [This site: my largest project so far](https://github.com/tarka1939/My_site)

This portfolio is itself my biggest project to date, and the one where I learned the most. It is a full-stack application rather than a template: an **Angular** frontend and a **Spring Boot** backend, built in phases from a written specification to a production deployment.

**What's in it**

- **Backend:** Java 25 and Spring Boot 4, organised by feature and enforced with **Spring Modulith**, so modules can only talk to each other through public APIs and events. PostgreSQL, with every schema change a versioned **Flyway** migration.
- **API design:** contract-first. The **OpenAPI** specification is written before the code, and the frontend's typed API client is generated from it; a CI check fails if the two drift apart.
- **Security:** JWT login for the admin panel, password reset by email, per-IP rate limiting on login, contact and reset, an exact-origin CORS allowlist, client IPs trusted only from known proxies, and security configuration that denies by default.
- **Frontend:** standalone Angular components with signals for state, lazy-loaded routes, centralised error handling, Markdown rendering with a live preview in the admin panel, and per-page SEO tags.
- **Integration:** a GitHub webhook that verifies the payload's signature and syncs repository metadata into projects, behind a feature flag.
- **Testing:** unit tests, **Testcontainers** integration tests against a real PostgreSQL, **Vitest** component tests, and a deliberately small **Playwright** end-to-end suite covering the main user journeys.
- **Infrastructure:** the frontend on Netlify, the backend on a self-managed Linux VPS under systemd, and **GitHub Actions** running the tests on every pull request and deploying on merge - through a key that can run exactly one script, with the server's identity pinned, and an automatic rollback I proved by deliberately shipping a broken build.

**How it was built**

The project doubles as an experiment in AI-assisted engineering. I write the specification and make the technical decisions - recorded as decision records with their reasoning - while AI agents write most of the code. Every change goes through a pull request, CI, and an independent review by a separate AI session that has no context on why the change was made. Nothing merges on an agent's word; every check is re-run.

What I took away from it is mostly about verification: that a passing test is not the same as a working feature, that tooling can report success while doing nothing, and that a check which cannot fail proves nothing. Every mistake the process caught - races under concurrent requests, security settings that failed open, a migration that silently never ran, a test suite that had never actually been executed - is written up in the repository's agent log.

## What I work with

**Languages:** C#, Python, C/C++, Java/Kotlin

**Tools:** Git, AI-assisted development (Claude Code, GitHub Copilot), Factory I/O, Arduino and Vivado (basics), and the basics of computer systems and network administration

**Strengths:**

- Object-oriented programming, design patterns and development methodologies
- Algorithms, data structures and numerical methods
- Debugging and optimisation
- Finding my way around unfamiliar codebases - a habit I picked up from game modding and troubleshooting
- Unit testing (basics)

## Selected projects

- **[System Equalizer](/projects/cb318702-c0b0-4d6e-a255-05fd6454f699)** (C++, C#, Python) - my engineering thesis: a system-wide equalizer for Windows and Linux that measures a speaker in its room, generates a correction and checks the result. Two passes cut the deviation from a flat response from 4.39 to 0.84 dB RMS above 100 Hz.
- **[VCMI Gameplay Features](https://github.com/vcmi/vcmi/compare/1.7.5...tarka1939:vcmi:feature/claimable-buildings)** (C++) - three gameplay features added to a large open-source game engine in my own fork, from the rules and server checks to the user interface, with unit tests.
- **[Cultures Unified](https://github.com/tarka1939/Cultures-Unified)** (C, Python) - four campaigns of a classic strategy series in one English install at modern resolutions, made by reverse-engineering an engine that has no public source code. A test build is out.

Everything else is in the [project list](/projects).

## Outside of code

Music and audio equipment - especially headphones and tuning them - fantasy in every form (games, books and films), and game modding.

## Get in touch

Use the [contact form](/contact), or find me on GitHub: [github.com/tarka1939](https://github.com/tarka1939).
