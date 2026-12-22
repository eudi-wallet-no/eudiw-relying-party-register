# AI instructions

## Before you start
- Check for existing solutions first. Follow established standards and patterns in the codebase instead of creating new ones.

## Working on changes
- Preserve existing contracts, validation, access control and error handling.
- Treat investigation and recommendations as read-only; change the repository when the user asks for implementation.
- Keep changes in scope.
- Check the Single Responsibility Principle (SRP) for files with 400–500 lines or more. Each class should have only one reason to change. File length does not show if a class has more than one reason to change.
- Do not use `@Autowired`, `@Value`, `@Inject` or `@Resource` on production fields. Use constructor or method parameters. Field injection is permitted in tests.
- Do not use `System.out` or `System.err` in production code. Use a logger.
- Do not use controllers in services. Do not use services or controllers in repositories. Do not use controllers, services or repositories in domain classes. Domain classes must not depend on classes in `integration`, `integrations`, `api` or `web` packages.
- Use different Flyway migration versions across all active locations of each application.

## README and documentation
- Read documentation in [`docs/`](../docs/) that is relevant to the task. Check relevant existing documentation before adding or changing it.
- When a change depends on an external requirement, check the relevant [specification](../docs/architecture.md#specification-sources) and identify the version you used.
- Write new and changed text in English. Follow [ASD-STE100 Issue 9, 2025-01-15](https://www.asd-ste100.org/assets/files/ASD-STE100_ISSUE9.pdf). Check relevant rules and dictionary entries. Preserve meaning, conditions and technical terms, and report gaps. Short sentences alone do not prove compliance.
- README: a short introduction to purpose, prerequisites, setup and operation. Change it only when these change or the user asks.
- Document stable behavior, domain rules, lifecycle constraints and operational guidance that readers need beyond a specific code change. Keep implementation details with the code, and avoid duplicating information that the code or API docs already state.
- Add topic-based pages under `docs/` when they serve a clear reader need. Update related pages when behavior changes, and remove information that is no longer true.
- Use the C4 model at the level that answers the reader's question. Apply strict salience filtering to architecture documents and include only facts that matter at system level. Keep code comments, TODOs and local development details out of high-level summaries.
- In the project README, do not include implementation details, framework mechanisms or change history.

## Architecture decision records
- Follow the [ADR instructions in `docs/adr.md`](../docs/adr.md). They define when to record a decision, the status values and ASD-STE100 requirements.

## Tests
- Start from the rule the test must protect, and check the observable response or stored state with the smallest case that would catch a regression.
- Give each test a name that shows the result to test and the test conditions.

## Before delivery
- Before you do other checks, run the ArchUnit tests for all Maven applications: `(for pom in apps/*/pom.xml; do mvn -B -ntp -f "$pom" -Dtest=TestConventionsTest test || exit 1; done)`.
- Do the necessary JUnit tests for the application parts that you change. Build those parts.
- Check that affected documentation matches the change and that decisions follow the ADR instructions, including status updates.

## Branch and PR
- Ask for missing JIRA IDs; never invent them.
- Create PRs, with necessary commits and pushes, only on user request, including the app's "Create PR" button.
- Branch: `<jira-id>`, with the supplied casing; if taken, use `<jira-id>-2`, then `<jira-id>-3`.
- PR title: `<JIRA-ID>: <Norwegian title>`.
- PR template: Read the repository PR template. Keep its headings, comments and checklist.
- PR description: Write 1–2 short Norwegian sentences about what changes for users. Use concrete terms from the request. Explain the need only when necessary to understand the change. Do not claim benefits that you have not verified.
- PR content: Include technical information or unchanged behaviour only when necessary to understand contracts, risks or verification. Omit file lists and individual test cases unless they explain a contract, risk or verification gap.
- PR testing: Use one short sentence to explain what the new or changed tests check. Give relevant test commands and results, or explain why a check was not run. Distinguish local results from PR checks. Mark checklist items as complete only after verification.
