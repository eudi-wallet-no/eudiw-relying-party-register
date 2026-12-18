---
name: relying-party-spec-compliance
description: "Audit code against an external normative specification (such as EUDI Wallet technical specifications, relying-party registration rules, OpenAPI, or JSON Schema). Use when asked to check spec compliance, find deviations, or verify requirements against code. Produces evidence-backed requirements, code findings, and prioritized deviations. Not for general code review or writing code."
---

# Goal

Help the user understand the implementation's current state against an external specification: what complies, what is close or partially supported, where the gaps are significant, and what remains unclear. Give an evidence-backed overview of the agreed scope, not a claim about areas not checked. Stay read-only. Never edit project files or open issues. Plan changes and define tasks separately.

## Understand

### Resolve the specification and scope

If the user has not identified an area to check, ask one short question and suggest a manageable starting point, such as a field, an endpoint, or a specification. Prefer a focused overview over a large, detailed audit. Do not block a clearly requested broad audit or ask to narrow an already defined scope; go deeper when the user asks.

When auditing EUDI Wallet or relying-party register code, use [EUDI sources and context](#eudi-sources-and-solution-context) for the repository, file register, domain caveats, and solution context.

1. **Lock the latest authoritative sources.** Before comparing, resolve the latest applicable version of each independent specification source, following its publisher's version policy. For documents and annexes in the same repository, use one resolved commit SHA; lock other repositories and standards independently. Open with each specification's version, SHA or other immutable identifier, date, document version, clickable permalink, local code SHA and affected apps. Report sources or versions you cannot verify. Never use stale copies or moving `main` evidence. For non-GitHub sources, cite the exact version, date, section/page and path or URL.
2. **Read what the scope requires.** Check the relevant requirements, definitions, conditions, notes and normative annexes in their context, including types, cardinality and serialized names where applicable. Read more when needed to interpret the rule or resolve a conflict. Cite conflicting prose, tables, diagrams and annexes; do not assume annex precedence.

## Work

### Trace and classify requirements

3. **Trace the governed behavior.** Follow each checked requirement through the relevant code and contract boundaries far enough to establish what the governed interface accepts or produces. Check concrete types and mappings where they affect the result. Distinguish legacy contracts, separate APIs and explicit deferrals.
4. **Describe the state.** Distinguish verified compliance, partial support, confirmed deviations and unclear cases. Describe significant gaps and their consequences; do not equate implementation effort with severity. Separate mandatory `SHALL`/`MUST` from advisory `SHOULD` and optional `MAY`. Only mandatory requirements can be violated. Apply the [evidence threshold](#evidence-threshold-for-deviations).
5. **Prioritize findings.** Consider normative strength, interoperability, security, compliance risk and delivery dependencies. For confirmed deviations, classify implementation impact below. State the sort rule, explain differences from impact order and identify coordinated releases when relevant.

## Verify

### Verify and challenge findings

6. **Verify claims directly.** Filenames and matches alone are insufficient. Read the code. Where possible, confirm with a representative response, serialization test or existing test at the governed boundary. Distinguish observed behavior from inferences and assumptions; describe unverified consequences as risks, not established facts. State what each check verifies and its relevant limits. Report coverage and limits, unread code, missing standards and consequences. Distinguish deviations, recommendations, optional features and uncertainty. Separate performed checks from proposed checks.
7. **Seek contrary evidence.** Test each candidate against public types, mappers, translation layers, cardinality, language rules and permissive sources. If counterevidence remains unresolved, use `Unclear`.

### Evidence threshold for deviations

Assign a change impact level only to confirmed deviations. A deviation is confirmed only when all of these hold:

- The requirement is verified and cited at its exact defining location, and no other applicable normative source conflicts with it on that point.
- You can show a concrete counterexample: specific input, stored data, or a response that the current code accepts or produces and that breaks the requirement. If the specification requires a check itself, direct evidence that the responsible path lacks the check can establish the deviation.
- You traced the relevant behavior through the real path to the interface or check the requirement governs, using the concrete types and mappings needed to establish the finding.

Otherwise report `Unclear` (or `Partial support` when part of the requirement is verifiably met), and name the smallest check that could confirm or rule out a deviation. In particular:

- **Missing enforcement or validation** is a risk, not a deviation by itself. Report it as a deviation only when the specification requires the check itself, or when you can show that non-compliant data actually reaches the governed output.
- **Contradictory sources** (prose, tables, JSON Schema, OpenAPI, or annexes) make the item `Unclear` until the specification owner clarifies them.
- **Unknown operational routines** (manual review, registration processes, or data outside the codebase) make the item `Unclear`; name the routine to verify.
- **Assumed semantics** — such as assuming one URI per language when the specification allows one URI to cover several languages — must come from the specification text, not from expectation.

### Source evidence

Anchor every response and every requirement claim directly to the target specification and exact location so the reader can jump straight to the source:

- At the top of the response, list each audited specification with its locked version/SHA, commit date, document version, and a clickable permalink to the document (or audited section).
- For every requirement claim, include the specification and chapter/requirement number, a short verbatim quote, and a clickable permalink to the exact line or smallest range that defines the rule in the locked version. Link to the normative sentence, table row, or schema constraint, not a heading or a mention of the field. If the rule depends on a definition or condition elsewhere, link to that location as well. If normative sources conflict, cite the defining lines separately for each source.
- For GitHub Markdown files, add `?plain=1` before the line anchor (`?plain=1#L291`). For YAML, JSON, or code files, use `#L291` or `#L120-L135`. Never wrap links in backticks, never link to `main`, and never rely on a chapter-only anchor when line anchors are available.
- If the source does not support line anchors, cite the exact clause, table, or page in the locked version and say that a line link is unavailable. For local-only sources, give the verified path and line. If you cannot verify the defining passage, mark the finding as unclear rather than substituting a document link as evidence.
- For code evidence, cite verified `file:line` locations from files you actually read.
- Expand abbreviations on first use, keep procedure descriptions faithful to the sources, and mark example usage conditions as examples.

Use available read or GitHub tools to verify each source's version, SHA and line numbers; never fabricate them. When the publisher uses `main` as its latest authoritative version, resolve the repository HEAD (not a single-file commit) before fetching files, preferring `gh api` over unauthenticated `curl`:

```sh
SHA=$(gh api repos/<owner>/<repo>/commits/main --jq .sha)
# Fallback without gh: curl -fsSL "https://api.github.com/repos/<owner>/<repo>/commits/main"
curl -fsSL "https://raw.githubusercontent.com/<owner>/<repo>/$SHA/<path>" -o /tmp/spec.md
rg -n "SHALL be open for public access" /tmp/spec.md
```

Remove temporary files in `/tmp` when the audit finishes.

### Deviation impact scale

| Change impact | Criterion |
|---|---|
| **🔴 High** | Changes the domain model or public contract, ripples to consumers, or requires data migration. |
| **🟡 Medium** | New fields or one isolated layer, such as an API wrapper, access boundary, or single endpoint. Existing core structure remains intact. |
| **🟢 Low** | Configuration, constants, or naming only. No model change, no new user input, and no consumer impact. |

Pair each color with its text label, translated to the report language. These levels describe the scope of the change, not the severity of the deviation or its delivery priority. Order the overview by priority and group detailed findings by change impact. Show `Partial support` and `Unclear` as uncolored statuses, without assigning them an impact level.

## Output

Match the user's language by default. Always open with the audited specification(s), locked version/SHA, and clickable links to the spec location(s).

- **Any compliance audit of code against a specification** (including scoped feature or endpoint checks such as `intendedUse`): use the [compliance report format](#compliance-report-format), scaled to the scope and evidence. Deliver the report in chat by default; save to a separate Markdown file outside project code only when the user asks for a file.
- **Spec-only lookup questions without code auditing** (or when the user explicitly requests a brief summary): answer concisely in paragraphs or bullets with the clickable spec link, verbatim quote, and any uncertainty.

## EUDI sources and solution context

### Source repository and version resolution

EUDI Wallet technical specifications live in `eu-digital-identity-wallet/eudi-doc-standards-and-technical-specifications`.

Entry points for orientation only (never cite moving `main` URLs as evidence):
- [Repository tree (`main`)](https://github.com/eu-digital-identity-wallet/eudi-doc-standards-and-technical-specifications/tree/main)
- [Technical specifications overview (`docs/technical-specifications/README.md`)](https://github.com/eu-digital-identity-wallet/eudi-doc-standards-and-technical-specifications/blob/main/docs/technical-specifications/README.md)

Apply the locked snapshot from [Resolve the specification and scope](#resolve-the-specification-and-scope) to the overview, selected specifications, relative links, and annexes. Read each document's version table before reporting its version.

Reading caveats:
- A truncated web view is not a full read; fetch the complete raw file at the locked SHA.
- JSON annexes can be UTF-16 encoded. Decode them properly rather than assuming content is missing.
- Annexes can contain errors or lag behind the primary text; report discrepancies explicitly.

### Specification register

Paths below are relative to `docs/technical-specifications/`. Verify paths against `docs/technical-specifications/README.md` at the resolved SHA in case documents were renamed, split, or added.

| Spec | File | Covers |
|---|---|---|
| TS2 | `ts2-notification-publication-provider-information.md` | `Provider`/`LegalEntity` types inherited by TS5 |
| TS5 | `ts5-common-formats-and-api-for-rp-registration-information.md` | Relying-party data model and registrar API |
| TS5 API | `api/ts5-openapi31-registrar-api.yml` | Normative OpenAPI specification (annex A.2) |
| TS5 schema | `api/ts5-json-common-rp-data-model.json` | Normative JSON Schema (annex A.1) |
| TS6 | `ts6-common-set-of-rp-information-to-be-registered.md` | Minimum registration data set |
| TS7 | `ts7-common-interface-for-data-deletion-request.md` | Data deletion requests |
| TS8 | `ts8-common-interface-for-reporting-of-wrp-to-dpa.md` | Reporting relying parties to data protection authorities |
| TS11 | `ts11-interfaces-and-formats-for-catalogue-of-attributes-and-catalogue-of-schemes.md` | Attestation and attribute catalogs |

| Question | Start here | Read next if needed |
|---|---|---|
| Party, service, roles, contact, description, and `IntendedUse` | TS5 | TS2 for inherited `LegalEntity`/`Provider` data; TS6 for the registration data set |
| Registrar API, public read methods, and signed responses | TS5 and its normative API/schema annexes | Signature and certificate standards referenced in the text |
| Provider publication and registrar information | TS2 and its annexes | TS5 for registered relying parties |
| Attestation catalog, attributes, schema, and rules | TS11 and its annexes | TS5 for `providesAttestations` and requested credentials |
| Deletion requests and DPA complaints | TS7 and TS8, in that order | TS5 for registered contact information |
| Trust mark, WUA, ZKP, wallet-to-wallet, export, or payment | TS1, TS3, TS4/13/14, TS9, TS10, or TS12 respectively | Follow the document's normative references |

### Domain caveats

- Do not assume a relying-party register lookup occurs on every wallet transaction.
- Do not assume an address or URL alone establishes trust.
- Internal V2 contracts and the public `/wrp` interface can use separate types and field names for the same data. Evaluate TS5 against the public response, and read the public type and mapper rather than a same-named internal class.
- An attestation catalog, an issuer's OID4VCI metadata, and a published attestation schema are distinct artifacts — do not conflate them.
- A JSON Schema permitting a structure does not establish the domain requirement or how clients actually use it.
- For certificates, signatures, and trust lists, this specification repository alone may be insufficient; check referenced ETSI standards, the ARF, and legal acts when the question depends on them, or report them as unverified external dependencies.

### Solution context (`eudi-wallet-no/eudiw-relying-party-register`)

Logical starting points in the codebase:
- `eudiw-rp-register-service`: party/service model, registration, persistence, and API.
- `eudiw-rp-register-admin`: administration and self-service.
- `eudiw-rp-register-lookup-web`: public view and lookup.
- `eudiw-credential-registry`: collection and compilation of issuer metadata.
- `eudiw-ca-service` and `eudiw-trustlist-service`: certificates and trust lists.

This list is a navigation map, not evidence of current behavior or compliance. Read project instructions and actual code before claiming support or a deviation. The V1 contract and the TS5 model are separate surfaces — do not assume V1 must expose TS5 fields. Take task-specific deferrals (such as `IntendedUse` or intermediaries) from the user's instructions rather than treating them as permanent product rules.

## Compliance report format

Use this simple structure, scaled to the scope. Translate headings and categories into the user's language.

1. **Scope and conclusion:** Locked specification versions and links, local code SHA, apps and their roles, main conclusion, and exclusions.
2. **Overview:** One row per finding, ordered by priority, with requirement strength, status or change impact, a direct specification link, and next step. State the sort rule and describe significant gaps and their consequences.
3. **Verified compliance:** Summarize requirements verified as met, with specification links, code locations and checks performed. Say if none were verified.
4. **Findings:** Group confirmed deviations under **🔴 High**, **🟡 Medium**, and **🟢 Low** change impact, in descending order. Put **Partial support** and **Unclear** in separate, uncolored groups. Omit empty finding groups. Preserve the overview's numbering and relative priority within each group; impact is not severity.
5. **Recommendation and uncertainty:** Identify findings to handle together or defer, checks performed versus recommended, and material gaps in code, tests, migrations, or external sources and their effect on the conclusion.

Make each finding self-contained: identify the requirement and its conditions, affected actors and interfaces, observed behavior, evidence and verification, consequences, and action or clarification needed. For confirmed deviations, include the counterexample or missing required check and relevant contrary evidence. For partial or unclear cases, identify what is verified and what would settle the question. Cite conflicting sources separately. Show the traced flow when useful; use concise tables or bullets and titles that do not claim more than the evidence supports.
