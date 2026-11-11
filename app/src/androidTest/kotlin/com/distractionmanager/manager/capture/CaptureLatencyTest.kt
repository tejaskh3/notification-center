package com.distractionmanager.manager.capture

import android.app.Notification
import android.app.Person
import android.content.Context
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.domain.capture.CaptureDecision
import com.distractionmanager.domain.capture.CaptureDisposition
import com.distractionmanager.domain.capture.CapturePolicyInput
import com.distractionmanager.domain.capture.CaptureReason
import com.distractionmanager.domain.capture.CommerceFilterRule
import com.distractionmanager.domain.capture.CommerceSource
import com.distractionmanager.domain.capture.DeliveryMode
import com.distractionmanager.domain.capture.DeliveryModeRule
import com.distractionmanager.domain.capture.NotificationSafetyInput
import com.distractionmanager.domain.capture.SourceSafetyContext
import com.distractionmanager.domain.capture.evaluateCapturePolicy
import com.distractionmanager.domain.capture.matchCommerceText
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureLatencyTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val source = CommerceSource("com.example.synthetic.commerce", 0)
    private val commerceFilter = CommerceFilterRule(1, source, enabled = true)
    private val batchRule = DeliveryModeRule(2, DeliveryMode.BATCH)

    @Test
    fun reportEvaluationLatencyForSyntheticAlerts() {
        val routine = notification(context).setContentText("The study group meets at four.").build()
        val hidden = notification(context).setContentText("Content hidden").build()
        val promoText = "Limited-time offer. Get 20% off."
        val promo = notification(context).setContentText(promoText).build()
        val sender = Person.Builder().setName("Synthetic sender").build()
        val bundle = Notification.MessagingStyle(sender)
        repeat(25) { index ->
            val text = if (index == 0) "Your OTP is 000000." else "Study group message $index."
            bundle.addMessage(Notification.MessagingStyle.Message(text, index.toLong(), sender))
        }
        val chat = notification(context).setStyle(bundle).build()

        measure("routine", CaptureDisposition.BATCH, CaptureReason.APP_MODE) { evaluate(routine) }
        measure("redacted_sensitive", CaptureDisposition.INSTANT, CaptureReason.POSSIBLE_SAFETY_ALERT) {
            evaluate(hidden, sourceContext = SourceSafetyContext.POSSIBLE_SAFETY_ALERT)
        }
        measure("commerce_promotion", CaptureDisposition.MUTE, CaptureReason.COMMERCE_PROMOTION) {
            evaluate(promo, commerceBody = promoText)
        }
        measure("bundled_otp", CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT) { evaluate(chat) }

        @Suppress("DEPRECATION") // The public constructor supplies a synthetic listener fixture.
        val postedChat =
            StatusBarNotification(
                context.packageName,
                context.packageName,
                1,
                null,
                Process.myUid(),
                Process.myPid(),
                0,
                chat,
                Process.myUserHandle(),
                0,
            )
        measure("current_profile_bundled_otp", CaptureDisposition.INSTANT, CaptureReason.PROTECTED_ALERT) {
            evaluate(readCurrentProfileSafetyEvidence(context, postedChat))
        }
    }

    private fun evaluate(
        alert: Notification,
        sourceContext: SourceSafetyContext = SourceSafetyContext.NO_CREDIBLE_SAFETY_SIGNAL,
        commerceBody: String? = null,
    ): CaptureDecision.Apply = evaluate(readAndroidSafetyEvidence(context, alert, sourceContext), commerceBody)

    private fun evaluate(
        safety: NotificationSafetyInput,
        commerceBody: String? = null,
    ): CaptureDecision.Apply =
        evaluateCapturePolicy(
            CapturePolicyInput(
                safety = safety,
                enabledCommerce = commerceBody?.let { matchCommerceText(source, commerceFilter, null, it) },
                appRule = batchRule,
            ),
        ) as CaptureDecision.Apply

    private fun measure(
        fixture: String,
        disposition: CaptureDisposition,
        reason: CaptureReason,
        evaluate: () -> CaptureDecision.Apply,
    ) {
        repeat(200) { evaluate() }
        val samples =
            LongArray(1_000) {
                val start = SystemClock.elapsedRealtimeNanos()
                val match = evaluate().match
                val duration = SystemClock.elapsedRealtimeNanos() - start
                assertEquals(disposition, match.disposition)
                assertEquals(reason, match.reason)
                duration
            }.sortedArray()
        val report = "$fixture n=${samples.size} p50_ns=${samples[499]} p95_ns=${samples[949]} max_ns=${samples.last()}"
        instrumentation.sendStatus(0, Bundle().apply { putString("capture_latency", report) })
    }

    private fun notification(context: Context) = Notification.Builder(context, "synthetic-latency")
}
