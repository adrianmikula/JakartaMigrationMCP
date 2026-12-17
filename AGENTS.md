
# AI Agent Rules 

## Command Catalogue
See `COMMANDS.md` in the project root for all build, test, lint, run, and debug commands with expected execution times. Agents MUST check this file before guessing CLI syntax.

## Known Issues
See `docs/troubleshooting/COMMON_ISSUES.md` for catalogued error patterns and their resolutions. Always check there first when encountering errors — do not re-investigate known problems.

## Agent Setup
- Set up any useful MCP servers which will significantly speed up agent context, simplify workflows, and speed up feedback loops.
- Set up agent allowlist to include all common non-destructive development commands we will want to use, e.g. for build tools, test commands, etc.

### Available MCP Servers
MCP servers are configured per-agent for compatibility:

| Server | Root `.mcp.json` | `opencode.jsonc` | `.cursor/mcp.json` | `.kilocode/mcp.json` | `.devin/config.json` |
|--------|:-:|:-:|:-:|:-:|:-:|
| gradle | yes | yes | yes | yes | yes |
| github | yes | yes | yes | yes | yes |
| filesystem | yes | yes | yes | yes | yes |
| sequentialthinking | yes | yes | yes | yes | yes |
| memory | yes | yes | yes | yes | yes |
| postgres | yes | yes | yes | yes | yes |
| codebase-indexer | yes | yes | — | — | yes |

To add MCP servers for a specific agent, edit the corresponding file above.
Windsurf uses the root `.mcp.json` and `.windsurfrules` for instructions.


## Debugging Runtime Errors

When encountering a runtime error, follow this workflow:
1. **Prerequisite check** — Verify the dev server or service is running (`mise run docker-ps`, `mise run health`)
2. **Diagnose** — Use MCP tools if available, or check logs directly:
   - Enable debug mode: `LOG_LEVEL=debug mise run run`
   - Check Docker logs: `mise run docker-logs`
   - Review known issues: `docs/troubleshooting/COMMON_ISSUES.md`
3. **Analyze** — Identify the root cause from log output
4. **Fix** — Apply the fix
5. **Verify** — Run the fast test loop (`mise run fast-test`) to confirm

## CI/CD Workflow — Signal vs Confidence

Split every pipeline into two tiers:
- **Signal** (inner loop, <30s): lint → typecheck → fast tests — run before every commit
- **Confidence** (CI only, minutes): integration → security → full matrix → deploy — run async in CI

Validate pipeline config before pushing: `gh workflow run --dry-run`

## Spec-Driven Development Workflow

When starting a new feature:
1. Write a spec file at `docs/spec/<feature>.md` describing expected behavior
2. Implement code matching the spec
3. Verify alignment — spec first, code second

For data models, use the TypeSpec definitions in `spec/` as the source of truth.

## Tasks

### Pre-Task Steps
- Check the codebase and index/codemap for existing implementations to avoid duplicating the same functionality (DRY principle) 
- review specifications under root level spec folder to understand existing implementation
- Check the codebase for existing tests to avoid duplicating the same tests (DRY principle)
- Check the licensing structure so we know the correct code module to put the new code in.



### Task Rules
- Complete all tasks in a task list in order
- Always use SDD (spec driven development) to implement new features, with specifications located under docs/spec
- Always use TDD (test driven development) to implement new features, with tests located in the same module as the code they test
- ensure all requirements are implemented
- ensure all new features have tests


### Post-Task Steps

After completing a task list, do the following:
- ensure all compile errors are fixed: `./gradlew :community-core-engine:compileJava`
- Add any missing tests for important/critical code paths
- ensure all tests pass. Use `./gradlew :community-core-engine:fastTest` for quick signal, `mise run test` for full confidence
- Review the code implementation to ensure it meets our code quality standards
- Update documentation under the docs folder to provide details of features and architecture
- update specifications under root level spec folder to reflect changes
- Run `mise run build` to verify compilation before concluding




## Architecture

### Architectural decisions
- Architectural decisions should never be made solely by AI.  AI can recommend arcitectural options, but these should always be approved by a human before being implemented.
- All architectural decisions should be documented via ADR (architectural decision records) under docs/adr 
- When changing an existing architectural design, always check the ADR first to understand the reasoning behind the original architectural decisions.


### Architectural patterns
- New features should follow existing architectural patterns rather than creating new patterns, where possible.

Architectural decisions are recorded as ADRs under `docs/adr/`; see `docs/decisions/README.md` for the decision log and `docs/community/architecture/` for architecture notes.



## Code Quality

### Best Practices

- KISS. Source files should be kept under 500 lines, and split up if they get too large.
- DRY. Check for and re-use existing code wherever possible.
- Use 2026 industry best-practices for high-quality software development.  OOP, SOLID, etc.
- Avoid hard coding string constants in code which should be loaded from configuration (YAML, JSON, properties, or env vars).

Coding standards and patterns are documented under `docs/patterns/` (see `docs/patterns/simplicity_and_consistency.md`).


### Simplicity and Consistency
- remove duplication and unused files, methods or abstractions
- make the code 50% shorter/simpler if possible
- don't over-complicate or over-engineer something simple.
- Use pre-existing conventions/patterns 
- Don't add fallback logic if it's not part of the requirements.

Full simplicity guidelines are documented in docs/patterns/simplicity_and_consistency.md


### Automated Testing

- Use the fast test loop for quick feedback during development
- Always use TDD (test driven development) to implement new features
- Set up code coverage tracking for all modules
- Minimum 50% code coverage, with unit tests as a minimum requirement for all features.
- Add a small number of integration and performance tests
- Projects should configure a subset of unit tests as 'fast tests' for fast agentic AI feeback.

Full testing standards are documented in `docs/ai/fast-test-loop.md` and `docs/patterns/test-organization.md`


### Performance

- Use try/catch with resources, especially inside loops.
- Use streaming rather than loading everything into memory at once when possible.
- Avoid manually forcing GC calls inside our code. 
- if loading large DB datasets into memory, use cursors or paging where possible

Full memory efficiency patterns are documented in docs/patterns/memory_efficiency.md

- When invoking external build tools (Gradle, Maven) from Java code, follow the standards in docs/patterns/build-tool-invocation.md — especially regarding resolvable configurations, wrapper detection, and build file discovery.



## Debugging

- Solutions to common code issues or persistent problems should be documented in docs/troubleshooting/COMMON_ISSUES.md
- When debugging persistent problems/errors, always check the list of known issues in docs/troubleshooting/COMMON_ISSUES.md
- Don't report that a bug is fixed based on a guess, assumption, or hunch. Always prove/test/verify that your solution actually fixed the problem
- If a specific bug never gets fixed, even though the AI agent keeps trying different fixes and incorrectly reporting that the bug was successfully fixed, then change approach:
  1. Step back to look at the bigger picture
  2. Optimise the problematic part of the code for Simplicity and Consistency (see docs/patterns/simplicity_and_consistency.md)
  3. As a last resort, consider deleting and completely re-implementing the feature
- Use the MCP server debugging flow: get_errors → get_logs → analyze → fix → verify
- All logging must use SLF4J (`log.info`, `log.debug`, etc.) — never `System.out.println` in production code
- Respect `LOG_LEVEL` env var: debug, info, warn, error




## Licensing
- Community modules/classes should never reference premium modules/classes (strict open-core licensing structure).
- All new UI features should be added to the premium-intellij and premium-core modules by default, unless otherwise specified.
- All premium features should be feature-flagged with a premium feature flag, and all community features should have no feature flag (always enabled)




## Velocity

- Prefer using commands from the mise-en-place catalogue or the IDE's whitelist. Avoid using commands on the IDE's blacklist.
- Agentic coding AIs should default to running the 'fast tests' subset for faster feedback while working.
- Agents should have relevant/useful MCP servers installed to speed up coding workflows.
- We should run build/test commands using a fast-start JVM like Graal or CRAK to improve agent feedback time.

### Preferred Agent Iteration Commands

Use these commands for the fastest feedback loop:

| Step | Command | Time |
|------|---------|------|
| Compile check | `./gradlew :community-core-engine:compileJava` | ~0.8s |
| Fast tests (single module) | `./gradlew :community-core-engine:fastTest` | ~0.76s |
| Fast tests (all modules) | `mise run fast-test` | ~2.0s (cold) / ~1.9s (warm) |
| Direct Gradle (all modules) | `./gradlew :community-core-engine:fastTest :premium-core-engine:fastTest :premium-experiment-engine:fastTest :community-mcp-server:fastTest :premium-mcp-server:fastTest --configure-on-demand` | ~2.0s (cold) / ~1.9s (warm) |

See `COMMANDS.md` for full command catalogue.
Full efficiency tweaks are documented in `docs/ai/fast-test-loop.md` and `COMMANDS.md`



## Referenced Skills (AgentSkills)

This repo builds on skills published in [adrianmikula/AgentSkills](https://github.com/adrianmikula/AgentSkills).

> **Local checkout first:** before fetching skill files from GitHub, check whether the AgentSkills repo is already checked out locally (e.g. a sibling directory such as `../AgentSkills` / `../AgentSkills-main`, or any local clone the user points you to). Prefer the local copy — it may be ahead of or diverged from `main` on GitHub — and only fall back to the GitHub URLs below when no local checkout exists.

Where they apply:

| Skill | Source | When to apply here |
|-------|--------|--------------------|
| agent-orchestrator | [agent-orchestrator/Skill.md](https://github.com/adrianmikula/AgentSkills/blob/main/agent-orchestrator/Skill.md) | Multi-issue work coordinated through GitHub issues → branches/worktrees → PRs with human review gates. Async background subagents, task deduplication, resource limits, PR health/review polling. Default to local agents; never approve destructive git/system commands. |
| upstream-reference | [upstream-reference/Skill.md](https://github.com/adrianmikula/AgentSkills/blob/main/upstream-reference/Skill.md) | Before designing or auditing critical flows — migration analysis pipelines, state machines, dependency resolution, retries/idempotency, webhook/sync semantics. Find mature upstream implementations, mirror their documented invariants, derive test scenarios. Verify mode audits existing code/tests against an upstream contract. Vendor docs outrank wrappers; prefer service > vendored > pattern adoption. |
| optimise-agentic-coding | [optimise-agentic-coding/Skill.md](https://github.com/adrianmikula/AgentSkills/blob/main/optimise-agentic-coding/Skill.md) | The 5-layer optimization this repo's agent setup is based on (COMMANDS.md, COMMON_ISSUES.md, MCP configs, signal-vs-confidence CI). For Java/Gradle projects: watch multi-module configure-on-demand overhead. Stack resource: `resources/stack-java.md`. |
| code-conventions-aligner | [code-conventions-aligner/Skill.md](https://github.com/adrianmikula/AgentSkills/blob/main/code-conventions-aligner/Skill.md) | Enforcing the shared cross-project convention catalog (naming, URLs, schemas, CI/CD, git workflow incl. commit approval and message drafting, telemetry, error routing, config, testing, security, release, AI autonomy, docs). Reference mode applies built-in conventions directly; `.conventions/` operational mode only if explicitly requested. |
| build-intellij-plugin | [build-intellij-plugin/Skill.md](https://github.com/adrianmikula/AgentSkills/blob/main/build-intellij-plugin/Skill.md) | Any IntelliJ Platform plugin work in this repo: scaffolding, plugin.xml wiring, fixture/unit tests, multi-IDE-version CI, since/until-build compatibility, marketplace packaging, and platform gotchas (EDT threading, PSI read actions, service scopes, deprecated APIs, per-language parser dispatch). |

### Guidance

- **Orchestrated multi-issue work**: follow agent-orchestrator — one subagent per GitHub issue, isolated worktree, PR for every change, never merge without human approval. Commands in `COMMANDS.md` are the approved fast-path list for subagents.
- **Migration-critical logic** (javax→jakarta analysis, dependency compatibility, recipe application): run upstream-reference design mode before finalizing — align semantics with proven implementations (e.g., OpenRewrite recipes, Eclipse Transformer) rather than inventing them. Record the upstream consulted in the PR description.
- **Agentic velocity**: this file, `COMMANDS.md`, `docs/troubleshooting/COMMON_ISSUES.md`, and the MCP configs already implement optimise-agentic-coding Layers 3–5. If iterating feels slow, re-run that skill's audit (Layer 4 gaps: `docs/decisions/`, spec files under `docs/spec/`).
- **Cross-project conventions** (naming, git/commit workflow, CI/CD shape, error routing): apply code-conventions-aligner in reference mode — its built-in convention catalog is the source of truth. Do not create `.conventions/` state in this repo unless explicitly asked.
- **IntelliJ plugin surfaces** (the `*-intellij` modules, plugin.xml, marketplace packaging, IDE-version CI): apply build-intellij-plugin — verify changes against the built artifact's `plugin.xml`, not just sources; respect the open-core licensing split (community vs premium modules).

