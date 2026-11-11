# V1 pilot

Use this run sheet for the two-week, 20–50 person closed pilot in the [V1 build plan](V1%20Build%20Plan.md#m7--release-validation-and-pilot). Follow the [approved pilot and privacy decisions](V1%20Product%20Decisions.md#5-metrics-and-pilot).

Before inviting testers, record the candidate version, signing and distribution channel, eligible devices, and the release checks passed by that candidate. Start the holding pilot after the physical notification safety gate passes and the candidate supports opt-in holding. The current observation-only build can exercise setup and Insights. It cannot supply results about holding or interruptions avoided by holding.

## Participant instructions

Participation and each response are optional. Share only the answers you choose to provide. Leave out names, contact details, account details, message text, verification codes, and screenshots of notifications. The app does not automatically send responses. If an important alert was hidden or arrived too late, tell the pilot coordinator as soon as you can and turn on Always Allow for the affected app while the incident is investigated.

### Baseline before enabling holding

Choose a typical day you can compare with a day during the pilot. Record whether it was a work or school day, a day off, or another kind of day. If you want to count interruptions, use the same definition throughout the pilot. An unwanted interruption is a notification that interrupted what you were doing when you did not want to deal with it then.

- What kind of day was it?
- Optional. How many unwanted notification interruptions did you notice?
- Optional. Did you notice an important alert too late or miss it that day? Yes, no, or unsure.

### Day 7 and day 14

Think about your most recent day comparable to the baseline. If you had no comparable day, choose “Unable to compare.”

- Compared with the baseline, did unwanted interruptions decrease, stay similar, or increase? You can also answer “Unable to compare.”
- Optional. What kind of day was it, and how many unwanted interruptions did you notice?
- Since the previous check-in, was an important alert hidden or seen too late? Yes, no, or unsure. On day 7, report anything since enabling holding.
- Optional. For an important-alert incident, share the app category or public app name, device model and Android version, and the affected rule or mode if known. Describe whether it was absent from the shade, found in the Inbox, or noticed late.
- Is holding enabled for at least one app? Choose “Yes,” “Paused,” “Disabled,” “Never enabled,” or “Unsure.” If you paused or disabled it, you may share why.

## Coordinator worksheet

Keep responses anonymous and report aggregates. Track the numbers invited, enrolled, and eligible for each check-in. Record baseline returns separately. Use the following counts for each checkpoint.

| Measure | Record |
| --- | --- |
| Response | Eligible, returned, and no response |
| Interruption comparison | Decreased, stayed similar, increased, unable to compare, and blank |
| Important-alert report | Yes, no, unsure, and blank |
| Holding status | Enabled for at least one app, paused, disabled, never enabled, unsure, and blank |
| Optional counts | Number providing a usable count for each checkpoint, with the day types represented |

For a percentage, publish the numerator and denominator with it. Use comparable answers for interruption comparisons and known answers for holding status. Report skipped or unknown answers alongside those percentages. For example, if 12 of 20 eligible testers reply and eight give comparable answers, five reporting fewer interruptions is **5 of 8 comparable answers**. Report the four other returns and eight nonresponses separately. Keep voluntary pilot feedback separate from Play Console D7 and D28 retention and rolling 28-day active users.

## Important-alert triage and release decision

Record the affected candidate, device and Android version, sanitized source category, applicable settings, and observed presentation or delay. Use a synthetic notification to check the equivalent path when possible. Record what was verified, what remains uncertain, and any correction and retest. Preserve Android delivery for affected paths while a credible miss is investigated. Investigate every credible miss before expanding coverage. Keep expansion on hold while a credible miss remains unresolved.

At the end of day 14, record the candidate version, cohort and response denominators, comparable findings, unresolved incidents, known device limitations, and the go/no-go decision. Carry forward any pending checks from the build plan.
