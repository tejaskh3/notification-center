# Distraction Manager V1 build plan

```mermaid
flowchart TD
    A["M0 · Scaffold and synthetic notification source"] --> B{"M0 · Pixel and budget OEM feasibility gate"}
    A --> C["M1 · Review decisions, fixtures and pure Kotlin test setup"]
    B --> D["M2 · Production capture, safety, inbox and setup"]
    C --> D
    D --> E["M3 · Focus, digest eligibility and slot ledger"]
    D --> F["M4 · WhatsApp and commerce"]
    D --> G["M5 · Usage, notification insights and weekly share"]
    A --> H["M6 · Export and release privacy design"]
    D --> H
    E --> I{"M7 · Signed builds and real-device release matrix"}
    F --> I
    G --> I
    H --> I
    I --> J{"M7 · Two-week pilot and release decision"}
    classDef gate fill:#fff1d6,stroke:#a15c00,color:#342000
    class B,I,J gate
```

The critical path is the feasibility gate, production capture, integration, and release evidence. Focus/digest, source-specific rules, insights/share, and privacy work can proceed in parallel after their relevant contracts stabilize. Production hold depends on the first physical-device gate. Source-specific enablement, posting reliability, and OEM data transfer each require their own real-device evidence before release.

## Execution checklist

Work down the first unblocked item. When an item needs a device, a product decision, or external access, record that dependency and continue another ready item. Review and run the relevant local checks for each slice. Record passing evidence and unresolved gates before moving on.

| State | Work item | Evidence or next action |
| --- | --- | --- |
| Done | M0 scaffold, synthetic source, and debug manager | Both APKs build. [Emulator and Samsung results](Android%20Setup.md) cover Instant, Hold, both failures, and permission recovery. |
| Done | M0 Samsung same-key and screen-off checks | Instant kept the key active. Screen-off Hold saved and removed the alert. |
| Done | M0 controlled same-key replacement between save and cancel | On Samsung, the older cancellation was skipped and the replacement was saved before its own request. [Device evidence](Android%20Setup.md). |
| Device-dependent | M0 remaining physical validation | Samsung only for now. Pixel availability, physical sound/vibration and heads-up/lock-screen observations, plus reboot and OEM power restrictions remain open. Production holding remains disabled. |
| Done | M1 whole-notification JVM policy | Eight tests cover protected evidence anywhere in the alert, group summaries, and unreadable content from credible sensitive sources. |
| Done | M1 Android evidence adapter and synthetic fixtures | Instrumented checks cover structured metadata, redacted SMS fixtures, older protected messages, malformed payloads, and group summaries. |
| Done | M1 initial visible safety text evidence | Match explicit English verification labels near a standalone numeric code and declarative rupee account receipts. A synthetic debit receipt with cashback bypassed Focus without commerce opt-in. Missing or unrecognized text remains inconclusive. |
| Done | M1 Android default SMS role evidence | Resolve the current profile’s default SMS app with a scoped Android query and keep unreadable content visible. |
| Ready | M1 other verified source/channel evidence | Add credible source or channel cues for bank, ride and other sensitive alerts from sanitized fixtures. Keep production capture disabled. |
| Done | M1 dismissal evidence contract | Separate correlated, unmatched and other removals. V1 digest eligibility requires independent proof that this app removed the alert. Correlation alone cannot contribute to the digest or confirmed holds. |
| Done | M1 calendar slot normalization | Resolve skipped and repeated minutes, coalesce aliases, and suppress an occurrence with a terminal alias. The planner is pure Kotlin and unwired. |
| Done | M1 pure cutoff revision policy | Select the revision effective at the cutoff inside a trusted clock epoch. Skip uncertain cutoffs after rollback. |
| Done | M1 clock checkpoint transitions | Compare elapsed and wall time, start a new epoch on discontinuity, and retain the trusted cutoff boundary. |
| Done | M1 persist the clock checkpoint and Focus baseline | Room commits the reading, epoch, and carried-forward revision together. Samsung instrumentation verified database reopen and transaction rollback. Android clock sampling and worker integration remain separate. |
| Done | M2 Room inbox foundation | Persist each scoped generation once and preserve read, handled, history and retention state. Verified on Samsung including the schema migration. |
| Done | M2 manual inbox UI and search | API 36 emulator verified onboarding, scoped Room search, read/clear and restart. Samsung storage tests verified FTS migration and retention. |
| Done | M2 per-app rules, Pause and source handoff | API 36 emulator verified profile-scoped rules, restart, app-group browsing, and scoped clear. Samsung verified Pause through force-stop and early resume, and accepted source launch before recording history. |
| Done | M2 opt-in notification observation | API 36 emulator verified default-off behavior, active notification baseline, a new observed count, same-key update deduplication, and opt-out. Production stores daily aggregate counts. |
| Device-dependent | M2 production holding | Holding needs the M0 physical evidence and generation safety contract. Source/profile observation fixtures and synthetic Room save-before-display checks passed on Samsung. |
| Done | M3 atomic digest ledger | Resolve each nominal alias once and claim each item at most once. The claim transaction requires a durable, independently confirmed removal for the exact saved row and a recorded ordinary Batch hold. Room v11 leaves the hold kind unset on upgrades. Existing Inbox rows and ledger history stay available. Production has no writer for independent removal evidence, and release posting remains disabled. |
| In progress | M3 Focus calendar and dispatch | Samsung verified the Focus editor and exact-cutoff revisions. Debug WorkManager reconciliation covers app resume, schedule and Pause edits, reboot, and clock and time-zone changes. API 28 and 36 verified an automatic WorkManager retry after a SQLite rollback and both process-death boundaries. A kill after claim and before post preserves the unread Inbox item. A kill after Android accepts the post leaves the summary visible. Removing that summary and retrying does not replay the slot or reuse the item in a later slot. API 36 also verified an actual notification-permission revoke and grant. After recovery, the overdue slot resolved without an item claim and the next future slot posted the unread backlog once. Automatic release posting stays disabled under the confirmed-removal decision. |
| In progress | M4 source rules | Commerce opt-in is profile-scoped and was verified on API 36. Saved Inbox items from opted-in sources offer “This was important” to review and save an exact transaction phrase, removable in App rules. Commerce and verified-chat policies have synthetic JVM fixtures. Sanitized real-source parsing and physical-app evidence remain open. |
| In progress | M5 usage and weekly share | Insights displays observed app use, trends, heatmap, device screen-on and unlock proxies. Daily maintenance prunes aggregate history older than the 12-month window, preserving the boundary day across time zones. API 28 verified hidden-app filtering and maintenance scheduling. API 36 verified observed notification totals with usage access denied, and the weekly preview with a test URL. API 28 and 36 verified image delivery to a separate local recipient through Android’s share sheet. A public download URL and independently confirmed held counts are unavailable. |
| In progress | M6 data controls and privacy | API 36 verified Android document save with aggregate-only default, observed notification counts, and optional rules, schedules, and inbox metadata. Optional inbox export omits message text and sender names. Full reset and interruption recovery passed. The optimized APK at `fd7bd7c` disables application backup and packages all nine storage-domain exclusions for legacy backup, cloud backup, and device transfer. CI verifies the manifest links to both rule files. A controlled emulator backup and restore trial passed. Physical cloud backup, device transfer, and app-attributed traffic validation remain open. |
| In progress | M7 release validation | CI checks optimized APK size, excludes Internet and notification-posting permissions and debug components, and verifies packaged backup rules. Revision `d4d13c3` passed formatting, debug and release lint, 203 JVM tests and 99 instrumentation tests on Samsung SM-M075F (API 36). The optimized unsigned APK measured 2,876,814 bytes and the locally debug-signed APK measured 2,891,425 bytes. Both passed the APK verifier. The signed build rendered startup on the API 28 emulator and opened Inbox, Insights and the weekly preview on the API 36 emulator. Revision `0199561` also passed Inbox and Insights at 150% font scale on the API 36 emulator. Store signing, the physical device matrix, measured budgets, and the pilot remain open. |

## Sources and decisions

Use the [PRD](Distraction%20Manager%20PRD.txt) for scope, the [feature flows](V1%20Feature%20Flows.md) for entry points, the [decision brief](V1%20Product%20Decisions.md) for approvals, and the [HLD](V1%20HLD.md) and [LLD](V1%20LLD.md) for technical contracts. M1 below carries forward the six findings from the design review in this chat.

- **Approved in the brief** — Credible but unreadable safety alerts pass through. Mention and urgent exceptions apply within Batch groups outside Focus. Explicit Always Allow is available for an app or verified person. Export defaults to aggregates, with an unchecked inbox/history option and preview.
- **V1 baseline** — Holding is opt-in and unconfigured apps use Instant. Save before dismissal and fail open. Batch can contribute once per item to an optional combined digest. Mute stays inbox-only. Focus holds notifications from selected sources. V1 uses local data, with no accounts, telemetry, ads, network SDKs, release INTERNET permission, app blocking, or short-video tracking.
- **Proposed product defaults** — Confirm Focus-held Instant/Batch digest eligibility before implementing that path and omission of hours saved before implementing the card. Other proposed defaults include the detailed local calendar, digest crash and late-slot behavior, dismissal evidence required for a digest, in-app unread count when no launcher badge is possible, WhatsApp confidence criteria, commerce opt-in and conflict handling, weekly coverage criteria, export JSON, backup exclusions, and full setup reset on Delete all. Carry them as proposals in tickets and acceptance criteria.
- **Engineering baseline** — Kotlin, Compose/Material 3, Room/FTS4, Hilt, WorkManager, Vico, Gradle and GitHub Actions as in the HLD. Scaffold with proposed minSdk 28 and the compatible stable toolchain. API 26 remains an open support decision. Recheck the Play target requirement and dependency SDK floors before pinning release settings.

## Ordered milestones

| Milestone | Outcome and handoff |
| --- | --- |
| M0 · Device feasibility | Build a two-APK spike, collect Pixel and budget-OEM results, and decide which behavior can be claimed. |
| M1 · Design review closure | Settle capture and safety invariants before production removal. Settle digest, handoff, badge, and test contracts before their dependent slices. |
| M2 · Core inbox and trust | Deliver access setup and recovery, safe capture, persistent inbox, app modes, explicit Always Allow and Pause. Establish a usable manual-check path. |
| M3 · Focus and digests | Deliver one shared calendar, F9 controls, optional scheduled summaries and durable retry protection. |
| M4 · WhatsApp and commerce | Deliver fixture-supported chat rules and opted-in commerce classification after safety tests pass. |
| M5 · Insights and share | Deliver local usage/notification aggregates, F6 views and the F8 card. |
| M6 · Local data and release privacy | Deliver explicit export, reset, backup exclusions and release artifact checks. Begin the data inventory during M0. |
| M7 · Release validation and pilot | Validate signed artifacts and OEM behavior, then run the pilot and assess release blockers. |

## First-level flow plan

| Flow and entry point | User outcome | Depends on | Acceptance check |
| --- | --- | --- | --- |
| **F1 Inbox** · App icon or digest | Browse by time/app/person, search held text, see reasons, read/clear and open the source. Opened items enter retained history. | F7 listener, F5 safety, M2 Room/FTS and source handoff | Failed save leaves Android alert visible. Read leaves item active and suppresses its digest. Failed handoff keeps item active. Confirm search, scoped clear and 7/30/90-day retention. |
| **F2 Modes and digests** · Onboarding, Settings or inbox shortcut | Choose Instant, Batch or Mute per app. Optionally choose up to four combined slots per day with weekday/weekend profiles. | F1 state, F5 Pause, F9 gate, posting permission/channel | Default Instant passes. Empty slot stays silent. Batch is included once, Mute never. Denied posting preserves backlog for the next future slot after recovery. |
| **F3 WhatsApp and Business** · Observed chat/person or chat settings | Choose supported VIP/group rules, review expandable greetings and opt into phone-number senders. | F1, F5, F2, F9 and real-version metadata fixtures | Verified VIP passes during Focus. Duplicate display names and redacted metadata cannot create identity matches. Batch exceptions work outside Focus. Confident greetings collapse and expand. |
| **F4 Commerce** · App rules or “This was important” | Enable suggested filtering per app and review or remove learned patterns. | F5 safety, F1 correction action, F2 mode, F9 precedence | Debit with “cashback” passes as safety. Clear opted-in promo is muted. Order update follows Focus. Test uncertain overlap and disabled classifier. |
| **F5 Safety, Allow and Pause** · Setup, Settings or held item | Keep essential alerts visible, explicitly allow an app or verified person, and pause for 30 minutes, one hour or until tomorrow. | M1 whole-notification safety contract, F7, rule and pause storage | Credible redacted verification passes. Pause survives restart, stops holds and digests, and leaves the queue for the next future slot. |
| **F6 Insights** · Insights tab and display settings | See today, week/month, per-app and hourly trends, plus local observations and coverage. Hide apps from displayed totals. | Optional usage access, M2 event and dismissal evidence, hourly/daily persistence | Revoking usage access leaves notification counts available. Replayed input does not double count. Coverage gaps are labeled and hidden apps retain their detail. |
| **F7 Setup and recovery** · First launch or status banner | Understand access, choose apps or manual checking, and recover from disabled access or OEM restrictions. | Android settings, listener status, F2 onboarding preferences | Denied or revoked access stops new holds and preserves the existing inbox. Skipping usage works. Manual path never requests posting permission. |
| **F8 Weekly share** · Sunday in-app card | Preview and optionally share dated held counts, top app(s), and a coverage-aware screen-time trend. | F6 aggregates, weekly cutoff and product decision on hours saved | Verify the Sunday boundary, ties, partial coverage, and image with app name/link and aggregate fields only. |
| **F9 Focus** · Schedule settings or active inbox status | Set days and per-app hold or delivery windows, see the active reason and next opening. | F5 priority, M3 calendar, F2 dispatch gates | Instagram holds at 03:59, follows its ordinary rule at 04:00 and holds again at 05:00. Concurrent Sleep wins. Safety and explicit Allow pass throughout. |

## Implementation slices

### M0.1 — Notification feasibility spike

**Prerequisites.** Android SDK, a compatible stable Gradle/AGP/JDK/Kotlin setup, Platform-Tools, and eventually a USB-debuggable Pixel plus one budget target OEM handset. Use at least one Android 15+ handset where available. ADB currently sees no connected device. The scaffold, fixture source and test harness can start now.

**Deliverables.** A debug manager APK and a separate synthetic source APK. Give the source a high-importance channel configured and verified for sound, vibration and heads-up. Restrict the spike listener to the synthetic package. Add explicit Instant and Hold controls, a minimal durable inbox, and debug-only injection for evaluation exception and save rollback. Emit content-free timings for observed callback, durable commit, cancellation request and observed removal, with a trial identifier. Provide a reproducible install/run procedure and result sheet. [ADB](https://developer.android.com/tools/adb) · [Notification channels](https://developer.android.com/develop/ui/views/notifications/channels)

| Physical-device case | Evidence to record on both devices |
| --- | --- |
| Instant baseline, unlocked and locked | Verify the channel actually produces the expected sound, vibration and visual presentation. Record shade state, heads-up/lock-screen visuals, audible sound and vibration independently. |
| Hold, unlocked and locked | Record the same four outcomes and commit-to-cancel ordering. Confirm the held row survives process restart. |
| Injected evaluation failure and save rollback | No cancellation request. Original stays visible. Confirm rollback produced no saved row and use synthetic text only. |
| Reused key, in-place update, rapid repost and source removes its own alert | Record generation and attribution evidence. Check whether a request can remove a newer or unrecorded alert. |
| Disconnect or revoke, then grant/rebind | Original remains visible while capture is inactive. Record reconnect and whether coverage gaps can be detected. |
| Reboot, before/after first unlock, force-stop/relaunch, screen-off and restricted battery | Record listener availability, recovery steps and actual presentation in each state. Exercise default settings before changing OEM restrictions. |

**Exit.** Record device/OS/OEM, APK versions, trial count, channel, lock/power state, timestamps and all four outcomes. If a request can remove unsaved content or an important alert is swallowed, stop production hold and resolve or narrow that path. If Hold reliably clears the shade but sound, vibration or heads-up already occurred, propose inbox and shade management as the V1 behavior and obtain agreement before carrying a quiet-delivery claim or broadening the pilot. Android delivers the listener callback after posting. [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService)

**Same-key replacement after the generation check.** In a disposable API 36 16 KB emulator user, separate synthetic source and listener APKs exercised Android’s public listener API. The listener wrote the first generation to disk and checked that it was the active notification for its key. During a deliberate six-second delay before the cancellation call, the source replaced the alert on the same key. The listener observed the replacement, then canceled using the previously checked key. Android reported removal of the replacement, the key was absent from the active list, and the fixture’s saved file contained only the first generation. The delay isolates the race and does not measure its normal frequency. Production holding remains gated because the key-based request can dismiss a generation that the app has not saved.

**Android 17 listener API review.** The API 36 and 37 SDK stubs expose the same dismissal and removal callback signatures. A listener can request dismissal by key, but cannot condition the request on the saved post time or another generation identifier. The removal callback includes the notification, ranking map and reason. The listener-cancel reason identifies a listener dismissal without identifying the requesting listener. The published API 37.2 and 37.2a changes to this package affect notification ranking. Production holding and independent digest attribution still require a platform contract that closes these gaps. This is an SDK review. The same-key replacement trial above ran on API 36. [Listener reference](https://developer.android.com/reference/android/service/notification/NotificationListenerService) · [API 37 changes](https://developer.android.com/sdk/api_diff/37/changes/android.service.notification.NotificationListenerService) · [API 37.2 changes](https://developer.android.com/sdk/api_diff/37.2-incr/changes/pkg_android.service.notification) · [API 37.2a changes](https://developer.android.com/sdk/api_diff/37.2a-incr/changes/pkg_android.service.notification)

### M1 — Close the design review before affected work

**Prerequisites.** Existing designs and review. Begin writing contracts and fixtures during M0. Use M0 results for cancellation and presentation decisions.

| Finding | Deliverable and test | Must close before |
| --- | --- | --- |
| Whole-notification safety | Define the cancellation unit as the whole Android notification. Scan available relevant messages and credible structured safety cues before canceling. Keep mention/urgent matching scoped to newest body. Test an older verification message with a routine newest message, bundled summaries, sparse/redacted content and a newer generation arriving at cancellation. | M2 production capture |
| Dismissal attribution and digest eligibility | The reason identifies a listener action without naming the actor. Match the outstanding request, generation and live connection for correlation only. Clear outstanding requests on disconnect or restart. Keep failed requests and absent callbacks separate from observed removal. Decide whether correlated removals may contribute to a labeled count or digest before implementing either. | Evidence contract before M2 counters. Eligibility decision before M3 selection. |
| Clock rollback and slot aliases | Define revision-at-cutoff across backward jumps and canonical occurrence conflict rules. Propose a durable planning checkpoint and conservative skip when cutoff history is ambiguous. Propose any terminal alias suppressing a coalesced attempt. Test DST gap alias collisions, consumed/unconsumed overlap, clock rollback followed by edits, and travel/profile changes. | M3 planner and ledger |
| Handoff and intent boundary | Use only the OS-supplied content action on explicit foreground tap with a documented creator/profile policy. Keep same-profile fallback and active item on failure. Use an explicit immutable inbox intent for the digest. Test canceled action, inaccessible profile and missing launchable activity. | M2 open action and M3 posting |
| Unread badge | Agree on in-app count as baseline when launchers lack independent badge support. Verify manual mode posts nothing. Measure supported launcher behavior separately. | M2 badge acceptance and release claims |
| Test boundaries | Assign precedence/calendar to JVM tests, Room/FTS/uniqueness to on-device SQLite tests, lifecycle faults to a separate process driver, system shade to UI automation, and audio/vibration to physical observation. | Harness design and M0/M7 evidence sign-off |

**Exit.** Record agreed contracts or explicitly deferred defaults in their governing decisions and tests before the affected production slice. Keep any proposed behavior unresolved in product-facing acceptance until agreed.

The JVM safety evaluator in `:domain` now covers the whole-notification precedence. Its future Android adapter must distinguish structured safety evidence from message evidence, include every exposed message, and mark unavailable or truncated relevant messages inconclusive. For a credible sensitive source, a routine newest message cannot override unreadable older content. Group summaries stay visible. Continuing to other rules still requires a rule decision, a durable save, and a current-generation check before removal. The evaluator does not classify raw Android notifications or enable production holding.

**Android dismissal attribution.** The public listener cancellation call takes a notification key and returns no result. The removal callback exposes the notification, current ranking, and reason. AOSP validates the calling listener token internally and forwards the reason without the caller identity. A request followed by a matching callback can therefore have the same observable result when another listener wins the race. Reading the active notifications afterward establishes whether the alert is still present. Snoozing also uses a void request and a removal callback, and schedules the notification to return. Android 16 exposes the notification assistant through the system SDK. Under the approved evidence rule, release digest posting still needs a supported confirmation mechanism or a revised product decision. [Android listener API](https://developer.android.com/reference/android/service/notification/NotificationListenerService) · [AOSP cancellation request](https://android.googlesource.com/platform/frameworks/base/+/27ce0cd4e232eda2d8bfde4fe8e45ac1cb3bc883/services/core/java/com/android/server/notification/NotificationManagerService.java#4834) · [AOSP removal callback](https://android.googlesource.com/platform/frameworks/base/+/27ce0cd4e232eda2d8bfde4fe8e45ac1cb3bc883/services/core/java/com/android/server/notification/NotificationManagerService.java#12198) · [Android 16 assistant API](https://android.googlesource.com/platform/frameworks/base/+/android16-release/core/java/android/service/notification/NotificationAssistantService.java#50)

**Android 17 SDK review.** The public notification listener changes from API 36 through 37.2 add conversation-channel deletion, a bundle dismissal reason, and ranking metadata. The dismissal request still takes a key and returns no result. The removal callback still exposes a reason without identifying the listener. Raising the SDK level would leave both the same-key replacement race and the attribution requirement open. [Listener reference](https://developer.android.com/reference/android/service/notification/NotificationListenerService) · [API 37 listener changes](https://developer.android.com/sdk/api_diff/37/changes/android.service.notification.NotificationListenerService) · [API 37.1 changes](https://developer.android.com/sdk/api_diff/37.1/changes/changes-summary) · [API 37.2 notification changes](https://developer.android.com/sdk/api_diff/37.2/changes/pkg_android.service.notification)

### M2 — Core inbox, access and safe holding

| Slice | Prerequisites and deliverables | Tests and exit |
| --- | --- | --- |
| M2.1 · Setup, modes and manual path | M0 scaffold. Build access disclosure, separate grant/connection state, skipped usage, app picker, scoped rules, Instant/Batch/Mute settings, OEM recovery banner and best-effort health work. Leave production removal disabled until M0 and the relevant M1 findings clear. | Denial/revocation, unsupported device/profile, reconnect, manual setup with no digest posting permission request. |
| M2.2 · Capture and durable history | M0 gate, M1 safety/evidence. Build normalization, dedupe and generation checks, rule order, atomic Room writes plus FTS, post-commit dismissal and evidence transitions. Build retention, search, read/clear and history. | Rollback, read/clear races, duplicate/update/repost, whole-alert safety, disconnected listener and 7/30/90-day retention. A physical run shows saved content before removal. |
| M2.3 · Allow, Pause and handoff | M2.2 and M1 handoff/badge. Add app Always Allow, hooks for verified-person matches, timed Pause, source launch fallback and active unread count. | Safety and Allow bypass Focus in evaluator fixtures. Verify pause across restart, correct history only after accepted handoff, failed launch remains active, and no unread-counter notification. |

**Battery recovery handoff.** The locally debug-signed optimized APK from `ff1ff80` matched the installed APK by SHA-256 and passed the release verifier. In fresh emulator users on API 28 and 36 at 200% font scale, the manual setup path led to Access settings. On both versions, the battery recovery guide expanded, opened Distraction Manager’s App info in Android Settings, and stayed expanded after pressing Back. This exercises the generic Android handoff. Manufacturer-specific menus and their effect on listener recovery still need physical-device checks.

**Maintenance listener recovery.** After notification listener access was granted in a fresh API 36 emulator user, the opt-in test used Android’s unbind API and confirmed the grant stayed active. The maintenance worker left the listener disconnected before manual setup. After setup, the same worker reconnected the listener without opening an Activity. Counting stayed off until opt-in. With counting enabled, a second unbind stopped counting and recorded the interruption date. The worker restored the counting session and preserved the date without opening the app. The test launches the production worker as one-time WorkManager work. Periodic timing under physical OEM restrictions remains open. To repeat, grant access in a fresh API 34+ emulator user and run `LocalMaintenanceRecoveryTest` with `-e runMaintenanceListenerRecovery true`.

**Source handoff after process restart.** In a disposable API 36 emulator user, the locally debug-signed optimized APK with the Inbox source identity change opened two seeded synthetic rows after a force-stop and relaunch. For an uninstalled package, Inbox showed the launch error and kept the row in Active. For the installed synthetic source, tapping the row opened the source’s launcher activity. On return, that row appeared in History and was absent from Active. The trial covers launcher fallback after process death. It used seeded rows without live notification actions.

### M3 — Focus calendar and durable digest dispatch

| Slice | Prerequisites and deliverables | Tests and exit |
| --- | --- | --- |
| M3.1 · Shared calendar and F9 UI | M1 clock contract and M2 policy interfaces. Implement local hold/allow windows, overnight start-day attribution, union and overlap precedence, effective revisions, presets and next opening. | Boundary, DST, travel, overlap, closed days and zero-length validation pass on fake clock. Saved edits change live evaluation immediately. |
| M3.2 · Ledger and eligibility | M2 dismissal state, M3.1 and M1 alias/evidence decisions. Add Room claims with unique aliases and per-item membership, nominal cutoff/live gates, next-future resume and provisional late grace. | Verify clock/alias cases, exact cutoff, empty slot, two-worker race, read/open/clear/Pause races, and known posting denial without consuming items. Cover Focus-held ordinary Instant/Batch only after the product decision. |
| M3.3 · Posting and recovery | M3.2. Wire WorkManager, weekday/weekend slots, posting opt-in and channel checks, and the immutable inbox summary. Reconcile after reboot, relaunch and clock/settings changes. | Pre-commit failure retries once. Kill after claim before post produces zero posts and intact inbox. Kill after post and dismiss produces zero retries. Measure late/missed slots under Doze and OEM restrictions before any timing promise. |

**Debug Android posting smoke.** On a synthetic API 33+ device with the debug app and test APK installed, temporarily grant `android.permission.POST_NOTIFICATIONS` to `com.distractionmanager.manager`. Run the following, then revoke the temporary permission. The coordinator loads candidates directly from Room, using the same persisted evidence and eligibility filter as the claim transaction. The API 36 emulator posted one generic count from a synthetic, test-confirmed Room row. Canceling the Android summary and rerunning the same and next slots produced no duplicate, while the item stayed unread. The release APK does not declare the posting permission. This smoke uses a supplied clock and explicit test invocation. WorkManager timing and production removal evidence remain open.

```sh
adb shell am instrument -w -r -e runDigestPostingSmoke true \
  -e class com.distractionmanager.manager.digest.DigestPostingSmokeTest \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

### M4 — Source-specific rule slices

- **M4.1 WhatsApp and Business.** Start synthetic fixtures alongside M1. After M2, wire observed identifiers, VIPs, group modes and Batch exceptions, expandable greetings and opt-in phone-number sender routing. Collect sanitized fixtures from both real variants across duplicate names, renamed groups, DM/group identity, repeated history, captions, stickers and redaction. Exit when each enabled identity/payload behavior has fixture and physical-app evidence. Leave ambiguous chats on broader rules.
- **M4.2 Commerce.** After M2 safety and rule ordering, add pre-tag suggestions, explicit opt-in, editable scoped patterns and the proposed conservative overlap handling. Test recognized debit/OTP versus promo terms, transaction under Focus, and redacted sensitive sources. Exit with source/pattern fixtures and representative real notifications. Unknown or unsupported language patterns follow broader rules.

**Source fixture worksheet.** Use notifications deliberately generated in dedicated test accounts. Record the app variant and version, Android API and device, locale, profile and account aliases, scenario, and expected rule outcome. Keep the original event order. Record whether Android supplied each field, its type, and equality with earlier values. Replace identifiers with consistent per-trial aliases and use synthetic message text. Keep raw device dumps, account and phone identifiers, payment details, and attachment URIs out of the repository. Mark unavailable fields explicitly.

| Trial | Evidence to record | Acceptance |
| --- | --- | --- |
| WhatsApp and WhatsApp Business identity | Direct or group context, group flag, shortcut or conversation identifier, newest-message sender key and whether a sender URI exists. Repeat across duplicate names, rename, direct chat and two groups, and the same app in separate accounts or profiles. | Enable only the source and scope for which the identifier is stable and distinguishes the participants. An ambiguous or redacted identity falls back to broader rules. |
| WhatsApp notification updates and presentation | Ordered message entries, newest entry, repeated history, child and summary flags, hidden preview, mention, captioned media, uncaptioned media or sticker, and whether the direct-chat title has phone-number shape. Use a synthetic phone number to preserve the shape. | Old messages and summaries cannot substitute for newest-message identity. Greeting grouping and the phone-number tray require their own verified evidence. Verify source action after app restart on a physical device. |
| Commerce and safety | Source and channel, category, text-bearing field and type, supported locale, visible versus redacted state, and independently known classification. Include routine promo, recognized debit or verification with promo overlap, redacted sensitive alert, and a transaction during Focus. | Protected alerts stay visible even when they contain promo language. Unclear or unsupported evidence follows the conservative fallback. |

The debug fixture helper reports whether shortcut and last-current-message sender fields are the same, different or unavailable across two observations. API 28 and 36 verified same-key renames, equal-name senders with different keys and absent sender fields. The report contains only these relations. Use the worksheet to record the app version, account and profile scope for each comparison.

The API 36 debug smoke posts two MessagingStyle notifications from the synthetic source APK to the same Android notification key. It renames the sender and group between posts and checks the listener's sanitized output for a matching sender key and shortcut. The synthetic chat notification stays active in Android during the comparison. Run this scenario with the existing `scripts/spike_emulator_smoke.py` on a dedicated emulator.

A synthetic policy test can verify the expected decision for a fixture shape. Release eligibility also requires the real app and version to produce that shape and the physical-app acceptance checks to pass.

### M5 — Insights and share

- **M5.1 Usage and counts.** Develop the usage reducer against fake event streams in parallel with M2. Integrate optional usage access, checkpoint/replay, local hourly/daily aggregates, coverage, 12-month retention and observed notification counts once dismissal evidence is stable. Exit after replay, midnight/DST, travel, access revocation, concurrent foreground apps, hidden app and partial coverage cases pass. Verify usage and unlock availability on real devices.
**Usage access revocation.** In a fresh API 36 emulator user, the locally debug-signed optimized APK from `abf4e48` observed one notification from the separate synthetic source while usage access was granted. The trial revoked only the usage AppOp while the app was in the background. On return, Insights displayed “Usage access is off” and still showed one observed notification. After clearing the synthetic alert, waiting for the removal, and posting again with usage access still off, Insights showed two observed notifications. This verifies continued notification observation with the independent listener grant and counting opt-in in place.

- **M5.2 Views and weekly card.** Add today, trends, details, heatmap and deterministic observations. After the weekly-card scope decision, add the dated Sunday aggregate preview and share image with a temporary URI grant. Exit after complete/partial comparisons, ties, payload inspection, accessibility and real share-sheet handoff pass.

**Weekly image handoff.** On the API 28 and 36 emulators, the locally debug-signed optimized APK from `9b11935` used an example.org download URL. In Insights, choosing Share image and selecting a separate test app in Android’s share sheet delivered an `image/png` send intent with only the stream URI as an extra. The recipient had no Internet permission. It decoded the 1080 × 745 PNG from the content URI, received a security error when opening that URI for writing, and had no persisted URI permission. This verifies the local share boundary. The public download link and store-delivered build still need validation.

### M6 — Data controls and artifact privacy

- **M6.1 Export and reset.** Requires stable schemas and dispatch reset hooks. Implement aggregate-only default, unchecked previewable inbox/history, proposed optional rules/schedules and versioned JSON, and explicit document destination. Implement confirmed delete/reset with worker epoch invalidation and owned summary/cache cleanup. Exit after local/provider export, canceled and failed export, secret omission, reset during capture/dispatch, and restart recovery pass.

**Export cancellation and retry.** On the API 36 emulator, the locally debug-signed optimized APK from `fd7bd7c` returned to Access when Back dismissed the Android document picker. The canceled attempt created no file and showed no success message. Retrying from Access and saving to Downloads produced valid schema-v1 aggregate JSON and showed “Data exported.” Twelve debug instrumentation tests passed across the document contract, aggregate export, and optional sections, including provider denial and stream write and close failures.

**Separate document provider.** The locally debug-signed optimized APK from `93d6ded` exported to a test document provider in a separate app with no Internet permission on API 28 and 36. After selecting the provider in Android’s document picker, canceling created no file and showed no success message. A deliberate write-open failure showed the destination error and left the empty file the provider had created. A retry to a new file showed success and saved valid schema-v1 JSON with only the default aggregate sections. The API 28 export contained one day of aggregates. The API 36 export had no recorded days. [Android document provider](https://developer.android.com/guide/topics/providers/create-document-provider)

- **M6.2 Manifest and transfer controls.** Inventory storage during scaffolding, then apply legacy and current backup exclusions and verify merged manifest and packaged permissions. Audit dependency graph, app-attributed traffic and external handoffs. Exit after synthetic markers are absent on backup restore and real OEM device transfer, including cross-platform transfer if offered, and signed builds have no INTERNET permission or unintended egress.

**Emulator backup evidence.** On API 36, the locally debug-signed optimized APK from `fd7bd7c` had completed manual setup before the trial. With Android Backup Manager enabled and LocalTransport selected, `bmgr backupnow` reported “Backup is not allowed” for Distraction Manager and succeeded for a separate backup-enabled control app containing a synthetic file. After clearing both apps on the emulator, a restore filtered to those two packages restored the control file and left Distraction Manager at first-run setup. This exercised Android's local backup path. Physical cloud backup and OEM transfer still require their own trials.

**Emulator network evidence.** On the connected API 36 emulator, the same optimized APK declared no INTERNET permission. Android's `dumpsys netstats` per-UID BPF counters showed no bytes or packets for Distraction Manager before or after first-run manual setup, Insights permission changes and synthetic usage collection, the weekly preview, and an aggregate JSON export to Downloads. The same counters registered traffic for Chrome during startup. The release runtime dependency graph contained no networking or telemetry SDK. These observations cover traffic attributed to the app UID during the exercised flows.

**Release observation traffic on the emulator.** The locally debug-signed optimized APK from `1558db2` matched the installed APK by SHA-256 and passed the release verifier. In a fresh API 36 emulator user, Android's per-UID BPF counters showed zero received and transmitted bytes and packets before setup and after enabling observation, posting a synthetic notification, and opening Insights. The app UID remained at zero in samples taken every 15 seconds during a 90-second screen-off interval and after force-stop, cold launch, and listener reconnect. Insights showed both synthetic alerts after restart, including the one posted while the screen was off. HTTP requests from Android's shell to a host-local endpoint before and after the trial increased the shell UID's receive and transmit counters. The default network was locally reachable and lacked Android internet validation. The emulator stayed on simulated power during the screen-off interval.

**Samsung network and offline checks.** The locally debug-signed optimized APK from `2824eaa` matched the installed Samsung SM-M075F APK by SHA-256 and passed the release verifier. With an Android-validated default network, the API 36 Samsung reported zero app UID bytes and packets at baseline, after a fresh launch and five seconds in the foreground, and after five seconds in the background. The counter map showed nonzero traffic for other UIDs. The same build opened Inbox, Insights, and the weekly preview on the API 36 emulator with Wi-Fi and mobile data disabled and no default network. This was a short smoke test. Longer physical idle observation, production holding and digest traffic checks, and traffic from external handoff recipients remain open.

**In-app disclosure and Play submission.** The Privacy and data dialog is available on first-run setup and in Access settings. It describes optional Android access, current local processing and storage, user-selected file handoffs, and deletion. Before closed testing, publish the privacy policy at a public URL with a publisher privacy contact and verify the text and Data safety answers against the delivered artifact and its optional flows. Update the in-app disclosure before enabling production holding or automatic digest delivery. [Play User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311) · [Play Data safety](https://support.google.com/googleplay/android-developer/answer/10787469)

The [privacy policy and Play submission draft](V1%20Privacy%20Release%20Draft.md) records the current release behavior and the publisher details needed before publication.

**Privacy policy link recovery.** In fresh API 28 and 36 emulator users, the locally debug-signed optimized APK from `7d40ef4` used a reserved test HTTPS URL. With the available browser disabled in the test user, “Open privacy policy” showed an error and left the disclosure open. After installing a separate receiver without Internet permission, retrying handed Android the exact configured URL, including both query parameters. Returning to the disclosure showed the error cleared. This covers the on-device handoff and retry. Verify the published policy from the store-delivered build.

**Delete all database cleanup.** API 28 and 36 tests verified that reset clears the Inbox search segments, compacts the database, and truncates the WAL. Synthetic markers covered a previously cleared notification in the main file and a saved notification in the WAL. A pinned reader kept WAL cleanup incomplete until a retry. The durable reset marker stays active until cleanup succeeds. This verifies the app-visible database files on the emulators. [SQLite VACUUM](https://sqlite.org/lang_vacuum.html) · [SQLite FTS5 delete-all](https://sqlite.org/fts5.html#the_delete_all_command)

The same release slice passed 17 focused debug instrumentation tests on the Samsung Galaxy A07 (SM-M075F, API 36) across Inbox storage, FTS5 upgrade and rollback, and reset cleanup and retry. These tests used synthetic records.

**Delete all and scheduled maintenance.** In fresh API 28 and 36 emulator users, the locally debug-signed optimized APK from `ca8e255` registered one maintenance job after manual setup. Canceling the Delete all data confirmation kept the original job. Confirming removed the job before any force-stop and returned the app to first-run setup. A cold relaunch kept the job absent, and completing setup again registered one new job with a different scheduler ID. This covers release job cancellation and recreation through the settings UI.

### M7 — Release validation and pilot

**Prerequisites.** M2–M6 exits, signed Play/F-Droid artifacts and a device pool covering Pixel, Xiaomi/Redmi, Vivo, Oppo/Realme and Samsung, including API 28 and Android 15+. Add a device or emulator at the current target OS. Use release artifacts for the final manifest, permission, privacy and regression checks.

**Tests and exit.** Run schema migrations, real-world listener/WorkManager recovery and source-action regressions, backup/restore and transfer, Play disclosure and Data safety checks, accessibility with TalkBack and large text, and the PRD budgets for latency, battery, size, storage and rules/parser coverage. Run the 20–50 tester two-week pilot with voluntary baseline and day 7/14 reports. Record denominators and missing responses. Investigate every credible important-alert miss before expansion. Keep aggregate Play Console retention separate from pilot feedback. Record the final go/no-go decision and known device limitations.

The [pilot run sheet](V1%20Pilot.md) contains participant prompts, reporting denominators, and the important-alert triage steps.

The [contribution guide](CONTRIBUTING.md) covers development checks and links to the detector issue template for sanitized reports.

**Release regression and timed Pause.** Revision `3bdf996` passed JVM tests, formatting, debug and release lint, and APK and bundle verification. The Android 9 and Android 16 emulator suites reported no failures across 195 and 196 discovered tests respectively, with opt-in fixtures skipped in the default run. In a fresh Android 16 emulator user, the locally debug-signed optimized APK completed setup and started a 30-minute pause. The Android wall clock advanced by two hours. After force-stop and relaunch in the same boot, Access still offered Resume now. Tapping it restored the pause choices. The trial restored the emulator clock and removed the test user. Physical clock-change and reboot checks remain open.

**Android 17 emulator.** Bundletool selected the base, ARM64 and English split APKs for the 4 KB AOSP emulator. The locally signed splits totaled 3,940,475 bytes and passed signature, permission, backup and native alignment checks. The installed build completed manual setup and opened Inbox, Insights and Weekly summary. The default Android 17 debug run initially failed because the transitive Espresso version used an unavailable input API. The instrumentation APK now uses Espresso 3.7.0. [AndroidX Test release notes](https://developer.android.com/jetpack/androidx/releases/test#espresso_370)

**Android 17 release notification counting.** A disposable emulator user ran the locally signed optimized APK from `a60f532` alongside the separate synthetic source. With listener access connected, posting while counting was off left Insights without data. After opt-in, an update to the already active key still left Insights without data. A fresh alert on a second key raised the observed total to one. After opt-out and a force-stop and relaunch, another source alert left the total at one. An earlier same-key clear-and-repost trial did not produce the expected count, so the positive case used a separate key. In a follow-up using an uninterrupted listener session, the source canceled the alert and the notification list confirmed the key was absent before repost. The repost on that same key then increased the total from zero to one. A subsequent post after opt-out and restart left the total unchanged. The source posted only synthetic content, and the trial user was removed.

**In-place release update.** A disposable Android 17 user installed the locally signed optimized APK at version code 1, completed manual setup, and started a 30-minute pause. Android accepted version code 2 from the configurable distribution build using the same local signing key. The app reopened in its configured state and retained the active pause. Early resume succeeded. This covers a local package update and saved setup and Pause state. The store-delivered upgrade still needs verification.

**Optimized setup, pause and reset.** Revision `c076560` produced an optimized APK and AAB that passed artifact verification. The locally debug-signed APK was 7,430,179 bytes, and the APK installed on each emulator matched the verified file by SHA-256. Fresh Android 9 and Android 16 users completed manual setup, started a 30-minute pause, force-stopped and reopened the app, and resumed early. Both users canceled the first Delete all confirmation and then confirmed deletion. The app returned to onboarding and stayed there after another force-stop and relaunch. The test users were removed. The trial used a local test signer. Store signing and physical-device checks remain open.

**Regression after retention persistence.** At revision `5771875`, the default instrumentation runs reported 188 passes and 14 conditional skips on Android 9, and 190 passes and 13 conditional skips each on Android 16 and 17. The first Android 17 run crashed in Compose during activity teardown. The Pause test passed in isolation and the full Android 17 suite passed when run on its own. Both opt-in retention write tests passed on Android 17, covering lock serialization, stale reset generation, and rollback after a failed write. The optimized APK and AAB passed the artifact verifiers. GitHub did not start the hosted Android job and reported a billing or spending-limit issue. [Hosted run](https://github.com/tejaskh3/notification-center/actions/runs/43377225333)

**Android 17 recovery.** At revision `01ee5f2`, one-time maintenance reconnected the granted listener without opening an activity and resumed opted-in counting. A separate test forced a SQLite counting write to roll back. The listener stayed connected, counting resumed on the next synthetic alert, and the interruption date was preserved. The digest worker retried a rolled-back claim and posted one synthetic summary. Process-death recovery passed before and after posting, preserving the unread Inbox item and restoring the original notification permission. These were opt-in debug checks in disposable users. Periodic OEM recovery and production digest eligibility remain open.

**Opt-in emulator regression.** At revision `3a93e7b`, the WorkManager rollback-and-retry test and the retention write-lock test passed on Android 9 and Android 16 in disposable emulator users. WorkManager posted one synthetic digest after retry and kept the saved item unread. Retention waited for the write lock and rejected a stale reset generation. The live time-zone test on Android 16 updated the open Insights card without a database write. It passed in the owner profile and in three consecutive runs in a fresh secondary profile after waking and unlocking the emulator. An earlier secondary-profile run timed out while waiting for the card to update. The emulator's original time zone was restored. A separate fresh Android 16 user passed the listener recovery test. One-time maintenance reconnected the granted listener after setup and resumed opted-in counting while preserving the interruption date. Another Android 16 user passed the counting write-failure test. A forced SQLite rollback paused counting while the listener stayed connected. The next synthetic alert restored counting and kept the interruption date. The digest process-death script passed both crash boundaries on Android 9 and 16 in disposable users. On Android 16 it restored a denied notification permission after the trial and preserved a pre-existing grant on a second run. [Emulator test commands](Android%20Setup.md#retention-and-live-time-zone-checks)

**Release background scheduling.** The locally debug-signed optimized APK from `4f7d691` registered one WorkManager JobScheduler entry with about 24 hours of initial delay in fresh API 28 and 36 emulator users. Enabling the saved digest schedule and adding a weekday slot left the same job registered. Two foreground resumes and a 35-second background interval left it unchanged. API 28 exposed WorkManager’s force-stop recovery alarm set about ten years ahead. API 36 showed no app alarm in the trial. This checks scheduling after setup and edits. [WorkManager force-stop recovery source](https://android.googlesource.com/platform/frameworks/support/+/refs/heads/androidx-main/work/work-runtime/src/main/java/androidx/work/impl/utils/ForceStopRunnable.java)

**Release maintenance execution.** On API 36, the locally debug-signed optimized APK from `84e2c8f` scheduled `LocalMaintenanceWorker` in a fresh emulator user. The trial stopped the app process without force-stopping the package and seeded synthetic notification-count and usage-window rows on either side of the retention cutoff. It aged only the maintenance record’s WorkManager enqueue time by 25 hours and forced the existing JobScheduler job to run. The worker removed the expired count and window and retained the boundary count and window. WorkManager incremented the original record’s period count and registered its next job about 24 hours out. This tests the release worker and re-enqueue path under a forced trigger. Natural scheduling and physical-device battery use remain open.

**Emulator accessibility.** The API 36 emulator ran the locally debug-signed optimized APK with the Delete all fix. At font scale 2.0, it opened Inbox, Insights, Weekly summary, Access settings and Privacy and data. Android's accessibility tree reported clickable bounds of at least 48 dp in both dimensions for Insights, Access settings, Weekly summary, Back to Insights, Back to inbox and Privacy and data. All six targets measured 53.3 dp in height. TalkBack 16.0 displayed accessibility focus on the Inbox heading and the Back to inbox control. Injected navigation gestures and keyboard shortcuts did not establish a complete screen-reader journey. Spoken output, manual TalkBack navigation and activation, the rest of the touch targets, and physical release-device testing remain open. [Android accessibility testing](https://developer.android.com/guide/topics/ui/accessibility/testing)

**TalkBack navigation on API 36.** A disposable API 36 16 KB emulator user ran the locally debug-signed optimized APK with the export coverage change. Android reported TalkBack 16.0 bound with touch exploration enabled. Emulator touchscreen events exercised TalkBack’s one-finger right swipe and double-tap. The visible focus outline advanced through setup, opened and closed Privacy and data, and activated manual setup. From Inbox, TalkBack focused and opened Insights, activated the notification date chooser, selected Today, and restored focus to the chooser button. In Access settings, it focused and opened Focus schedules and activated New schedule. The emulator ran with audio disabled. Spoken output, complete end-to-end interaction with the editor and export, and physical-device TalkBack still need verification. [TalkBack gestures](https://support.google.com/accessibility/android/answer/6151827) · [Android emulator hardware events](https://developer.android.com/studio/run/emulator-console#fake-hardware-events)

**Bundle install and native alignment.** Bundletool 1.18.3 validated the unsigned release bundle built after the privacy policy link change. It generated locally debug-signed split sets for the API 28 and 36 ARM64 emulators. Each set installed its base, ARM64 and English APKs, then opened Inbox, Insights and Weekly summary. The split files totaled 2,486,395 bytes on API 28 and 3,821,691 bytes on API 36. Bundletool estimated compressed downloads between 1,838,107 and 1,876,941 bytes across supported configurations.

The inspected splits omit INTERNET and POST_NOTIFICATIONS. Both base variants disable backup and package all nine exclusions for legacy backup, cloud backup and device transfer. CI validates the bundle with Bundletool 1.18.3 and requires uncompressed native libraries with `PAGE_ALIGNMENT_16K`. All four native splits passed `zipalign -c -P 16 4`, and all eight libraries had 16 KB ELF load-segment alignment. CI's release APK verifier checks the contents of both packaged backup rule files, runs `zipalign -c -P 16 4`, and checks ELF LOAD alignment for every packaged native library and RELRO page boundaries for the 64-bit libraries in the standalone APK. The split APKs were signed locally with a debug key. Play-delivered and F-Droid artifacts still need their own verification. [Android bundletool](https://developer.android.com/tools/bundletool) · [Android 16 KB page-size checks](https://developer.android.com/guide/practices/page-sizes)

**Delivered APK signing check.** Supply the expected SHA-256 signing certificate fingerprint as the third argument to `scripts/verify_release_apk.sh` for a signed standalone distribution APK. Obtain the fingerprint from the publisher or store's signing record before inspecting the APK. The script verifies the Android signature and exact single signer before checking the APK contents. Use the two-argument form for the unsigned CI artifact. For a device-specific Play split set, run `bash scripts/verify_release_splits.sh AAPT2 SIGNER_SHA256 BASE_APK SPLIT_APK...`. It verifies matching package versions and certificates, rejects duplicate configuration splits and checks native payload alignment. Locally test-signed Bundletool sets passed and installed on API 28 and 36. Signed artifacts from the stores still require verification. [Android apksigner](https://developer.android.com/tools/apksigner#verify-command)

**Play upload bundle signing.** Build the unsigned bundle with `./gradlew :app:bundleRelease`. Use the registered Play upload key to sign a copy. Run `jarsigner -keystore "$UPLOAD_KEYSTORE" -signedjar "$SIGNED_AAB" app/build/outputs/bundle/release/app-release.aab "$UPLOAD_KEY_ALIAS"` and enter the keystore password at the prompt. Then run `bash scripts/verify_release_bundle.sh "$BUNDLETOOL_JAR" "$SIGNED_AAB" "$UPLOAD_CERT_SHA256"` using the expected fingerprint from the publisher's upload certificate. The three-argument check verifies that every bundle payload entry is signed by that single certificate. Both forms validate the bundle and check its DEX files for listener dismissal calls using Build Tools 35.0.0 under `ANDROID_HOME`. Google Play signs the APKs it delivers with the app signing key, whose certificate is checked separately.

**Clean release rebuild.** Two clean worktrees of `c6b5171` built the unsigned APK and AAB offline on the same Apple Silicon Mac with OpenJDK 17.0.19. Both runs used `./gradlew --offline --no-build-cache --no-configuration-cache :app:assembleRelease :app:bundleRelease` and left the optional public URLs unset. The APKs matched byte for byte, as did the AABs. Both passed their release verifiers.

| Artifact | SHA-256 |
| --- | --- |
| Unsigned release APK | `4bed455859faf70627b89936a63cb5d013c9d8bf804d32c7084ed571bf92c118` |
| Unsigned release AAB | `f3139f84a1e0acae0bdec5a840f2ff1a6d8d3333dd83f026b9bfe35441ad85e1` |

The comparison establishes repeatability on the same host and toolchain. F-Droid build-server reproduction and signature verification remain open. [F-Droid reproducible builds](https://f-droid.org/en/docs/Reproducible_Builds/)

**macOS and Linux release reproduction.** Revision `7830b34` was built from independent full clones on Apple Silicon macOS and in an ARM64 Ubuntu container with OpenJDK 17.0.19, Android API 36 platform revision 2, Build Tools 35.0.0, and NDK 27.0.12077973. The Linux build used the native ARM JVM and ran the SDK and NDK executables for Linux x86-64 under emulation. Both builds left the optional public URLs unset and disabled the Gradle build and configuration caches.

Install `platforms;android-36`, `build-tools;35.0.0`, and `ndk;27.0.12077973` in the build SDK. Check the platform revision in `platforms/android-36/source.properties` and run `./gradlew --offline --no-build-cache --no-configuration-cache :app:assembleRelease :app:bundleRelease` after resolving the dependencies. Use a full clone so AGP can embed the checked-out Git revision. A linked worktree on macOS produced `NO_VALID_GIT_FOUND` in that metadata entry. In the first Linux trial without the NDK, the APK and bundle differed in the four packaged SQLite libraries and the bundle lacked their symbol tables. With the NDK installed, the artifacts passed the release verifiers and matched byte for byte.

| Artifact | SHA-256 |
| --- | --- |
| Unsigned release APK | `c3fb27783f397776a5802da109f3c64cb4dd7836b42a33a031eb61b075493831` |
| Unsigned release AAB | `5e30cb4a179ae17652d81eda4772e671f3c8d2fd010a096f8077c609cc7fc123` |

For the local signature-copy trial, Build Tools 34.0.0 signed the macOS APK with a test key. apksigcopier 1.1.1 applied that signature to the Linux rebuild, and the result matched the signed macOS APK and passed Android signature verification. Build Tools 35.0.0 failed the signature-copy trial even with the same unsigned input. The F-Droid build server and publisher-signed artifacts remain separate release checks. [F-Droid reproducible builds](https://f-droid.org/en/docs/Reproducible_Builds/)

**Cross-host recheck after the export change.** Clean clones of `cb172c3` built the unsigned release APK and AAB offline on macOS ARM64 and Ubuntu ARM64 with the pinned NDK and matching SDK revisions above. Both pairs matched byte-for-byte and passed the APK and bundle verifiers. Build Tools 34.0.0 signed the macOS APK with a local test key. apksigcopier 1.1.1 copied the signature to the Linux rebuild. The result matched the signed macOS APK byte-for-byte and passed signature verification with Build Tools 35.0.0.

| Reproduced artifact | SHA-256 |
| --- | --- |
| Unsigned release APK | `45ce14df4db18c6500bbad93b4fa2cce9b679af90345fff4ad2331acd4f31317` |
| Unsigned release AAB | `71cf95016c56d115205a4743def42d93fe9108921cf0ccee29fa4e407f640777` |
| APK with copied local test signature | `33144d84ca323f5e10f4fd3f68b51e76dbf5e57dcbab2cb17b979bf83662cd09` |

**16 KB runtime.** On the API 36 Google APIs ARM64 16 KB emulator image, `adb shell getconf PAGE_SIZE` returned `16384`. Nine debug instrumentation tests passed across bundled SQLite FTS5 search, migration and rollback, and Delete all cleanup and retry. The same emulator then installed the locally signed release bundle splits and opened Inbox, Insights and Weekly summary. The ordinary API 36 emulator used 4 KB pages.

**Listener recovery after reboot.** On the API 36 emulator running the locally signed bundle splits, a synthetic source posted one alert and updated the same notification key. The JSON export's source-specific observed total increased by exactly one. After an Android reboot and opening Access settings, the notification listener showed connected and the counting preference was still enabled. The exported count was unchanged. A new post and same-key update increased the count by exactly one again.

In a second reboot trial, Android reported the listener bound while no Distraction Manager activity was present. The synthetic source posted and updated one alert before the manager UI opened. The first export after reboot showed the source total increase from two to three and left confirmed holds unknown. This covers background listener recovery on the emulator after unlock. Physical OEM recovery and digest timing remain open.

**Locked reboot observation.** In a temporary PIN-protected API 36 emulator user, the locally debug-signed optimized APK from `a2a973e` showed one observed notification before reboot. After reboot, a separate Direct Boot-aware fixture posted a synthetic alert while Android still reported the test user as `RUNNING_LOCKED`. Android showed that alert active while the Distraction Manager listener remained unbound. After the first unlock, Android rebound the listener and Insights still showed one observation. This covers the locked-period boundary and preservation of the saved total.

An isolated follow-up cleared the locked alert and posted one fresh ungrouped notification after the listener reconnected. The fixture’s saved count increased from one to two while Insights still displayed one. Insights now observes saved count changes while visible. The optimized APK with that change passed the repeated locked reboot trial. The first post-unlock alert advanced the fixture’s stored and displayed totals to two. Physical first-unlock recovery remains open.

**Notification access revocation and restoration.** In a fresh API 36 emulator user, the locally debug-signed optimized APK from `f7d1315` counted one alert from a separate synthetic source. After the trial revoked Android notification listener access, Access settings showed “Access off.” A new alert posted during the gap left the existing count at one. Restoring access reconnected the listener and left that active alert out of the count. Clearing it and posting again raised the count to two with the original counting opt-in still enabled. This covers the Android grant cycle and the observation baseline in the release build.

**Screen-off and forced Doze observation.** On the API 36 emulator with locally signed release splits, the synthetic source scheduled a post for ten seconds later. ADB verified the screen was off and Android reported deep idle when the alert appeared in the notification list. The first export after wake showed one additional observed alert for the source and left confirmed holds unknown. The export verifies the recorded total after wake. Callback timing within idle, battery impact and physical-device behavior remain open.

**Debug digest work in forced Doze.** On the API 36 16 KB emulator, a debug digest job was pending for the next nominal slot with an empty Inbox. Android stayed in deep idle across the slot. After the app process died, a system broadcast restarted the debug clock receiver eight seconds before the slot. WorkManager's in-process scheduler ran the job and the Room ledger recorded an empty claim 32 ms after the nominal time. In a second trial, the debug clock receiver was temporarily disabled and the app process was stopped without force-stopping the package. At 12 seconds past nominal, the same job was still pending and there was no claim. After leaving idle and waking the screen, the job succeeded and recorded an empty claim 15.691 seconds after nominal. These two trials measured empty-slot reconciliation. [Android Doze testing](https://developer.android.com/training/monitoring-device-state/doze-standby#testing_doze)

**Synthetic digest delivery after Doze.** A third API 36 trial used one independently confirmed synthetic Batch fixture and the same receiver isolation. At 12 seconds past the scheduled time, WorkManager still showed the original job pending, Room had no claim for that slot, and Android showed no digest. After wake, the same job claimed the item 16.027 seconds after nominal. The Android active-notification check found one summary by about 17 seconds after nominal. The Inbox item stayed active and unread. The trial used the debug worker. Missed-slot rates, power use, and physical OEM behavior remain open.

**Android 9 regression.** The API 28 emulator initially exposed a debug spike crash when Kotlin treated the platform SQLite helper as `AutoCloseable`. The debug store now implements `Closeable` explicitly. Two Compose tests also needed to scroll to controls on the smaller emulator. After the fixes, the API 28 run passed 107 tests and skipped one activity-token check that requires API 31. API 36 passed all 108 tests. Both ran the opt-in synthetic digest posting smoke. The current locally debug-signed optimized APK passed the verifier and rendered startup on API 28.

**Domain rules and parser coverage.** CI runs `./gradlew :domain:check`, which generates the JaCoCo report and requires at least 90% line coverage and 90% branch coverage in each executable rule or parser class below. HTML and XML are under `domain/build/reports/jacoco/test`. Android notification adapters and sanitized real-source fixtures remain separate release checks. [Gradle JaCoCo coverage verification](https://docs.gradle.org/current/userguide/jacoco_plugin.html#sec:jacoco_report_violation_rules)

| Kotlin source | Lines | Branches |
| --- | --- | --- |
| `CapturePolicy.kt` | 49/49 | 43/45 |
| `CommerceText.kt` | 42/42 | 48/52 |
| `NotificationSafety.kt` | 17/17 | 20/20 |
| `VerificationEvidence.kt` | 4/4 | 2/2 |
| `VerifiedChatPolicy.kt` | 61/62 | 104/110 |

**Samsung rule latency.** The API 36 Samsung SM-M075F debug instrumentation run used 200 warmups and 1,000 measured evaluations per fixture. Each evaluation included the Android safety adapter and policy evaluator, with commerce text matching for the promotion. All expected decisions passed.

| Synthetic alert | p95 (ms) | Maximum (ms) |
| --- | --- | --- |
| Routine app alert | 0.087 | 0.404 |
| Redacted sensitive alert | 0.079 | 0.119 |
| Commerce promotion | 0.192 | 0.289 |
| 25-message bundle containing an OTP | 0.627 | 0.735 |

The measured paths stayed under the 20 ms target. This run covers warm evaluation with a supplied source context. Cold startup, source discovery, persistence and listener callback timing remain outside this measurement. With the debug app and test APK installed, run:

```sh
adb shell am instrument -w -r \
  -e class com.distractionmanager.manager.capture.CaptureLatencyTest \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

**Emulator source-lookup latency.** The current debug benchmark includes a synthetic current-profile, 25-message OTP bundle evaluated through Android's default SMS package lookup and the capture policy. With 200 warmups and 1,000 samples per emulator, API 28 measured 1.069 ms p95 and 4.034 ms maximum. API 36 measured 2.191 ms p95 and 9.796 ms maximum. The emulators ran concurrently on the same host. A separate API 36 redacted-alert sample reached 30.726 ms despite a 0.433 ms p95. These are debug emulator measurements. Updated physical-device timing for this path remains open.

**Inbox storage measurement.** On the API 36 emulator, a separate SQLite database used the exported Room v7 schema, including its inbox indexes and FTS4 sync triggers. Each fixture inserted 90 daily batches across 25 synthetic apps and two profiles, with distinct notification keys and text references. After truncating the WAL, each database passed integrity and an indexed lookup for the last row's unique reference.

| Alerts per day | Rows | ASCII preview bytes per row | Database bytes |
| --- | --- | --- | --- |
| 500 | 45,000 | 320 | 35,463,168 |
| 1,000 | 90,000 | 320 | 70,606,848 |
| 1,000 | 90,000 | 1,024 | 158,068,736 |

These measurements cover the checkpointed database with synthetic Inbox rows. Peak WAL, usage data, digest records and other app files were outside the workload. The 1,024-byte case exceeds the 100 MB target on its own. The release storage gate remains open until the expected distribution of retained alert volume and text size is measured and the total on-device footprint passes against that workload.

A follow-up used the same 90,000 long previews in a separate emulator database with only the Inbox and search schema. The file used 157,949,952 bytes before FTS4 optimization and vacuum, and 156,622,848 bytes after. Search still found the final reference. Removing FTS in the diagnostic copy left 129,839,104 bytes after vacuum. Removing the remaining Inbox indexes left 123,346,944 bytes for the table alone. The previews account for 92,160,000 bytes of raw text. Routine FTS compaction cannot bring this workload under budget. A storage design for this workload would need to preserve the saved copy and its search behavior while reducing the table footprint.

**Lossless preview compression prototype.** On API 36, the same 90,000-row, 1,024-byte preview fixture used 64,389,120 bytes after checkpointing a separate Inbox database. The prototype stored zlib-compressed preview bytes and maintained an FTS4 external content table with distinct `unicode61` preview tokens. Sampled previews decoded byte for byte. A prefix search combining two terms found the expected row, a rolled-back deletion preserved the match, and the committed deletion removed it. SQLite integrity checks passed before and after deletion. An earlier version that emptied the external content table between operations failed SQLite's FTS integrity check. [SQLite FTS4 external content](https://www.sqlite.org/fts3.html#_external_content_fts4_tables_)

Room v9 uses compression for new previews when the compressed bytes and persistent search tokens are smaller than the plain text. Older rows stay readable and searchable without rewriting them during migration. API 28 and 36 tests verified multilingual preview round-trip, prefix search, rollback, deletion, and migration from v8. The 90,000-row fixture repeats a small vocabulary. A representative workload, save and search latency, peak WAL, and total app storage still need release measurements.

**Room v9 storage measurement.** The API 36 emulator wrote 90,000 rows through `InboxStore` in 90 daily transactions, across 25 synthetic apps and two profiles. The multilingual fixture used 88,704,211 UTF-8 preview bytes. One in four rows was moved to history. The measured file footprint included the database, WAL and shared-memory file. The run passed SQLite integrity, exact preview recovery, prefix search, and the unread-count check.

| Measurement | Result |
| --- | --- |
| Compressed previews | 42,750 of 90,000 |
| Stored preview payload and token bytes | 80,526,608 |
| FTS segment payload bytes | 38,724,386 |
| Peak sampled footprint | 159,564,104 bytes |
| Checkpointed footprint | 156,315,648 bytes |
| Batched writes and history updates | 26,214 ms |
| One scoped prefix search, including preview decode | 8,488 µs |

The 100 MB storage gate remains open. The varied fixture exceeded the budget before adding usage, digest, and other app data. The timings describe one emulator run with batched commits. Reproduce it with the debug app and test APK on a synthetic device:

```sh
adb shell am instrument -w -r -e measureInboxStorage true \
  -e class com.distractionmanager.manager.storage.InboxStorageMeasurementTest \
  com.distractionmanager.manager.test/androidx.test.runner.AndroidJUnitRunner
```

**Search storage alternatives.** Narrowing FTS4 update triggers to indexed columns reduced the API 36 fixture's checkpointed size from 156.3 MB to 155.5 MB, and the sampled peak rose to 184.0 MB. The app keeps the existing triggers.

**Room v17 to v18 group rules.** API 28 and 36 opened a v17 fixture through the production database builder. The migrated rules retained their IDs, profile, Batch settings and custom or default urgent phrases. Both started with the new name-match fallback off, and the database integrity checks passed.

**Populated Room v17 to v18 upgrade.** In a fresh API 36 emulator user, the v17 app at `f999153` seeded the combined turnover fixture. It kept 90,000 Inbox rows, 18,000 verified sender IDs, 6,000 conversation IDs and 67,500 synthetic digest claims and confirmation rows. After installing the current APK over it, first database access took 388 ms, including migration and the unread count. The database and sidecars started at 90,677,248 bytes, peaked at 90,722,408 bytes in 5 ms sampling, and checkpointed to 90,710,016 bytes. The upgrade preserved the counts, an exact searchable preview, and SQLite integrity.

To reproduce, use a separate v17 checkout and copy the current turnover fixture into its Android test source. In that checkout, name the fixture `v17-upgrade-fixture.db` under `context.noBackupFilesDir` and retain it after the test closes it. Run `measureSyntheticInboxStorage` with `measureInboxStorage`, `includeInsightsStorage`, `includeDigestStorage`, `measureInboxTurnover` and `includeChatIdentityStorage` set to `true`. In the same disposable Android user, update the debug app and test APK and run `InboxStorageMeasurementTest#measurePopulatedV17Upgrade` with `-e measurePopulatedV17Upgrade true`. This is the v17-to-v18 path and measures the database files. The v9 FTS rebuild, physical-device conditions, and full app-data upgrade budget have separate evidence requirements.

A host SQLite 3.51 comparison used the same 90,000 previews and matched the fixture's 88,704,211 UTF-8 input bytes. FTS4 reached 159,481,696 peak bytes. FTS5 with a contentless-delete index, row-level detail, and compressed previews reached 83,105,360 peak bytes and 77,365,248 checkpointed bytes. Both passed scoped prefix lookup, byte-for-byte preview recovery, deletion, rollback, and integrity checks. The FTS5 prototype indexes the original text and avoids storing a separate plaintext token list. [SQLite FTS5 contentless-delete and detail options](https://www.sqlite.org/fts5.html)

The Android 9 and 16 platform SQLite shells both rejected FTS5 as unavailable. On those same ARM64 emulators, AndroidX SQLite Bundled 2.6.2 passed contentless-delete FTS5 prefix, multilingual match, rollback, deletion and integrity checks. It also reopened an existing platform Room v9 Inbox, read an exact compressed preview through FTS4, and moved the row to History. The optimized unsigned APK measured 7,262,120 bytes with all four native ABIs and passed the APK verifier. [AndroidX SQLite release notes](https://developer.android.com/jetpack/androidx/releases/sqlite#2.6.2)

The storage transactions now use Room's driver-compatible writer connection API. API 28 and 36 tests verified bundled-driver Inbox save, rollback, deletion and reset, and an upgrade from a legacy v3 database through the FTS4 rebuild. The same test runs also covered the current platform storage paths. [Room transaction guidance](https://developer.android.com/kotlin/multiplatform/room#convert-transaction-apis)

**Room v10 storage measurement.** Room migrates FTS4 to a contentless-delete FTS5 index built from the original saved text. API 28 and 36 tests verified legacy upgrades, exact preview recovery, multilingual prefix search, rollback, deletion and digest references. The API 36 run of the same 90,000-row Inbox workload verified SQLite integrity, exact preview recovery, prefix search and the unread count.

| Measurement | Result |
| --- | --- |
| Compressed previews | 90,000 of 90,000 |
| Stored preview payload bytes | 42,405,024 |
| FTS segment payload bytes | 8,360,601 |
| Peak sampled footprint | 87,935,184 bytes |
| Checkpointed footprint | 77,709,312 bytes |
| Batched writes and history updates | 28,572 ms |
| One scoped prefix search, including preview decode | 39,940 µs |

**Room v9 to v10 upgrade measurement.** On API 36, the v9 app at `aad7f39` seeded the same 90,000-row fixture through its `InboxStorageMeasurementTest`. A temporary test retained the fixture file after checkpointing and closing it. The v10 app at `ee15122` then opened that file through `ManagerDatabase.open`, sampling the database, WAL and shared-memory sizes every 10 ms while Room upgraded the file. The upgraded database passed SQLite integrity and retained 90,000 rows and 67,500 unread items. A prefix lookup returned the expected saved reference.

| Upgrade measurement | Result |
| --- | --- |
| Closed v9 fixture | 156,184,576 bytes |
| Sampled peak during upgrade | 306,410,440 bytes |
| After v10 checkpoint | 124,153,856 bytes |
| After manual `VACUUM` and checkpoint | 77,078,528 bytes |
| First database access, including migration | 7,671 ms |

The upgrade exceeded 100 MB both at its sampled peak and after checkpointing. Manual compaction was a diagnostic on the synthetic fixture. The app does not run it during upgrade. Low-free-space upgrade behavior and total app storage on a representative physical workload, including usage and digest data, remain open.

**Upgrade recovery under a database page limit.** API 28 and 36 tests cap a 200-row v9 fixture at its current page count. The FTS5 rebuild encounters SQLite's full-database error and Room may surface its subsequent rollback error. The original v9 schema and its searchable rows remain intact. Opening the same file through the normal uncapped Room path completes the upgrade, preserves the unread count and an exact decoded preview, and passes SQLite integrity. The cap exercises the database-growth failure path. Device-wide free-space behavior and the upgrade storage peak remain open.

A host SQLite 3.51 comparison rebuilt the same 90,000 Inbox previews in one transaction from copies of the same v9 fixture. WAL peaked at 274,601,912 bytes with cache spill either enabled or disabled. Disabling spill deferred WAL writes to commit. A rollback journal in DELETE mode peaked at 272,887,744 bytes. All three copies passed integrity, prefix lookup and the unread-count check. These host results isolate the journal settings. Room's Android migration and the full app workload have separate measurements.

**Upgrade WAL source comparison.** A host SQLite 3.51 run used identical copies of a 153,710,592-byte, 90,000-row v9-shaped fixture. It measured the WAL immediately after the migration transaction committed and verified SQLite integrity, FTS5 integrity, and lookup of the final reference.

| Rebuild variant | WAL at commit |
| --- | --- |
| Interleave indexing and preview rewriting | 117,729,032 bytes |
| Suspend incremental FTS5 merging and raise the crisis-merge threshold | 116,159,312 bytes |
| Index and rewrite previews in separate passes in the same transaction | 117,729,032 bytes |
| Index the original preview and leave stored previews in their legacy representation | 11,737,912 bytes |

All four main files remained 153,710,592 bytes after checkpointing. The comparison attributes most of the WAL difference to rewriting Inbox rows. Manual compaction reduced the repacked database to 75,202,560 bytes and the index-only database to 121,491,456 bytes. The Android migration still rebuilds the index and repacks the previews atomically. [SQLite FTS5 merge configuration](https://www.sqlite.org/fts5.html#the_automerge_configuration_option)

**Combined retention measurement.** On API 36, the fresh Room v10 fixture seeded 365 days of Insights history before writing the same 90,000 Inbox entries. It included 2,190 four-hour usage windows and device-day records, 8,760 hourly coverage records, 35,040 app-hour records, and 18,250 notification count records across 25 apps and two profiles. The test checked the last day's aggregates through the app's stores and repeated the Inbox integrity, prefix lookup, preview and unread-count checks.

| Combined measurement | Result |
| --- | --- |
| Sampled peak including WAL and shared memory | 94,353,616 bytes |
| After checkpoint | 84,127,744 bytes |
| Additional checkpointed bytes over the Inbox-only fixture | 6,418,432 bytes |

Add `-e includeInsightsStorage true` to the instrumentation command above to reproduce this run. The fixture uses a fixed preview corpus and a UTC usage schedule. Digest records, WorkManager files, preferences, cache and the APK were outside the measurement. Representative physical workloads and storage during upgrades remain separate release checks.

**Retention turnover.** On API 36, the combined fixture wrote another 30,000 Inbox entries over 30 simulated days and ran the production Inbox prune after each daily batch. The Insights history stayed fixed during turnover. Pruning removed exactly 1,000 old entries per day. At the end, 90,000 rows remained, 67,500 were unread, the expired reference was absent from the search index, and a recent reference returned the exact saved preview.

| Turnover measurement | Result |
| --- | --- |
| Sampled peak in the initial 90 days | 94,353,616 bytes |
| Sampled peak including turnover | 103,758,832 bytes |
| After the final checkpoint | 84,992,000 bytes |

Add `-e includeInsightsStorage true -e measureInboxTurnover true` to reproduce. This synthetic workload crosses the 100 MB target during turnover even though its final checkpointed footprint stays below it.

**Inbox expiry checkpoints.** The app now attempts to truncate SQLite's WAL before and after an expiry write when expired rows exist. A busy reader can defer the checkpoint while expiry proceeds. API 28 and 36 instrumentation verified expiry with an active reader, truncation when the WAL becomes available, and restoration of the writer's busy timeout. [SQLite WAL checkpoint behavior](https://sqlite.org/pragma.html#pragma_wal_checkpoint)

The API 36 combined turnover fixture measured 99,710,768 bytes at peak and 84,959,232 bytes after the final checkpoint. The test sampled the database and sidecars every 5 ms during turnover so it could observe writes before truncation. The 100 MB target has 289,232 bytes of headroom in this run. Concurrent use on a physical device, other app files, representative previews and upgrade storage remain outside this result.

**Batched expiry.** Inbox maintenance now deletes at most 250 expired entries per transaction and attempts a checkpoint between commits. Each batch removes its search entries in the same transaction. If a later batch fails, an ordinary retry removes the remaining expired entries. API 28 and 36 tests cover this retry and reader contention. The API 36 combined turnover fixture peaked at 98,679,840 bytes and checkpointed to 85,045,248 bytes. The fixture still excludes other app files and representative source previews.

**Turnover with digest claims.** The API 36 Room v11 fixture added one daily digest claim for all 750 unread rows in each of 120 batches. It used the app's candidate and claim transactions with synthetic confirmed-removal rows. The final database retained 120 attempts and aliases, 67,500 item claims and 67,500 confirmation rows. The 30,000 expired Inbox rows and their dependent records were removed. Search, preview recovery, unread totals and SQLite integrity passed.

| Combined Inbox, Insights and digest measurement | Result |
| --- | --- |
| Sampled peak during the initial 90 days | 98,377,736 bytes |
| Sampled peak including turnover | 102,472,976 bytes |
| Final checkpointed footprint | 88,838,144 bytes |

Add `-e includeInsightsStorage true -e includeDigestStorage true -e measureInboxTurnover true` to the storage command. The measured peak exceeded the 100 MB target by 2,472,976 bytes. The fixture still excludes WorkManager files, preferences and cache. It uses a fixed preview corpus, a synthetic daily claim, and an emulator.

**Digest turnover peak breakdown.** The API 36 fixture reported its largest sample during expiry. The 102,472,976-byte total consisted of 89,214,976 database bytes, 13,225,232 WAL bytes and 32,768 shared-memory bytes. The largest samples during Inbox insertion and digest claim were each 98,377,736 bytes. The fixture now reports each phase separately and records the file sizes at the overall peak.

**Smaller expiry transactions.** Reducing the expiry batch to 100 rows lowered the combined peak to 99,789,984 bytes on API 36. The WAL at the peak fell to 9,690,272 bytes and the final checkpointed footprint was 88,903,680 bytes. The same run expired 30,000 rows and passed the search, preview, unread, claim and integrity checks. The measured headroom is 210,016 bytes. Other app files, representative previews, upgrade storage and physical-device results still need verification.

**Expiry batch comparison.** Sequential runs on API 36 used the same combined workload and measured the expiry calls separately. The 100-row baseline peaked at 99,789,984 bytes and took 4,566 ms for all 30 expiry passes. The 50-row run peaked at 99,299,336 bytes and took 4,663 ms for expiry. Both passed storage integrity and retained-data checks. The app now uses 50-row batches. The 700,664 bytes of measured headroom still exclude other app files and physical-device conditions.

**App data during combined turnover.** The API 36 fixture ran in a fresh Android user after manual setup initialized the app's maintenance files. With `-e measureAppDataStorage true` added to the combined command, the benchmark also sampled regular-file sizes under the app's credential- and device-protected data directories. It measured 457,011 bytes before filling the fixture, 98,838,867 bytes at the app-data peak, and 89,352,523 bytes after checkpointing. The fixture database and sidecars peaked at 98,377,736 bytes in this run. Independent file reads can straddle a write or checkpoint, and this run sampled a different database peak than the prior 99,299,336-byte run. The totals omit the APK, system-managed install files and filesystem allocation overhead. Representative physical-device workloads and upgrade storage remain open.

**Verified chat identity storage.** Two sequential API 36 runs used fresh emulator users, Room v18, 90,000 retained Inbox entries, 30 days of turnover, a year of synthetic Insights history and daily digest claims. The second added fixture sender IDs to 18,000 retained rows and conversation IDs to 6,000 of those rows, with no change to previews or search labels. Both runs verified retention, search, claims and SQLite integrity.

| Sampled measurement | Without chat IDs | With chat IDs |
| --- | ---: | ---: |
| Peak database, WAL and shared memory | 99,033,312 bytes | 99,777,896 bytes |
| Peak app data | 99,189,712 bytes | 99,934,296 bytes |
| App data after checkpoint | 89,658,096 bytes | 90,866,416 bytes |

Add `-e includeChatIdentityStorage true` to the combined turnover command with `-e measureAppDataStorage true`. In this workload the chat IDs added 1,208,320 checkpointed bytes, and the sampled app-data peak left 65,704 bytes below 100 MB. These fresh users had no manual onboarding. The fixture uses synthetic identities, excludes saved chat rules, APK and system-managed files, and samples regular-file sizes. Representative physical-device and upgrade measurements remain open.

**Verified chat identity storage after setup.** A fresh API 36 16 KB emulator user completed manual setup before running the same combined fixture with chat IDs, Insights, digest claims, turnover and app-data sampling. App data started at 469,458 bytes, peaked at 100,247,354 bytes and checkpointed to 91,179,474 bytes. The sampled peak exceeded the 100 MB budget by 247,354 bytes. The fixture database and sidecars peaked at 99,777,896 bytes during Inbox writes and digest claims. Expiry peaked at 98,739,248 bytes. The run expired 30,000 rows and passed retained-row, unread, exact-preview, prefix-search, digest-claim and SQLite integrity checks. The fixture excludes APK and system-managed files and still needs representative physical workloads. To repeat, complete manual setup in a fresh emulator user before running the combined command above.

**Per-alert turnover writes.** The same onboarded API 36 16 KB emulator fixture ran without its enclosing daily write transaction. Each Inbox save and handle action used its own normal database transaction. The volume, preview corpus, chat IDs, digest claims and expiry schedule stayed the same. The app-data peak increased from 100,247,354 to 100,409,322 bytes, 409,322 bytes over budget. The checkpointed app-data footprint stayed at 91,179,474 bytes. The fixture verified 90,000 retained rows, 30,000 expired rows, previews, search, digest claims and SQLite integrity. Add `-e measurePerAlertWrites true` to the combined command to repeat. The synthetic fixture still submits writes without real arrival intervals and retains its daily synthetic digest transactions.

**Earlier WAL checkpoints trial.** The same API 36 setup and turnover fixture used SQLite auto-checkpoints every 256 pages and a 1 MiB journal size limit. The fixture read both settings from the writer connection. The database and sidecars peaked at 91,556,312 bytes during the initial fill, down from 97,785,752 bytes. The full app-data peak remained 100,247,354 bytes, and WAL at the peak remained 8,318,312 bytes. All fixture correctness checks passed. The app retains its previous SQLite settings. [SQLite journal size and auto-checkpoint settings](https://sqlite.org/pragma.html#pragma_journal_size_limit)

**Search and compression storage trials.** Setting FTS5 `automerge` to 2 on a fresh Inbox index raised the onboarded per-alert fixture's app-data peak from 100,409,322 to 105,759,922 bytes. The new peak was during expiry with a 14,535,392-byte WAL. Retention, search, digest claims and SQLite integrity still passed. A host comparison of the same 90,000 retained previews found that zlib level 9 saved only 4,805 payload bytes compared with level 6. Host SQLite 3.51.0 and 3.53.2 rejected `columnsize=0` with the current `contentless_delete=1` index. The app retains its existing index and compression settings. [SQLite FTS5 settings](https://www.sqlite.org/fts5.html#the_automerge_configuration_option)

**Checkpointed storage by table and index.** The API 36 per-alert fixture retained 90,000 rows and passed the usual retention, search, claim and integrity checks. App data peaked at 100,194,616 sampled bytes. After checkpointing and closing the fixture, a read-only host SQLite 3.51 inspection passed integrity again and reported 90,677,248 bytes in the database file, with 4,096-byte pages and no free pages.

| Table or index | Allocated bytes |
| --- | ---: |
| Inbox rows | 64,155,648 |
| Inbox search segments | 8,712,192 |
| Scoped notification generation uniqueness index | 5,877,760 |
| Usage app-hour rows and primary key index | 3,756,032 |
| Inbox search document sizes | 1,675,264 |
| Inbox saved-time index | 1,556,480 |
| Digest item claims, attempt index and removal confirmations | 2,019,328 |

The largest secondary index repeats package names and source keys. A compact representation needs to preserve exact source, profile, key and generation uniqueness. These page totals describe the closed synthetic database. The WAL peak and physical-device budget are separate measurements.

**Compact generation identity prototypes.** Host SQLite 3.51 tested two independent copies of the 90,677,248-byte closed turnover fixture. Both mapped the exact package and profile pair to an integer and kept the full source key and generation. The first added the integer to every Inbox row and replaced the unique index. The second kept Inbox rows intact and maintained a separate composite primary key table with insert and delete triggers.

| Prototype | Database after checkpoint | WAL at migration commit |
| --- | ---: | ---: |
| Scope ID added to each Inbox row | 88,383,488 bytes | 68,635,112 bytes |
| Separate generation identity table | 87,203,840 bytes | 5,912,232 bytes |

Both copies retained 90,000 Inbox rows, 67,500 item claims and 67,500 removal confirmations. They passed prefix lookup, foreign-key and SQLite integrity checks. The separate table rejected an exact duplicate, allowed a distinct package, profile or generation, and released an identity on deletion. A rejected row left no scope record, and clearing Inbox rows emptied the identity tables and related digest records. These host SQL results favor the separate table for an Android migration trial. The WAL figures are file sizes at commit. Room insertion and rollback, concurrent saves, reset recovery and full turnover still need Android verification.

**Room v19 compact generation identity.** The separate identity table now enforces the exact package, profile, source key and generation tuple. The v18 migration builds the identity table before dropping the old index, without rewriting Inbox rows. Android 16 opened the populated 90,000-row v18 fixture in 7,466 ms, with 99,254,928 sampled database and sidecar bytes at peak and 87,236,608 after checkpointing. It preserved search results, verified identities and digest records.

The v18-to-v19 page-limit test passed on API 28 and 36. SQLite reported a full database and rolled back the upgrade. The old unique index and searchable Inbox entry survived. Opening the same database without the page limit completed the upgrade, rejected the existing exact generation, accepted a newer generation, and passed integrity checks. Device-wide free-space behavior remains open.

Two fresh, onboarded Android 16 per-alert turnover runs peaked at 97,062,794 app-data bytes and checkpointed to 87,861,762 bytes. The isolated run spent 68,035 ms on writes and expiry, compared with 66,412 ms in the v18 run. Both v19 runs verified retention, search, digest claims and SQLite integrity. The isolated run leaves 2,937,206 bytes below the 100 MB budget for this synthetic workload. The populated upgrade result samples database files, and representative physical-device workloads still need verification.

**Samsung turnover.** The Galaxy A07 (SM-M075F, API 36) completed the combined fixture on the earlier build that checkpoints before and after a single daily expiry transaction. It expired 30,000 rows and kept 90,000 Inbox entries alongside a year of synthetic Insights history. Peak sampled footprint was 99,710,768 bytes and final checkpointed footprint was 84,959,232 bytes. The write and expiry workload took 981,189 ms. The run verified unread totals, preview recovery, removal of an expired search reference and SQLite integrity. It used the fixed synthetic corpus and omitted other app files and digest history. The newer batched implementation has emulator measurements.

**Retention reduction.** The API 36 combined fixture changed Inbox retention from 90 days to 7 after filling the database. Before cleanup, the unread total already reflected only the 5,250 unread items within the new period. One cleanup pass removed 83,000 rows in 15.4 seconds, leaving 7,000 total. The test verified a retained preview, absence of an expired search reference and SQLite integrity. The sampled peak stayed at 94,353,616 bytes and the final checkpointed footprint was 12,656,640 bytes. Add `-e includeInsightsStorage true -e measureRetentionReduction true` to the measurement command to reproduce.

## While a phone is unavailable

Proceed with the two APKs, API-level emulator checks for grants and shade behavior, timing and fault hooks, synthetic fixtures, JVM rules and calendar tests, Room schema/FTS/ledger tests on an emulator, the usage reducer, and the privacy storage inventory. Draft the signed-release validation steps and capture worksheet. Physical presentation, OEM recovery, WhatsApp metadata claims, Doze/battery measurements and real transfer results remain open. Keep emulator and physical evidence labeled in the result sheet.

## Exact first task and input needed

**First task.** Scaffold the minimal debug manager and separate synthetic notification source. Build both APKs. Add one audible/high-importance synthetic channel, Instant/Hold toggles, a durable single-table inbox, and evaluation-failure and save-rollback switches. On an available emulator, demonstrate Instant, successful save-before-dismiss, and failure leaving the original visible. Record install commands and trial markers so the same APKs can go straight onto the two phones.

**Input from you.** None to start the scaffold. For the physical gate, provide access to a Pixel and one budget Android handset with USB debugging enabled, or arrange for a tester to run the APKs and return the trial sheet. Decisions needed later are the shade-only product promise if that is what the tests show, the Focus-held digest behavior, the weekly card’s hours-saved scope, and the unread-count baseline where a launcher badge is unavailable.
