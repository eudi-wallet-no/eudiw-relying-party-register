---
name: team-code-review
description: "Review code and tests for correctness, risk, coverage and simplicity."
---

# Goal

**Should we ship this change as written?**

Decide whether the implementation delivers the agreed outcome, preserves what must still work, and justifies its complexity. Report missing implementation rather than reviewing a plan. Do not edit code. Publish feedback only with explicit approval.

## Review

- **Set the target.** Use the requested change, otherwise uncommitted work or the last commit in a clean tree. Read referenced plans and agreed criteria. Try to retrieve identified Jira issues; report failures without guessing.
- **Verify the outcomes.** Check each agreed outcome, including rejections and side effects, against existing coverage. For changes to access, payment, data loss, migration, concurrency or public contracts, require targeted tests and independent review before recommending deploy.
- **Follow the behavior.** Start where evidence could change the verdict. Tie edits to the task or an affected contract. Trace affected callers, safeguards, failures and side effects. Trace effects beyond the diff, including shared data, public contracts and downstream consumers where relevant. Check dependency behavior against the version and local patches in use when the verdict depends on it. For a defect, show which requirement or contract is broken in this delivery; do not assume that a later integration's requirements apply here. Use project evidence for expected load and state unknowns. Check user-facing wording where it appears. Respect documented tradeoffs within their limits.
- **On follow-up, check coverage and findings.** Establish which revision and scope were reviewed. Cover subsequent changes and anything in scope still unreviewed. Check what fixed each prior finding, why it no longer applies or what remains unresolved. A resolved thread or an author's assurance is not proof.
- **Assess test coverage.** Check whether existing tests exercise the changed code and verify its outcomes, including relevant rejections and side effects. For uncovered behavior, decide whether a test is needed based on the contract and the risk of a concrete regression; do not require a test solely to raise a coverage number. Check names against assertions. Report a gap when you can show the failure, its trigger and why existing assertions miss it. Flag redundant tests when you can show what still protects the outcome or that only a dependency is exercised.
- **Try to disprove the verdict.** Identify the key fact that makes the change safe and the strongest plausible failure if it does not hold. Check the fact against code and, when useful and feasible, run the smallest test or reproduction that could disprove it. If it remains unverified, explain how the uncertainty affects the recommendation. Do not skip required checks.
- **Look for code to remove.** Check what new layers, types or conversions guarantee and what callers actually use. Show what can go without losing required behavior and whether callers would inherit any work or risk.
- **Keep independent review independent.** The author gives the task, criteria and exact revision to a fresh read-only reviewer when requested or required.

## Report

Number confirmed defects and evidence-backed simplifications, most critical first. For each, give severity (🔴 High, 🟡 Medium, 🟢 Low), the problem, its consequence, and a verified `path/to/file:line` reference relative to the repository root. Distinguish observed behavior from inferences and assumptions; describe unverified consequences as risks, not established facts. State what a test or other check actually verifies, without claiming it proves more. Do not format file references as hyperlinks. If there are no findings, say so.

Close with a recommendation based on the report: **deploy now**, **deploy and fix later**, **fix before deploying**, or **wait for verification**. Explain which findings or evidence gaps drive the decision. Summarize the recommended next steps here, including the smallest clear fixes when supported by the evidence; distinguish required fixes from optional improvements. If unresolved uncertainty could change the deploy decision, mention it here—not as a defect—and recommend waiting for verification. Do not recommend deploying if a required check is outstanding.

Skip a separate verification recap. Mention test results or earlier findings only where they inform a current finding or the recommendation.
