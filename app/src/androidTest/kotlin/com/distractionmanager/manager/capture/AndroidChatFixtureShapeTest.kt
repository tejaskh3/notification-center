package com.distractionmanager.manager.capture

import android.app.Notification
import android.app.Person
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.distractionmanager.manager.ChatFixtureFieldRelation
import com.distractionmanager.manager.compareAndroidChatFixtures
import com.distractionmanager.manager.readAndroidChatFixtureShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidChatFixtureShapeTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val self = Person.Builder().setName("Synthetic local account").build()

    @Test
    fun historicAndOlderCurrentSendersDoNotSupplyLastMessageFields() {
        val identified =
            Person
                .Builder()
                .setName("Synthetic sender")
                .setKey("fixture-key")
                .setUri("fixture:sender")
                .build()
        val namesake = Person.Builder().setName("Synthetic sender").build()
        val style =
            Notification
                .MessagingStyle(self)
                .setGroupConversation(true)
                .addHistoricMessage(Notification.MessagingStyle.Message("Synthetic history", 10, identified))
                .addMessage("Synthetic previous message", 20, identified)
                .addMessage("Synthetic latest message", 30, namesake)

        val shape = checkNotNull(readAndroidChatFixtureShape(context, build(style)))
        assertEquals(2, shape.currentMessageCount)
        assertEquals(1, shape.historicMessageCount)
        assertEquals(true, shape.explicitGroup)
        assertTrue(shape.hasShortcut)
        assertTrue(shape.lastCurrentHasText)
        assertFalse(shape.lastCurrentHasSenderKey)
        assertFalse(shape.lastCurrentHasSenderUri)
        assertFalse(shape.lastCurrentHasAttachment)
    }

    @Test
    fun attachmentAndExplicitGroupFlagRemainIndependentOfTitleAndText() {
        val sender =
            Person
                .Builder()
                .setName("Synthetic sender")
                .setKey("fixture-key")
                .build()
        val attachment = Notification.MessagingStyle.Message("", 20, sender)
        attachment.setData("image/png", Uri.parse("content://com.example.synthetic/fixture"))
        val style =
            Notification
                .MessagingStyle(self)
                .setConversationTitle("Synthetic conversation title")
                .setGroupConversation(false)
                .addMessage(attachment)
        val notification = build(style)
        val shape = checkNotNull(readAndroidChatFixtureShape(context, notification))
        assertEquals(false, shape.explicitGroup)
        assertFalse(shape.lastCurrentHasText)
        assertTrue(shape.lastCurrentHasAttachment)
        assertTrue(shape.lastCurrentHasSenderKey)

        notification.extras.remove(Notification.EXTRA_IS_GROUP_CONVERSATION)
        assertNull(checkNotNull(readAndroidChatFixtureShape(context, notification)).explicitGroup)
        notification.extras.putString(Notification.EXTRA_MESSAGES, "Invalid fixture messages")
        assertNull(readAndroidChatFixtureShape(context, notification))
    }

    @Test
    fun groupSummaryIsExcludedEvenWithAMessagingStylePayload() {
        val style = Notification.MessagingStyle(self).addMessage("Synthetic payload", 20, self)
        val notification = build(style).apply { flags = flags or Notification.FLAG_GROUP_SUMMARY }
        assertNull(readAndroidChatFixtureShape(context, notification))
    }

    @Test
    fun identityComparisonDistinguishesRenamesNamesakesAndUnavailableFields() {
        fun message(
            name: String,
            key: String?,
            shortcut: String,
            uri: String? = null,
        ): Notification {
            val sender =
                Person
                    .Builder()
                    .setName(name)
                    .setKey(key)
                    .setUri(uri)
                    .build()
            return build(Notification.MessagingStyle(self).addMessage("Synthetic message", 20, sender), shortcut)
        }

        val first = message("Synthetic original", "fixture-key", "fixture-group", "fixture:sender")
        val renamed = message("Synthetic renamed", "fixture-key", "fixture-group", "fixture:sender")
        val namesake = message("Synthetic original", "another-key", "another-group", "fixture:other")
        val missing = message("Synthetic original", null, "fixture-group")

        val same = checkNotNull(compareAndroidChatFixtures(context, first, renamed))
        assertEquals(ChatFixtureFieldRelation.SAME, same.shortcut)
        assertEquals(ChatFixtureFieldRelation.SAME, same.lastCurrentSenderKey)
        assertEquals(ChatFixtureFieldRelation.SAME, same.lastCurrentSenderUri)

        val different = checkNotNull(compareAndroidChatFixtures(context, first, namesake))
        assertEquals(ChatFixtureFieldRelation.DIFFERENT, different.shortcut)
        assertEquals(ChatFixtureFieldRelation.DIFFERENT, different.lastCurrentSenderKey)
        assertEquals(ChatFixtureFieldRelation.DIFFERENT, different.lastCurrentSenderUri)

        val unavailable = checkNotNull(compareAndroidChatFixtures(context, first, missing))
        assertEquals(ChatFixtureFieldRelation.SAME, unavailable.shortcut)
        assertEquals(ChatFixtureFieldRelation.UNAVAILABLE, unavailable.lastCurrentSenderKey)
        assertEquals(ChatFixtureFieldRelation.UNAVAILABLE, unavailable.lastCurrentSenderUri)
        missing.extras.putString(Notification.EXTRA_MESSAGES, "Malformed fixture")
        assertNull(compareAndroidChatFixtures(context, first, missing))
    }

    private fun build(
        style: Notification.MessagingStyle,
        shortcut: String = "fixture-shortcut",
    ): Notification =
        Notification
            .Builder(context, "synthetic-fixture")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setShortcutId(shortcut)
            .setStyle(style)
            .build()
}
