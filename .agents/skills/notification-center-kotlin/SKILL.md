---
name: notification-center-kotlin
description: Implement or review native Kotlin, Compose, Room, and Android background work in the Distraction Manager repository. Use for production code, the notification spike, targeted refactors, and regression tests. Pure product writing is outside its scope.
---

# Maintainable Kotlin for Distraction Manager

## Trace the behavior

1. Read the applicable slice in `docs/V1 Build Plan.md`, then follow the feature's actual entry point through policy, persistence, and platform effects. Check the product decisions for approval status. In the spike, keep the end-to-end path small and inspectable.
2. Identify what owns the state and where work can fail, be retried, or race. Keep the state change with its durable owner. If a database transaction and an Android call cannot be atomic, describe the failure on each side and cover the relevant regression.
3. Implement the smallest complete change. Keep the existing behavior for callers, persisted data, and unsupported inputs unless the slice changes it.

## Choose the straightforward pattern

- **Kotlin.** Name values for their meaning. Prefer `val`, a guard clause for early exit, and an exhaustive `when` for finite decisions. Use a named local when an intermediate result matters. Use a regular loop when side effects or early exits would be harder to follow in a collection chain. Introduce an enum or sealed result when callers must distinguish outcomes such as held, pass-through, and uncertain. Keep straightforward data as data.
- **Boundaries.** Keep notification normalization in the Android adapter, precedence in the pure evaluator, and capture/digest state changes in their owning repository or coordinator. Keep one source of truth. Use an interface at a real platform or test boundary such as the clock or notification poster. A class that only forwards a single call or a new module for each screen adds indirection without clarifying ownership.
- **Compose.** Keep ephemeral UI state local and hoist shared screen state to the owner. Expose immutable screen state from the ViewModel, collect it with lifecycle awareness, and pass UI actions back as callbacks. Perform writes and platform effects through the owner or a deliberate effect, never during composition.
- **Coroutines and Room.** Use an owned scope and make blocking work main-safe. Preserve coroutine cancellation when handling expected failures. Inject time or dispatchers where deterministic tests need them. Keep short transactions for multi-row invariants and leave external side effects outside those transactions. Persist uniqueness and retry state in Room when they must survive process death.

## Review the diff and verify

- Read the happy path from the actual entry point, then follow the failure, cancellation and retry paths that apply. Check for competing writers, duplicate effects, nullable or unavailable Android data, and old persisted state.
- Look for duplicated policy, pass-through wrappers, opaque chained expressions, magic timing values, mutable UI state leaking across layers, and comments that narrate code. Simplify where it makes behavior easier to see. Keep explicit checks that protect a real invariant.
- Use a small fake at the Android boundary for JVM tests. Use real Room on Android for FTS, migrations and transaction/uniqueness behavior. Use device observations for OS and OEM behavior. Run the relevant Gradle test and lint tasks that exist and distinguish measured results from pending checks.

## References

- Naming and layout. [Kotlin coding conventions](https://kotlinlang.org/docs/coding-conventions.html)
- State ownership and layering. [Android architecture recommendations](https://developer.android.com/topic/architecture/recommendations), [Compose state hoisting](https://developer.android.com/develop/ui/compose/state-hoisting), [Now in Android sample](https://github.com/android/nowinandroid)
- Concurrency. [Android coroutine best practices](https://developer.android.com/kotlin/coroutines/coroutines-best-practices)
- Automated checks. [Android Lint](https://developer.android.com/studio/write/lint), [Kotlin code quality tools](https://kotlinlang.org/docs/jvm-code-analysis.html)
