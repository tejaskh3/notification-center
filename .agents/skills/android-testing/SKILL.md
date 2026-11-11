---
name: android-testing
description: >
  Write or review Android coroutine and Compose tests in Distraction Manager. Covers
  test schedulers, semantics, selecting the smallest test that proves behavior, and
  deterministic clocks and animations.
---

# Android Testing

For a regression, demonstrate that the test fails for the expected reason before fixing the behavior when practical. Use the test tier in the build plan. JVM and Compose tests cannot prove physical notification behavior. For scaffolding the test infrastructure, see Google's [testing-setup skill](https://github.com/android/skills/tree/main/testing/testing-setup).

## Compose test v2 APIs run on `StandardTestDispatcher`

The v2 entry points — `androidx.compose.ui.test.junit4.v2.createComposeRule` / `createAndroidComposeRule` and `androidx.compose.ui.test.v2.runComposeUiTest` — use `StandardTestDispatcher` (matching `kotlinx.coroutines.test.runTest`). The same-named v1 functions in `androidx.compose.ui.test.junit4` / `androidx.compose.ui.test` are deprecated and stay on `UnconfinedTestDispatcher`, so the import decides the behaviour. Use v2 for new tests. When moving a test to v2, a `LaunchedEffect` that ran eagerly under v1 may need `mainClock.advanceTimeBy(0)` / `runCurrent()` to drain queued work. Check which packages the project's Compose version ships before relying on either.

**Two-schedulers trap** (the one coroutine-test gotcha worth stating): a `MainDispatcherRule`'s `TestDispatcher` and the dispatcher `runTest { }` creates have **separate** `TestCoroutineScheduler`s. Pass `mainRule.dispatcher` into `runTest(mainRule.dispatcher)` so `Dispatchers.Main` and the test body share one — otherwise `advanceUntilIdle()` flushes only one and assertions race the ViewModel.

## Semantics first, `testTag` as fallback

Prefer user-visible semantics over `testTag` — real users and screen readers see semantics; `testTag` is invisible to everyone except tests. Selector priority: (1) `onNodeWithText`; (2) `onNodeWithContentDescription`; (3) role/state matchers (`hasClickAction()`, `isSelected()`, `isFocused()`, `isEnabled()`); (4) `onNodeWithTag` **only** when there's no stable user-visible text or it's duplicated/ambiguous (lists of identical rows, per-locale copy, multiple instances). A text assertion survives refactors and exercises accessibility; a `testTag` assertion breaks the moment the tag changes and misses the user-facing regression.

*(Counterview worth knowing: [skydoves/android-testing-skills](https://github.com/skydoves/android-testing-skills) argues tag-first for i18n robustness, backed by androidx/material3's own 1825 : 424 : 46 `testTag` : `onNodeWithText` : `onNodeWithContentDescription` ratio. Defensible if you have separate accessibility coverage; this skill defaults to semantics-first because it catches a class of bugs `testTag` never can.)*

## Callbacks as test surfaces

A composable's contract is "render state, emit callbacks" — test exactly that; don't route the assertion through a ViewModel mock.

```kotlin
@Test fun tappingArticleRowInvokesOnArticleClickWithId() {
    var clickedId: String? = null
    composeTestRule.setContent { ArticleRow(Article(id = "42", title = "Hello"), onArticleClick = { clickedId = it }) }
    composeTestRule.onNodeWithText("Hello").performClick()
    assertEquals("42", clickedId)
}
```

## Choosing the test shape — the smallest contract that proves the behaviour

| Proving | Shape |
|---|---|
| Text rendered, conditional content, loading/error branches, callback wiring | Plain UI Compose test (state + callbacks, no graph) |
| Focus navigation, keyboard, TV/D-pad | Compose test with `performKeyInput` + `assertIsFocused()` (see [upstream focus navigation reference](https://github.com/rcosteira79/android-skills/blob/fa39ae26f224fac45b32280f66ac839ae57b4c64/plugins/android-skills/skills/compose/references/focus-navigation.md)) |
| Visual contract semantics can't prove — spacing, themed colour, typography, elevation, gradients, skeletons | Screenshot test, one per meaningful state |
| State holder updates UI correctly | State-holder unit test + ONE wiring smoke test |
| Lifecycle, navigation, or DI integration itself | Integration test (`createAndroidComposeRule`, Hilt rule, real graph) |

**Test clock vs wall clock:** for any Compose-state-observable condition use `mainClock.advanceTimeUntil(ms) { state.value == Done }` (deterministic, fast); use `rule.waitUntil(ms) { … }` only for non-Compose conditions (`Job.isCompleted`, an external counter). Mixing the two in one test is a common flake source. Inside `waitUntil { }` return a Boolean (`onNode(…).isDisplayed()`), or use `waitUntilExactlyOneExists` / `waitUntilDoesNotExist` — a throwing `assertIsDisplayed()` fails the test on the first poll instead of waiting.

**`mainClock.advanceTimeBy(ms)` rounds up to a whole frame (16ms)** — `advanceTimeBy(50)` advances 64ms. Pass `ignoreFrameDuration = true` when an assertion depends on the exact elapsed time.

**Animation tests need `mainClock.autoAdvance = false` set *before* `setContent`** — otherwise the framework's `InfiniteAnimationPolicy` throws `CancellationException` on indeterminate animations, and finite animations finish in one auto-advanced burst with no observable intermediate state. After pausing, drive frames with `advanceTimeByFrame()` (kick-off) then `advanceTimeBy(durationMillis)`.

**Turbine's timeout is wall-clock** — the default 3 seconds ignores `runTest`'s virtual time, so `advanceTimeBy` never trips or avoids it. A slow CI machine can time out a test that virtual time says is instant; pass `test(timeout = …)` when that bites.

**Screenshot determinism:** fixed state data (no current time, random seeds, or remote URLs in the screenshot path); frozen clocks (`Clock.fixed(...)`) and animation progress; a fake image loader for image-heavy screens (Coil 3's test double: `LocalImageLoader provides FakeImageLoader(LocalContext.current)`, or `setContentWithFakeImageLoader { … }`); one shot per meaningful state (loading / error / success / empty), not one per UI element.
