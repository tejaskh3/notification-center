package com.distractionmanager.manager.storage

import androidx.room.ColumnInfo
import com.distractionmanager.domain.capture.SenderIdScope
import com.distractionmanager.domain.capture.VerifiedSenderId

internal enum class InboxSenderIdKind {
    STABLE_ID,
    CONFIRMED_PHONE,
}

/** Interpret this identity within the Inbox row's source package and profile. */
internal data class InboxVerifiedSender(
    @ColumnInfo(name = "Kind") val kind: InboxSenderIdKind,
    @ColumnInfo(name = "Scope") val scope: SenderIdScope,
    @ColumnInfo(name = "Value") val value: String,
) {
    fun toVerifiedSenderId(): VerifiedSenderId =
        when (kind) {
            InboxSenderIdKind.STABLE_ID -> VerifiedSenderId.StableId(value, scope)
            InboxSenderIdKind.CONFIRMED_PHONE -> VerifiedSenderId.ConfirmedPhone(value, scope)
        }

    companion object {
        fun from(sender: VerifiedSenderId): InboxVerifiedSender =
            when (sender) {
                is VerifiedSenderId.StableId -> InboxVerifiedSender(InboxSenderIdKind.STABLE_ID, sender.scope, sender.value)
                is VerifiedSenderId.ConfirmedPhone -> InboxVerifiedSender(InboxSenderIdKind.CONFIRMED_PHONE, sender.scope, sender.number)
            }
    }
}
