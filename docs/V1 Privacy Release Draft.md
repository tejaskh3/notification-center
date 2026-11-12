# Distraction Manager privacy policy draft

**Publication fields**

- Publisher as listed on Google Play: [publisher name]
- Privacy contact: [email address or contact form]
- Effective date: [date of publication]

Distraction Manager is an Android app that helps you review notifications and see how you use your device. The app processes and stores its data on your device. It has no account, advertising, analytics, or crash-reporting service.

## What the app uses

- **Notification counts.** If you grant Android notification access and switch on counting, the app uses notification metadata such as the source app, Android profile and posting time to count alerts and avoid counting the same alert twice. It keeps daily totals and the date of the most recently detected counting interruption in private app storage. Counting leaves message text and sender names untouched. Automatic holding and digest delivery are unavailable in this build.
- **Usage Insights.** If you grant Usage access, the app uses Android activity events to calculate foreground app time, screen activity and observed unlocks. It stores aggregate results and enough state to resume counting across sessions. The app can refresh these results when you use it and during scheduled maintenance.
- **Settings and Inbox.** The app stores your preferences, app rules and Focus schedules locally. If you have saved Inbox items, their local records can include the source app, title, preview, timestamps and read or history state. The app uses that information to show and search the items.

You can use manual checking without granting either access. To stop counting, switch it off in Access settings. You can revoke either grant in Android Settings. Existing local records stay until they expire or you delete them.

## Export and share

When you choose **Export data**, the app shows what the JSON export will include and opens Android's document picker. The default export contains available usage, screen and unlock totals, and notification counts for the most recent 30 calendar days, including today. You can also include app rules, Focus schedules and Inbox metadata. Inbox metadata contains source app names as package identifiers, timestamps and handling reasons. Message text, sender names and notification keys stay out of the file. An exported day can also identify the most recent detected notification counting interruption when it falls within the export period.

If weekly image sharing is available, you can choose a recipient in Android's share sheet. The image contains summary statistics. A document provider or recipient you choose can store, sync or forward the copy according to its own settings and policies.

## Storage and deletion

The app keeps records in Android's private app storage and configures Android backup and device-transfer exclusions. Inbox retention defaults to 30 days and can be set to 7, 30 or 90 days. The app keeps Insights history for about 12 months and removes older history during scheduled maintenance.

Choose **Access settings → Delete all data** to clear app records and preferences and return to first-run setup. You can manage Android grants separately in Android Settings. Delete exported or shared copies at the destination where you saved or sent them.

## Contact

For privacy questions about Distraction Manager, contact [privacy contact].

## Play submission notes

The optimized build inspected for this draft has no INTERNET permission, automatic notification holding or digest posting. Its weekly share action is unavailable with the empty default download URL. The policy's conditional sharing language covers the implemented user flow if a later build supplies a URL.

| Play Console topic | Draft answer and basis |
| --- | --- |
| Data collected | No, for the inspected build. Automatic processing stays on the device. Check any additional enabled path against Play's collection definition before submission. |
| Data shared | No, for the inspected build. Export is an explicit user action with a preview and user-selected destination. Play's user-initiated sharing exception applies where the user reasonably expects the transfer. Review the actual share and export paths in the delivered build. |
| Account creation | The app offers no account creation. |
| Local deletion | Access settings offers Delete all data. The publisher does not store a server copy. User-chosen destinations control their own copies. |

Fill in the publication fields with the Play publisher's details and host the policy at a public HTTPS URL. Add that URL to the Play listing and supply it as the Gradle property `privacyPolicyUrl` when building the distribution artifacts. The app's **Privacy and data** screen shows **Open privacy policy** when a valid URL is configured. Verify the link and the final answers against the store-signed artifact and its enabled features, including any changes to holding, digest delivery, weekly sharing or off-device processing. [Play User Data policy](https://support.google.com/googleplay/android-developer/answer/10144311) · [Play Data safety](https://support.google.com/googleplay/android-developer/answer/10787469)

Use the approved privacy policy URL and weekly download URL to compare the packaged values in a distribution APK or the base APK from a Play split set. Supply the download link to Gradle as `weeklyShareDownloadUrl`.

```sh
python3 scripts/verify_release_links.py \
  "$ANDROID_HOME/build-tools/35.0.0/aapt2" "$BASE_APK" \
  "$APPROVED_PRIVACY_POLICY_URL" "$APPROVED_WEEKLY_DOWNLOAD_URL"
```

Open the policy link and the download link from the installed distribution build to verify their public availability and destination. Use the published publisher details and store listing for that check.
