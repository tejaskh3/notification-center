package com.distractionmanager.manager.capture

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Telephony
import android.service.notification.StatusBarNotification
import android.widget.RemoteViews
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.CaptureDecision
import com.distractionmanager.domain.capture.CaptureDisposition
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.domain.capture.CaptureRuleMatch
import com.distractionmanager.domain.capture.FocusHold
import com.distractionmanager.domain.capture.SafetyDecision
import com.distractionmanager.domain.capture.SafetyEvidence
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.domain.capture.evaluateCapturePolicy
import com.distractionmanager.domain.capture.evaluateNotificationSafety
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeNotNull
import org.junit.Test

class AndroidSafetyEvidenceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val sender = Person.Builder().setName("Synthetic sender").build()

    @Test
    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.S)
    fun frameworkCallStyleBypassesFocusWithoutCategoryOrMessageText() {
        val action =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent("com.distractionmanager.manager.TEST_CALL").setPackage(context.packageName),
                PendingIntent.FLAG_IMMUTABLE,
            )
        try {
            val call = builder().setStyle(Notification.CallStyle.forIncomingCall(sender, action, action)).build()
            call.category = null
            call.extras.remove(Notification.EXTRA_TEXT)
            val evidence = readAndroidSafetyEvidence(context, call, SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL)
            val decision = evaluateCapturePolicy(CapturePolicyInput(evidence, focusHold = FocusHold(1)))

            assertEquals(CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT)), decision)
        } finally {
            action.cancel()
        }
    }

    @Test
    fun debitReceiptWithCashbackBypassesFocusWithoutCommerceOptIn() {
        for (amount in listOf("₹500", "₹ ५००")) {
            val alert = builder().setContentText("$amount debited from your account. Cashback was applied.").build()
            val evidence = readAndroidSafetyEvidence(context, alert, SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL)
            val decision = evaluateCapturePolicy(CapturePolicyInput(evidence, focusHold = FocusHold(1)))

            assertEquals(CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT)), decision)
        }
    }

    @Test
    fun verificationCodeWithDevanagariDigitsBypassesFocus() {
        val alert = builder().setContentText("आपका OTP है १२३४५६।").build()
        val evidence = readAndroidSafetyEvidence(context, alert, SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL)
        val decision = evaluateCapturePolicy(CapturePolicyInput(evidence, focusHold = FocusHold(1)))

        assertEquals(CaptureDecision.Apply(CaptureRuleMatch(CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT)), decision)
    }

    @Test
    fun olderProtectedMessageInHistoryProtectsWholeNotification() {
        val style =
            Notification
                .MessagingStyle(sender)
                .addHistoricMessage(Notification.MessagingStyle.Message(VERIFICATION, 10, sender))
                .addMessage(Notification.MessagingStyle.Message(ROUTINE, 20, sender))

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(builder().setStyle(style).build()))
    }

    @Test
    fun olderProtectedMessageAmongCurrentMessagesProtectsWholeNotification() {
        val style =
            Notification
                .MessagingStyle(sender)
                .addMessage(VERIFICATION, 10, sender)
                .addMessage(ROUTINE, 20, sender)

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(builder().setStyle(style).build()))
    }

    @Test
    fun defaultClassifierProtectsVerificationInAnOlderMessage() {
        val style =
            Notification
                .MessagingStyle(sender)
                .addMessage(VERIFICATION, 10, sender)
                .addMessage(ROUTINE, 20, sender)
        val evidence =
            readAndroidSafetyEvidence(
                context,
                builder().setStyle(style).build(),
                SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL,
            )

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluateNotificationSafety(evidence))
    }

    @Test
    fun redactedSmsContentStaysVisibleWhenCallerReportsSensitiveSource() {
        val alert = builder().setContentTitle("New message").setContentText("Content hidden").build()

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluate(alert, SourceSafetyContext.POSSIBLE_SAFETY_ALERT))
    }

    @Test
    fun wrongTypeInAlertTextLeavesOriginalVisibleDespiteRoutineFallback() {
        val textKeys = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT, Notification.EXTRA_TEXT_LINES)
        for (key in textKeys) {
            val alert = builder().setContentText(ROUTINE).build()
            alert.extras.putInt(key, 1)

            assertEquals(key, SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluate(alert))
        }
    }

    @Test
    fun malformedFieldDoesNotHideProtectedTextInAnotherField() {
        val alert = builder().setContentText(VERIFICATION).build()
        alert.extras.putInt(Notification.EXTRA_TITLE, 1)

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(alert))
    }

    @Test
    fun verificationInExpandedTitleOrSummaryProtectsRoutineBody() {
        val styles =
            listOf(
                Notification.BigTextStyle().setBigContentTitle(VERIFICATION).bigText(ROUTINE),
                Notification.BigTextStyle().setSummaryText(VERIFICATION).bigText(ROUTINE),
            )
        for (style in styles) {
            val alert = builder().setContentText(ROUTINE).setStyle(style).build()
            assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(alert))
        }
    }

    @Test
    fun verificationInSubtextProtectsRoutineBody() {
        val alert = builder().setContentText(ROUTINE).setSubText(VERIFICATION).build()

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(alert))
    }

    @Test
    @Suppress("DEPRECATION")
    fun verificationInLegacyInfoTextProtectsRoutineBody() {
        val alert = builder().setContentText(ROUTINE).setContentInfo(VERIFICATION).build()

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(alert))
    }

    @Test
    fun routineSubtextAloneCannotClearASensitiveAlert() {
        val alert = builder().setSubText(ROUTINE).build()

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluate(alert, SourceSafetyContext.POSSIBLE_SAFETY_ALERT))
    }

    @Test
    fun opaqueNotificationLayoutsStayVisibleDespiteRoutineFallbackText() {
        val layout =
            RemoteViews(context.packageName, android.R.layout.simple_list_item_1).apply {
                setTextViewText(android.R.id.text1, VERIFICATION)
            }
        val alerts =
            listOf(
                builder().setContentText(ROUTINE).setCustomContentView(layout).build(),
                builder().setContentText(ROUTINE).setCustomBigContentView(layout).build(),
                builder().setContentText(ROUTINE).setCustomHeadsUpContentView(layout).build(),
            )

        for (alert in alerts) {
            assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluate(alert))
        }
    }

    @Test
    fun verificationInInboxStyleLineProtectsTheWholeNotification() {
        val style = Notification.InboxStyle().addLine(VERIFICATION).addLine(ROUTINE)
        val alert = builder().setStyle(style).setContentText(ROUTINE).build()

        assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(alert))
    }

    @Test
    fun wrongTypeInMessageExtraLeavesOriginalVisible() {
        val alert = builder().setContentText(ROUTINE).build()
        alert.extras.putString(Notification.EXTRA_MESSAGES, "Invalid synthetic message metadata")

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluate(alert))
    }

    @Test
    fun invalidHistoryCannotBeOverriddenByRoutineCurrentMessage() {
        val style = Notification.MessagingStyle(sender).addMessage(ROUTINE, 20, sender)
        val alert = builder().setStyle(style).build()
        alert.extras.putParcelableArray(Notification.EXTRA_HISTORIC_MESSAGES, arrayOf(Bundle()))

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluate(alert))
    }

    @Test
    fun missingMessageArrayCannotBeOverriddenByRoutineFallbackText() {
        val style = Notification.MessagingStyle(sender).addMessage(ROUTINE, 20, sender)
        val alert = builder().setStyle(style).build()
        alert.extras.remove(Notification.EXTRA_MESSAGES)

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluate(alert))
    }

    @Test
    fun groupSummaryRemainsVisible() {
        val alert =
            builder()
                .setGroup("fixture")
                .setGroupSummary(true)
                .setContentText(ROUTINE)
                .build()

        assertEquals(SafetyDecision.LEAVE_GROUP_SUMMARY, evaluate(alert))
    }

    @Test
    fun callsAlarmsAndOngoingNavigationPassThrough() {
        for (category in listOf(Notification.CATEGORY_CALL, Notification.CATEGORY_ALARM, Notification.CATEGORY_NAVIGATION)) {
            val alert = builder().setCategory(category).setOngoing(true).build()

            assertEquals(SafetyDecision.LEAVE_PROTECTED_ALERT, evaluate(alert))
        }
    }

    @Test
    fun verifiedRoutineBodyCanContinueToOtherRules() {
        val alert = builder().setContentTitle("Synthetic title").setContentText(ROUTINE).build()

        assertEquals(SafetyDecision.EVALUATE_OTHER_RULES, evaluate(alert, SourceSafetyContext.POSSIBLE_SAFETY_ALERT))
    }

    @Test
    fun platformDefaultSmsRoleProtectsUnreadableNotification() {
        val smsPackage = installedSmsPackage()
        val alert = builder().setContentText("Content hidden").build()

        val evidence = readCurrentProfileSafetyEvidence(context, postedAlert(smsPackage, alert))

        assertEquals(SafetyDecision.LEAVE_POSSIBLE_SAFETY_ALERT, evaluateNotificationSafety(evidence))
    }

    @Test
    fun unrelatedPackageDoesNotInheritTheSmsRole() {
        installedSmsPackage()
        val alert = builder().setContentText("Content hidden").build()

        val evidence = readCurrentProfileSafetyEvidence(context, postedAlert(context.packageName, alert))

        assertEquals(SafetyDecision.EVALUATE_OTHER_RULES, evaluateNotificationSafety(evidence))
    }

    private fun installedSmsPackage(): String {
        val smsPackage = Telephony.Sms.getDefaultSmsPackage(context)
        val expected = InstrumentationRegistry.getArguments().getString("expectedSmsPackage")
        if (expected != null) {
            assertEquals(expected, smsPackage)
        }
        assumeNotNull(smsPackage)
        return checkNotNull(smsPackage)
    }

    @Suppress("DEPRECATION") // Public framework constructor used only to construct synthetic listener fixtures.
    private fun postedAlert(
        packageName: String,
        notification: Notification,
    ) = StatusBarNotification(
        packageName,
        packageName,
        1,
        null,
        Process.myUid(),
        Process.myPid(),
        0,
        notification,
        Process.myUserHandle(),
        20,
    )

    private fun builder() = Notification.Builder(context, "fixture").setSmallIcon(android.R.drawable.ic_dialog_info)

    private fun evaluate(
        alert: Notification,
        sourceContext: SourceSafetyContext = SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL,
    ): SafetyDecision =
        evaluateNotificationSafety(
            readAndroidSafetyEvidence(context, alert, sourceContext) {
                when (it.toString()) {
                    VERIFICATION -> SafetyEvidence.PROTECTED
                    ROUTINE -> SafetyEvidence.ROUTINE
                    else -> SafetyEvidence.INCONCLUSIVE
                }
            },
        )

    private companion object {
        const val VERIFICATION = "Your synthetic verification code is 000000"
        const val ROUTINE = "Synthetic routine message"
    }
}
