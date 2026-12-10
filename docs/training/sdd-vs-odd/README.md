# SDD vs ODD

Study notes for Jira task **GPW-137** (Sprint 3, epic E1 Technology training). Owner: Steven. Reviewer: Joel.

## Which "ODD"?

"ODD" is used for two different practices, so the notes cover both:

| Acronym | Meaning | Where we use it |
|---|---|---|
| ODD | **Outcome-driven development**: start from a measurable product result and iterate until the metric moves | The comparison in [`docs/specs/README.md`](../../specs/README.md#why-sdd-and-not-odd) (GPW-111) |
| ODD | **Observability-driven development**: design and ship code together with the telemetry that shows how it behaves in production | The most common meaning in the industry, coined by Charity Majors (Honeycomb) |

Open item: confirm with Jhon (Scrum Master) which meaning the instructor used. Both are compared with SDD below.

## Spec-driven development (SDD)

### What it is

A way of working where a written specification of the change comes **before** the code and stays the reference for it. The spec states the intent (what and why), the acceptance criteria and the technical plan; the code and the tests are produced from it, often with an AI coding assistant. The term became popular in 2025 with tools such as GitHub Spec Kit, and its exact definition is still moving (Böckeler, 2025).

### How it works

1. **Specify**: describe the change, its users, the acceptance criteria and what is out of scope.
2. **Plan**: decide the technical approach: layers, files, contracts, data and risks.
3. **Tasks**: break the plan into small steps that can be implemented and reviewed one at a time.
4. **Implement and verify**: write the code and the tests from the tasks, then check every criterion against the spec.

GitHub Spec Kit maps these steps to `/specify`, `/plan` and `/tasks` commands for coding agents, and adds a `constitution.md` with the rules every change must follow (GitHub, 2025; Microsoft, 2025).

### How we apply it in Live Auctions

- Every task has a spec in `docs/specs/`, copied from [`_template.md`](../../specs/_template.md): context, domain model (DDD), Given/When/Then criteria, contract, plan, tasks, test plan, out of scope and open questions.
- The Product Owner approves the spec before the first code pull request (flow in [`docs/specs/README.md`](../../specs/README.md)). In Sprint 3 this is GPW-129.
- The pull request template asks for the spec link, and the reviewer checks each criterion.
- Example: the spec of GPW-130 (pull request #108) fixed the closing rules, the event contract and eight testable criteria before any closing code was written.

### When it fits and when it does not

| Fits | Does not fit |
|---|---|
| Rules known in advance that must be exact (minimum raise, closing time, one winner) | Exploring an idea whose value is unknown |
| Several people working in parallel on one contract | One-line fixes or chores, where a spec costs more than the change |
| AI-assisted coding, which needs clear context | Work where the spec would only repeat the code |

## Outcome-driven development (ODD, first meaning)

### What it is

The team starts from a **measurable outcome**, for example "more auctions end with a sale", forms a hypothesis about what change could move it, ships a small experiment and keeps or drops it according to the data. The unit of work is the outcome, not a list of features.

### How it works

1. Choose the outcome and its metric, with a baseline.
2. Write a hypothesis: "if we show the minimum bid on the card, more visitors will bid".
3. Ship the smallest change that tests it, often behind a feature flag or to part of the users.
4. Measure, then keep, change or remove the change.

### When it fits and when it does not

It fits a product with real users and analytics, when the right feature is not known. It does not fit Live Auctions today: there is no production traffic to measure, and the bidding rules are fixed by the requirements, not by experiments. This is the reasoning already recorded in [`docs/specs/README.md`](../../specs/README.md#why-sdd-and-not-odd).

## Observability-driven development (ODD, second meaning)

### What it is

Developers decide, while they design and write a change, **how they will see it working in production**: which logs, metrics and traces it emits, and which questions those signals must answer. Observability means understanding the inside of a system from its outputs, without shipping new code to ask a new question (Majors, Fong-Jones & Miranda, 2022). It extends test-driven development to production: tests prove the code is correct before release, and telemetry shows how it behaves after release.

### How it works

1. For each change, write down how you will know it works in production (for example, "time from bid to price event on screen").
2. Add the instrumentation in the same pull request: structured logs with identifiers, metrics, and trace spans.
3. After the deploy, look at the signals and compare them with what you expected.
4. Use what you see to decide the next change and to find failures before users report them.

### How it relates to our project

- We already have some signals: `/actuator/health` for the load balancer, an error log for every unexpected exception (`ApiExceptionHandler`), and the warning logged when a STOMP event cannot be published (`StompAuctionEvents`).
- GPW-142 (Sentry with an e-mail alert) is the first step towards ODD in this meaning.
- What is missing: traces of one bid across web app, API and database, and metrics such as bids per minute or event delay.

## SDD and ODD together

| | SDD | Outcome-driven | Observability-driven |
|---|---|---|---|
| Starts from | A written spec | A product metric | The questions we will ask in production |
| Main artifact | `docs/specs/GPW-<n>-*.md` | Hypothesis and experiment results | Logs, metrics, traces and dashboards |
| Answers | "Did we build it right?" | "Did it improve the product?" | "Is it working right now, and why not?" |
| Moment | Before the code | After release, over weeks | While coding and after every deploy |

They are not exclusive. A reasonable path for Live Auctions is: keep SDD for every task, add an "Observability" line to the *Test plan* of specs that touch production behaviour once Sentry is in place, and consider outcome-driven work only when the platform has real users.

## References

- Böckeler, B. (2025, October 15). *Understanding spec-driven development: Kiro, spec-kit, and Tessl*. martinfowler.com. https://martinfowler.com/articles/exploring-gen-ai/sdd-3-tools.html
- GitHub. (2025). *Spec-driven development with AI: Get started with a new open source toolkit*. The GitHub Blog. https://github.blog/ai-and-ml/generative-ai/spec-driven-development-with-ai-get-started-with-a-new-open-source-toolkit/
- Majors, C. (2020, June 9). *A next step beyond test driven development*. The New Stack. https://thenewstack.io/a-next-step-beyond-test-driven-development/
- Majors, C., Fong-Jones, L., & Miranda, G. (2022). *Observability engineering: Achieving production excellence*. O'Reilly Media.
- Microsoft. (2025, September 15). *Diving into spec-driven development with GitHub Spec Kit*. Microsoft for Developers. https://developer.microsoft.com/blog/spec-driven-development-spec-kit
