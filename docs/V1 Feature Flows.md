# Distraction Manager v1 feature flows

Source: [Distraction Manager PRD](Distraction%20Manager%20PRD.txt). Screen labels are working labels. The [v1 decision brief](V1%20Product%20Decisions.md) governs approved behavior. Defaults labeled proposed are available for design and testing. See the brief for acceptance cases and device validation. V1 uses notification-only Focus Schedules. App blocking and short-video tracking are scoped to v1.1. The pilot uses voluntary feedback and v1 has no accounts or in-app telemetry.

## F7 — First run and recovery

1. Open the app and read what notification access enables and how local data is handled.
2. Open Android’s notification access settings. On return, verify the grant. If denied, revoked, or unavailable on the device, show that holding is inactive and offer a route back to settings. Previously saved items remain readable.
3. Offer usage access for Insights with a separate explanation. The inbox and notification rules work when the user skips this permission.
4. Offer a skippable picker for noisy apps or identifiable chats. Explain **Instant**, **Batch**, and **Mute**. Offer optional VIP and safety-list setup. Unconfigured apps use Instant.
5. Offer **Scheduled digests** or **Check manually**. Only the scheduled path asks for times and permission to post. If posting is unavailable, explain that digests are off and items remain in the inbox.
6. Show the device-specific battery guide when available. Open the relevant settings screen or give manual steps. If listener health degrades, show a status banner, request rebind when possible, and offer recovery steps. Display incomplete coverage when detectable.

**Depends on:** Android permission and settings flows, listener health, app/chat picker, local settings, F2 delivery preferences, F5 safety controls. Usage access enables F6 and the screen-time part of F8.

## F1 — Notification inbox

1. When a source notification arrives, evaluate it. Instant leaves Android delivery alone. Held items are saved with the matching rule and then dismissed from the shade. On evaluation or save failure, leave the original alone.
2. Open the inbox directly or from a digest. Browse by time, app, or person where the source supplies enough information. Each row shows the app, title, preview, time, and reason. Search by text, app, or sender.
3. Mark a row read, clear it, clear items from an app, or create an Always Allow exception. The unread badge reflects active unread items. History remains local for 30 days by default, configurable from 7 to 90 days.
4. Tap a row to open the source app via its notification action while valid, otherwise open the app itself. On successful handoff, remove the row from the active inbox and any pending digest, and retain it in local history until cleared or expired. If both ways of opening fail, keep the row active and show what happened.
5. Proposed: open **History** from the inbox to browse and search handled items. Offer a clear action there and label whether clearing an app affects the active inbox, history, or both.

**Depends on:** F7 notification access, shared rule evaluator, local inbox storage and search, lifecycle/retention jobs, source app launch capability. **Verify:** save-before-dismiss, safe retries when source notifications are updated or reposted, and what source links survive process death or reboot.

## F2 — App modes and digests

1. Open app rules from onboarding, Settings, or an inbox shortcut. Select an app and save one mode.

   | Mode | Example | Result |
   |---|---|---|
   | Instant | New app or an app set to Instant | Proposed baseline: Android delivers as usual unless a separate applicable rule holds it. Use **Always Allow** to create an explicit exception that bypasses Focus. |
   | Batch | Selected noisy app | Save to the inbox and queue it for a digest if global digests are on. |
   | Mute | Shopping app whose alerts can wait silently | Save to the inbox without a digest or app-posted alert. |

2. For scheduled digests, choose up to four global slots per day and configure weekday and weekend profiles. A slot combines eligible items from all apps into one Distraction Manager summary. An empty slot sends nothing. Original alerts are never reposted. Each item appears in at most one summary. Tap a summary to open the inbox.
3. Turn digests off to check manually. Batch and Mute items remain available in the inbox. The setting leaves Instant delivery in place.
4. If Android delays a slot or posting is blocked, keep the underlying items available and show relevant settings state. Measure delivery timing on target devices before setting a precise timing promise.

**Depends on:** F1 storage and handled/cleared state, local app rules, weekday/weekend profile, WorkManager, Android permission and enabled notification channel for digest posting. **Implementation requirement:** digest retries must not resend the same slot or count the same item twice.

## F3 — WhatsApp and WhatsApp Business

- **VIP:** In onboarding, settings, or the inbox, select an identifiable sender. Matched DMs and group messages come through as Instant, including during a Focus Schedule. Warn on duplicate display names and avoid treating an ambiguous match as a verified identity.
- **Group digest:** Pick an identifiable noisy group and select Batch. Plain messages wait in the inbox for a digest. Messages that match the user's name or configured urgent words come through normally under the group-digest behavior. Settings expose the urgent-word list.
- **Group override:** Pick Instant, Batch, or Mute for an identifiable group. Show the chosen mode and its effect. If metadata cannot identify the group, skip the group-specific rule and evaluate applicable broader rules.
- **Greeting collapse:** For held group notifications reliably recognized as greetings or image-only items, show a grouped row with a count. Keep uncertain items separate. Proposed: expand the row to open individual items, or confirm clearing the whole group of greetings.
- **Strangers tray:** Enable the optional phone-number sender filter. Matching held alerts appear in a separate inbox section. A phone-number title is a signal and does not establish whether the number is saved. Proposed: keep Strangers inbox-only.

**Depends on:** F7 notification access, WhatsApp-specific parsers for both apps, local app/chat rules and keyword settings, F1 inbox grouping, F2 digests, F5 safety and Always Allow. **Verify:** representative DM/group, duplicate-name, bundled, image-only, redacted, and missing-metadata cases before relying on any matching signal.

## F4 — Shopping, food, fintech, and travel filters

1. In app rules, review pre-tagged apps or tag an app with a supported category. Confirm the scope of the classifier and choose its normal mode.
2. Evaluate recognized transactional alerts as Instant and promotional alerts as Mute, subject to the shared rule order. Unmatched alerts use the applicable app mode.
3. From a held item, choose **This was important** to add a transactional pattern for future alerts. A proposed UI shows the pattern and its app scope before saving and allows it to be removed later.
4. If classification fails outright, preserve normal Android delivery. When signals disagree or metadata is sparse, use the conservative behavior once specified in the rules contract.

**Depends on:** local app tags, F1 inbox correction action, keyword and learned-pattern storage, shared parser/evaluator, F5 safety exceptions. **Open:** exact patterns and language coverage. See the decision brief for the proposed opt-in and mixed-signal rules.

## F5 — Safety, Always Allow, and temporary pause

1. View the safety list in setup or Settings. Supported categories include calls, alarms, OTP and verification, bank/UPI, and ride-hailing and navigation. Allow edits within the required minimum safety coverage. A recognized safety alert remains Instant across all modes and schedules.
2. Choose **Always Allow** for an app or identifiable person from settings or a held item. Explain that this explicit exception takes precedence over Focus Schedules.
3. To restore normal delivery temporarily, select **Pause everything** for 30 minutes, one hour, or until tomorrow. Show the end time and allow early resume. Incoming alerts use normal Android delivery during the pause. Proposed: pause also stops posting digests and preserves queued items for the next future slot after resume.
4. If safety detection is uncertain or content is unavailable, preserve normal delivery where there is a credible chance that holding could hide an essential alert. Define detectable signals and validate them on supported devices before making categorical promises.

**Depends on:** persisted exception and pause settings, system/source notification metadata, reliable time handling, setup and rule screens, shared evaluator. **Verify:** redacted OTPs, alerts from user-selected mixed-purpose apps, listener errors, and pause expiry across app restart.

## F6 — Usage insights

1. Open Insights. With usage access, view today's total, unlocks and top apps, week/month trends, app detail, and the hour-of-day heatmap.
2. Hide an app from displayed totals in Insights settings. Retain its individual usage data locally.
3. Show received, held and delivered notification stats per app and day from observed listener activity and rule outcomes. Proposed label for delivered: **Left to Android**, because the app knows its own decision and may not know if Android alerted the user.
4. Generate plain-language observations on-device once enough data exists. Use local aggregates for at least 12 months. Show partial periods, insufficient data, or permission recovery when appropriate. With usage access off, usage cards explain the missing data and notification counts can still use listener data when available.

**Depends on:** F7 usage access for device/app usage, UsageStatsManager collector, local hourly/daily aggregates, notification decision counts, charts and local insight rules. **Verify:** missing or limited history, partial permission coverage, midnight boundaries, hidden-app totals, and availability of unlock signals.

## F8 — Weekly share card

1. On Sunday, open the in-app card with notifications held, the app with the most held alerts, and a screen-time trend. The decision brief proposes omitting the hours-saved estimate.
2. Preview the card and choose Share. Open Android's share sheet for an image with the app name and download link. Exclude names of people, contacts, and message text.
3. When data is incomplete, omit unsupported figures or clearly label missing periods. Keep any hours-saved estimate out of the proposed card until a defensible calculation is agreed.

**Depends on:** F6 local usage and notification aggregates, weekly cutoff, held-count ranking and coverage rules, image export and native share flow. The weekly card itself is in-app.

## F9 — Notification-only Focus Schedules

1. Create a schedule from a preset such as Sleep, Work, or Study, or start with custom settings. Name it and choose days, a start and end time, and apps. Support overnight schedules such as 10 PM–7 AM.
2. During a holding window, incoming alerts from selected apps wait in the inbox unless safety, pause, or Always Allow takes precedence. Opening the app remains available.
3. When the window ends, held items whose ordinary rule permits summaries become eligible for the next digest. Mute stays inbox-only. Items opened or cleared while waiting leave the queue. New arrivals follow their usual rules.
4. Configure per-app delivery windows using the same schedule feature. Proposed example: choose **Allow Instagram alerts only 4–5 AM**. At 3:59 AM, a new alert is held. From 4:00 AM to 4:59 AM, new alerts follow the app’s usual rule (an Instant app alerts normally). At 5:00 AM, holding resumes. Earlier alerts stay in the inbox, and opening the window does not repost them. Proposed: unread Focus-held Instant and Batch items can join the next eligible digest while delivery is open. Mute and Strangers stay inbox-only.

**Depends on:** F7 notification access, local schedule and calendar evaluation, shared precedence, F1 held state, and F2 digest eligibility. **Verify:** overnight day attribution, overlapping windows, weekday/weekend transitions, time-zone changes, exact boundary behavior, and edits or disablement while a window is active.

## Settings — Export and delete local data

- **Export:** Choose Export in Settings, review which data the file contains, and choose a destination explicitly. The app keeps data local until that action. Approved: export aggregates by default. Including inbox and history is opt-in with a preview. The brief proposes versioned JSON.
- **Delete all data:** Confirm the scope of deletion, then clear saved inbox and history items, search records, pending digest items, and local usage aggregates. Update the inbox and cancel pending digest work or summaries for the deleted data. Confirm whether Delete all data also resets rules and setup or whether those are handled by a separate reset action.

**Depends on:** local repositories, Android’s destination picker, search and digest state. **Verify:** cancellation leaves data intact, confirmed deletion leaves no stale inbox or pending digest content, and ongoing capture after deletion follows the selected reset behavior.

## Shared rule and delivery contract

The current PRD orders rules as **Safety → temporary pause → VIP/explicit Always Allow → active Focus hold → promo/transactional classifier → group/contact override → Strangers → app mode**. First match wins and supplies the held item's reason. Approved: mention and urgent-word exceptions apply within the Batch chat rule outside Focus. Credible but unreadable safety alerts pass through. An unconfigured app falls back to Instant.

| Scenario | Expected behavior or question |
|---|---|
| VIP or safety alert during a schedule | Leave it to Android. |
| Group cannot be reliably identified | Skip the specific chat rule and evaluate remaining rules. Leave it to Android when there is no broader applicable rule. |
| Save or rule evaluation fails | Leave the original notification visible. |
| Item already opened or cleared | Exclude it from a pending digest. Recheck eligibility at send time if a user action overlaps digest preparation. |
| Pre-tagged app with no user opt-in | Proposed: leave the classifier off until the user enables it. |
| Alert matches transactional and promotional terms during Focus | A safety match stays Instant. If it only matches the lower-priority classifier, the current ordering holds it during Focus. Proposed: a clear transaction wins outside Focus. Save the ordinary result to determine eligibility after Focus. |
| Digest permission denied | Keep held items accessible in-app and show digests unavailable. |
| Schedule ends while a digest is due | Apply a deterministic boundary policy so an eligible item appears in a single slot at most. |
| Listener temporarily unavailable | Show coverage issue and recovery path. Android continues its own delivery. Coverage for the downtime depends on what the OS makes available after reconnection. |
| App posts its own digest | Exclude Distraction Manager's notifications from capture and rules. |

## Proposed defaults and validation

| Area | Proposed behavior | Validate before relying on it |
|---|---|---|
| Focus | Baseline Instant can be held by Focus. Always Allow bypasses it. Overlapping hold windows win over open delivery windows. Edits apply immediately. | Check overnight, overlapping, and clock-change cases. Check whether held alerts still make sound, vibrate, or show banners. |
| Commerce | Pre-tags are suggestions. Enable filtering explicitly. Clear transactions win over promo language. General transactions follow Focus, with safety alerts passing through. | Test mixed terms, redacted content, and real mixed-purpose apps. |
| Digests | Read rows stay in the inbox and leave digest eligibility. Pause and permission loss preserve the queue. Resume at the next future slot. Collapse late slots into one eligible slot with a provisional two-hour limit. | Test concurrent workers, read/clear races, and crashes around posting. Use the durable slot ledger and test cases in the brief. |
| WhatsApp | Use fixture-validated sender and conversation IDs. Greeting rows expand into individual items. Strangers stay inbox-only. | Test both WhatsApp variants and enable chat-level options only for fixture-supported identities. |
| Weekly card | Count unique observed notifications, rank apps by held count over seven complete local days, and omit hours saved. | Check reposts, edits, grouped notifications, partial coverage, and Sunday boundaries. |
| Privacy | Exclude app data from automatic backup and transfer. Export aggregates by default, with approved opt-in inbox/history and a preview. | Check the release manifest, network activity, and real backup and migration behavior. |

Confirm the proposed Focus digest behavior and weekly-card hours-saved omission before implementing those paths. Device validation is pending.

## Suggested build order

The listener sees notifications after Android posts them. Successful shade dismissal only proves the alert was removed. Sound, vibration, and heads-up banners must be observed independently to substantiate the quiet-holding promise.

1. **Device feasibility and trust.** Use one explicitly chosen test app. Verify save-before-dismiss, fail-open behavior, and actual sound, vibration, and banner outcomes on a Pixel and a budget target device, including locked-screen and reboot cases.
2. **Core inbox, rules, and permission flow.** Implement F1, F2 per-app modes, F5 safety and pause, and the essential F7 setup/recovery. Verify basic flows without usage access or digests.
3. **Digests and notification schedules.** Add F2 scheduling and F9 using the same local pending-state and time rules. Verify empty slots, duplicate work, handled items, overnight windows, and muted items.
4. **WhatsApp and commerce rules.** Build F3 and F4 on the common evaluator after resolving rule precedence. Verify with synthetic or sanitized fixtures and real devices.
5. **Insights and sharing.** Implement F6 aggregates and UI, then F8 share card. Use the pilot to validate the inbox workflow and treat any important alert hidden by a rule as a blocker to expanding coverage.

### Release Mute delivery

Explicit per-app Mute runs in the release notification listener independently of the optional Insights counting switch. A new current-profile alert passes whole-notification safety, Pause and app Always Allow before an Inbox-only save. Sources with saved person rules pass through until a release adapter can verify those identities. Unconfigured apps, Instant, Batch, group summaries, ongoing/non-clearable alerts, unavailable metadata and reconnect baselines pass through. Mute items have `INBOX_ONLY` digest hold kind and no confirmed removal evidence.

After the save transaction commits, the listener rechecks the live session, reset generation, source rules and active alert snapshot before requesting a single-key dismissal. Failed evaluation, save or current-alert checks leave Android delivery alone. A failed request preserves the saved Inbox copy. Android can still replace the notification between the final read and key-based cancellation. A request or correlated removal callback does not prove which listener removed an alert. An initial sound or banner can occur before the listener callback; Mute cannot promise to prevent it.
