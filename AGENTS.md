# Distraction Manager

## Project context

- Use the [V1 Build Plan](docs/V1%20Build%20Plan.md) for the current slice and its exit criteria. Use the [PRD](docs/Distraction%20Manager%20PRD.txt), [feature flows](docs/V1%20Feature%20Flows.md), and [product decisions](docs/V1%20Product%20Decisions.md) for behavior. The [HLD](docs/V1%20HLD.md) and [LLD](docs/V1%20LLD.md) describe the proposed implementation. Preserve approved choices and check the plan for review findings and proposals that affect the slice.
- Start with the notification feasibility spike. Keep its capture allowlisted to the synthetic source. Production holding depends on the device gate and the capture review findings in the build plan.
- For Android/Kotlin implementation or review, use [notification-center-kotlin](.agents/skills/notification-center-kotlin/SKILL.md).
- Use the project-local [android-debugging](.agents/skills/android-debugging/SKILL.md), [kotlin-coroutines](.agents/skills/kotlin-coroutines/SKILL.md), and [android-testing](.agents/skills/android-testing/SKILL.md) skills for targeted help. These are adapted from [rcosteira79/android-skills at fa39ae2](https://github.com/rcosteira79/android-skills/tree/fa39ae26f224fac45b32280f66ac839ae57b4c64), with the [upstream MIT license](.agents/skills/LICENSE.android-skills).

## Working agreements

- Keep the diff scoped to the requested behavior. Reuse existing code with the right semantics. Add a helper, interface, dependency, or Gradle module when it solves a concrete problem in the slice.
- Follow the official Kotlin conventions and the repository formatter once configured. Prefer explicit domain names, straightforward control flow, and immutable state. Document why a boundary or fallback exists when the code alone cannot explain it.
- Keep rule precedence and time calculations in pure Kotlin. Keep Android types and callbacks at the platform boundary, Room writes in the data layer, and Compose focused on rendering state and emitting actions.
- Keep V1 local. No accounts, telemetry, ads, crash uploads, or INTERNET permission in the release manifest. Use synthetic or sanitized fixtures. Keep notification content, identities, and usage details out of logs and test artifacts.

## Branches and pull requests

- All code reaches `main` through a pull request. Never commit directly to `main`, push directly to it, or bypass the PR workflow.
- Organize short-lived feature branches by module or work area. Start each independent feature from current `origin/main` and use names such as `capture/feasibility-spike` or `inbox/search`. Keep each PR to one reviewable feature or implementation slice. Split larger changes at working, testable boundaries and call out dependencies between PRs.
- Implement the slice, run the relevant checks, and review the final PR diff against its base. Fix actionable findings and rerun affected checks before handing the PR to Tejas. Include the PR link, scope, checks run, and any pending device validation or dependencies.
- Every PR must pass its applicable tests and CI checks on the final revision before merge. Verify each changed behavior through its normal entry point and add or update regression coverage when existing tests miss it. For docs-only changes, verify the changed links, commands, or examples as applicable.
- Keep a PR in draft or explicitly mark it blocked if a required check fails or cannot run, including real-device checks required by the build plan. Report what is missing and what is needed to run it. After changes to the PR, rerun the affected checks before marking it ready.
- Tejas makes the merge decision and merges the PR. Leave the PR open for that handoff. After confirming it was merged, delete its completed feature branch locally and remotely if no open PR still depends on it. For abandoned work, close the PR and clean up its branch once confirmed safe. Preserve the PR record.

## Code review rules

- Flag any path that can request dismissal before the notification is committed, on an evaluation/save failure, or when the current Android notification generation cannot be established. Safety applies to the entire notification that Android would remove.
- Flag changes that weaken digest slot or item uniqueness, move posting before a durable claim, or let failed or ambiguous dismissal be counted as confirmed. Use the build plan for proposed digest eligibility and clock behavior.
- Flag state transitions that lose the only accessible copy, discard an inbox item on failed handoff, or leave old work able to post after a reset.

## Verification

- Run the affected Gradle wrapper tasks once the scaffold exists. Use JVM tests for rule precedence and calendar logic, Android instrumentation for Room and platform boundaries, and real devices for interruption behavior, OEM recovery and device transfer.
- During scaffolding, wire Android Lint and one Kotlin formatting check into CI along with the available tests. Use the existing Gradle tasks once defined. Report skipped checks and device coverage explicitly.
