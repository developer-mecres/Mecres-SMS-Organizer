package com.mecres.smsorganizer.model

/** Chip-level categories. The classifier's labels map onto these (docs/decisions.md D-004). */
enum class Category { PERSONAL, TRANSACTIONS, PROMOTIONS, OTP, SERVICES, GOVERNMENT, UNKNOWN }

enum class MessageKind { SMS, MMS }

/**
 * Where a shown category came from, for the handshake mark (Arif, 29 Dec 2026). [COMMUNITY]: the community's agreed
 * format, not touched by the user (grey handshake). [SHARED]: the user's own choice, which they shared with the
 * community (teal handshake with an up arrow). [NONE]: the rules, or the user's own choice that was not shared.
 */
enum class CategoryOrigin { NONE, COMMUNITY, SHARED }

data class MessageId(val kind: MessageKind, val providerId: Long)

/** What the Messages list needs about one message (from the Room index + provider). */
data class MessageSummary(
    val id: MessageId,
    val threadId: Long,
    val address: String,
    val category: Category,
    val isStarred: Boolean,
    val participantCount: Int,
    val isScam: Boolean,
    val senderBlocked: Boolean,
    val isOtp: Boolean,
    val dateMillis: Long,
    val snippet: String,
    val unread: Boolean,
    val categoryOrigin: CategoryOrigin = CategoryOrigin.NONE,
)

data class SearchHit(val id: Long, val threadId: Long, val title: String, val snippet: String, val dateMillis: Long)

/** Filter chips in the approved order (Arif). */
enum class MessageFilter(val analyticsName: String) {
    ALL("all"), PERSONAL("personal"), TRANSACTIONS("transactions"), PROMOTIONS("promotions"), OTP("otp"),
    STARRED("starred"), SERVICES("services"), GOVERNMENT("government"), GROUPS("groups"), SCAM("scam");

    fun matches(m: MessageSummary): Boolean {
        if (m.senderBlocked) return false
        return when (this) {
            ALL -> true
            PERSONAL -> m.category == Category.PERSONAL && !m.isScam
            TRANSACTIONS -> m.category == Category.TRANSACTIONS
            PROMOTIONS -> m.category == Category.PROMOTIONS
            OTP -> m.isOtp
            STARRED -> m.isStarred
            SERVICES -> m.category == Category.SERVICES
            GOVERNMENT -> m.category == Category.GOVERNMENT
            GROUPS -> m.participantCount > 1
            SCAM -> m.isScam
        }
    }

    companion object {
        val DEFAULT = ALL

        /** Unread counts for the red dots on chips. */
        fun unreadCounts(list: List<MessageSummary>): Map<MessageFilter, Int> =
            entries.associateWith { f -> list.count { it.unread && f.matches(it) } }.filterValues { it > 0 }
    }
}

/** [id] is the SMS row id, or minus the MMS row id (the two tables number their rows separately). */
data class ConversationMessage(
    val id: Long, val body: String, val dateMillis: Long, val incoming: Boolean, val unread: Boolean, val isScam: Boolean, val sendState: SendState? = null,
    /** Who wrote it, in group conversations only. */
    val sender: String? = null,
    val attachments: List<Attachment> = emptyList(),
    val download: DownloadState? = null,
    /** From a stranger we never wrote to: photos are decoded only after a tap. */
    val hidePhotos: Boolean = false,
    val starred: Boolean = false,
    /** The emoji this person put on the message. */
    val reaction: String? = null,
)

/** [sizeBytes] is filled in only while the message is being sent; 0 otherwise. */
data class Attachment(val partId: Long, val mime: String, val name: String, val sizeBytes: Long = 0) {
    val isAudio: Boolean get() = mime.startsWith("audio/")
    val isVideo: Boolean get() = mime.startsWith("video/")
    val isImage: Boolean get() = mime in setOf("image/jpeg", "image/jpg", "image/png", "image/gif", "image/webp")
}

enum class DownloadState { WAITING, DOWNLOADING, FAILED, EXPIRED }

enum class SendState { SENDING, SENT, DELIVERED, FAILED }

data class ContactNumber(val name: String, val number: String)

/** One thread, newest message first. [address] lists every member of a group, comma separated. */
data class Conversation(val threadId: Long, val address: String, val title: String, val messages: List<ConversationMessage>)
