package com.mecres.smsorganizer.telephony

import android.app.role.RoleManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Stands in for the Telephony provider. */
class FakeSmsProvider : ContentProvider() {
    private val db by lazy {
        SQLiteDatabase.create(null).apply {
            execSQL("CREATE TABLE sms (_id INTEGER PRIMARY KEY, thread_id INTEGER, address TEXT, body TEXT, date INTEGER, read INTEGER, seen INTEGER, type INTEGER, status INTEGER, error_code INTEGER, sub_id INTEGER, date_sent INTEGER DEFAULT 0)")
        }
    }
    var refuseLimit = false
    override fun onCreate() = true
    fun clear() { db.delete("sms", null, null) }
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        require(!refuseLimit || "LIMIT" !in sort.orEmpty()) { "Invalid token LIMIT" }
        val where = listOfNotNull(selection?.let { "($it)" }, "type = 1".takeIf { uri.path == "/inbox" }).joinToString(" AND ")
        return db.query("sms", projection, where.ifEmpty { null }, args, null, null, sort)
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri {
        val row = ContentValues(values)
        if (!row.containsKey("thread_id")) row.put("thread_id", 99)
        return Uri.parse("content://sms/${db.insert("sms", null, row)}")
    }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = db.update("sms", values, selection, args)
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun getType(uri: Uri): String? = null
}

@RunWith(RobolectricTestRunner::class)
class InboxRepositoryTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val repo = InboxRepository(ctx, MessageSorter(ctx), ContactNames(ctx))
    private lateinit var provider: FakeSmsProvider

    @Before fun setUp() {
        provider = Robolectric.buildContentProvider(FakeSmsProvider::class.java).create("sms").get()
    }

    private fun holdRole() = shadowOf(ctx.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)

    private fun add(id: Long, thread: Long, body: String?, read: Int = 1, type: Int = 1, address: String? = "+15550100") {
        provider.insert(Uri.parse("content://sms"), ContentValues().apply {
            put("_id", id); put("thread_id", thread); put("address", address); put("body", body)
            put("date", id * 1000); put("read", read); put("seen", read); put("type", type)
        })
    }

    @Test fun oneRowPerThreadNewestFirstAndUnreadFromOlderMessages() = runBlocking {
        holdRole()
        add(1, 7, "older unread", read = 0)
        add(2, 8, "123456 is your OTP for login. Do not share it.")
        add(3, 7, "newest")
        val items = repo.inbox().first().items
        assertThat(items.map { it.snippet }).containsExactly("newest", "123456 is your OTP for login. Do not share it.").inOrder()
        assertThat(items[0].unread).isTrue()
        assertThat(items[1].unread).isFalse()
        assertThat(items[1].isOtp).isTrue()
        assertThat(items[1].category).isEqualTo(Category.OTP)
    }

    @Test fun aDeviceCheckTextWeSentIsAServiceMessage() = runBlocking {
        holdRole()
        add(1, 7, "HDFCUPI XtXIxBiQngQT8td3AAAABBBBCCCC0%2FnEOv4aTr9", type = 2)
        add(2, 8, "see you at five", type = 2, address = "+15550101")
        assertThat(repo.inbox().first().items.map { it.category }).containsExactly(Category.PERSONAL, Category.SERVICES).inOrder()
    }

    @Test fun aPictureWithoutTextDoesNotHideTheTextToMove() = runBlocking {
        holdRole()
        Robolectric.buildContentProvider(FakeMmsProvider::class.java).create("mms")
        add(1, 7, "123456 is your OTP for login. Do not share it.")
        ctx.contentResolver.insert(Uri.parse("content://mms"), ContentValues().apply {
            put("thread_id", 7); put("msg_box", 1); put("m_type", 132); put("date", 50); put("read", 1)
        })
        assertThat(repo.conversation(7).first()!!.messages.first().id).isLessThan(0)
        assertThat(repo.categoryTarget(7, null)!!.messageId).isEqualTo(1)
        // The list files the conversation by the same text, so moving it moves the conversation.
        assertThat(repo.inbox(quickFirst = false).first().items.single().category).isEqualTo(Category.OTP)
    }

    @Test fun nothingToMoveWhenWeOnlyWroteToTheThread() = runBlocking {
        holdRole()
        add(1, 7, "see you at five", type = 2)
        assertThat(repo.categoryTarget(7, null)).isNull()
    }

    @Test fun nullAddressAndBodyDoNotFail() = runBlocking {
        holdRole()
        add(1, 7, null, address = null)
        assertThat(repo.inbox().first().items).hasSize(1)
    }

    @Test fun nothingIsReadWithoutTheSmsRole() = runBlocking {
        add(1, 7, "hello", read = 0)
        assertThat(repo.inbox().first().items).isEmpty()
        assertThat(repo.conversation(7).first()).isNull()
        assertThat(repo.markRead(7, 1)).isEqualTo(0)
    }

    @Test fun conversationHasSentAndReceivedButNoDrafts() = runBlocking {
        holdRole()
        add(1, 7, "in", read = 0)
        add(2, 7, "out", type = 2)
        add(3, 7, "draft", type = 3)
        val c = repo.conversation(7).first()!!
        assertThat(c.messages.map { it.body }).containsExactly("out", "in").inOrder()
        assertThat(c.messages.map { it.incoming }).containsExactly(false, true).inOrder()
        assertThat(c.title).isEqualTo("+15550100")
    }

    @Test fun markReadLeavesNewerMessagesAndOtherThreadsUnread() = runBlocking {
        holdRole()
        add(1, 7, "seen", read = 0)
        add(2, 7, "arrived later", read = 0)
        add(3, 8, "other", read = 0)
        assertThat(repo.markRead(7, 1)).isEqualTo(1)
        assertThat(repo.conversation(7).first()!!.messages.map { it.unread }).containsExactly(true, false).inOrder()
        assertThat(repo.conversation(8).first()!!.messages.single().unread).isTrue()
    }

    @Test fun aThreadWithOnlySentMessagesIsListedAndAReplyKeepsTheCategory() = runBlocking {
        holdRole()
        add(1, 7, "123456 is your OTP for login. Do not share it.")
        add(2, 7, "thanks", type = 2)
        add(3, 8, "hello there", type = 2)
        val items = repo.inbox().first().items
        assertThat(items.map { it.snippet }).containsExactly("hello there", "thanks").inOrder()
        assertThat(items[1].category).isEqualTo(Category.OTP)
        assertThat(items[0].unread).isFalse()
    }

    @Test fun searchFindsTextAndTreatsWildcardsAsText() = runBlocking {
        holdRole()
        add(1, 7, "50% off today")
        add(2, 8, "500 rupees due")
        assertThat(repo.search("50%").map { it.id }).containsExactly(1L)
        assertThat(repo.search("RUPEES").map { it.id }).containsExactly(2L)
        assertThat(repo.search("x")).isEmpty()
    }

    @Test fun aStarredMessageMarksItsThread() = runBlocking {
        holdRole()
        add(1, 7, "keep this")
        Stars(ApplicationProvider.getApplicationContext()).toggle(1)
        assertThat(repo.inbox().first().items.single().isStarred).isTrue()
        assertThat(repo.conversation(7).first()!!.messages.single().starred).isTrue()
    }

    @Test fun theNewestConversationsComeFirstThenAllOfThem() = runBlocking {
        holdRole()
        for (n in 1L..400L) add(n, thread = n, body = "text $n", address = "+1555${1000000 + n}")
        val (quick, all) = repo.inbox().take(2).toList()
        assertThat(quick.complete).isFalse()
        assertThat(quick.items).hasSize(InboxRepository.FIRST_ROWS)
        assertThat(quick.items.first().snippet).isEqualTo("text 400")
        assertThat(all.complete).isTrue()
        assertThat(all.items).hasSize(400)
        assertThat(all.items.map { it.snippet }).isEqualTo((400 downTo 1).map { "text $it" }) // texts are read apart from the rows
    }

    @Test fun aProviderThatRefusesLimitStillGivesTheFirstConversations() = runBlocking {
        holdRole()
        provider.refuseLimit = true
        for (n in 1L..150L) add(n, thread = n, body = "text $n", address = "+1555${1000000 + n}")
        val quick = repo.inbox().first()
        assertThat(quick.items).hasSize(InboxRepository.FIRST_ROWS)
        assertThat(quick.items.first().snippet).isEqualTo("text 150")
    }

    @Test fun afterARestartTheListIsSortedTheSame() = runBlocking {
        holdRole()
        add(1, 7, "123456 is your OTP for login. Do not share it.")
        add(2, 8, "hello there")
        fun view(inbox: Inbox) = inbox.items.map { listOf(it.category, it.isOtp, it.isScam) }
        val before = repo.inbox().take(2).toList().last()
        val restarted = InboxRepository(ctx, MessageSorter(ctx), ContactNames(ctx)).inbox().take(2).toList().last()
        assertThat(view(restarted)).isEqualTo(view(before))
        assertThat(restarted.items.last().isOtp).isTrue()
    }

    /** Android gives the id of a deleted message to the next one. */
    @Test fun aNewTextWithAnOldIdIsSortedByItsOwnContent() = runBlocking {
        val sorter = MessageSorter(ctx)
        assertThat(sorter.sort(1, "AD-HDFCBK", "123456 is your OTP for login. Do not share it.", false).isOtp).isTrue()
        assertThat(sorter.sort(1, "+15550100", "see you at dinner", false).isOtp).isFalse()
    }

    @Test fun blockedNumbersMatchLikeOneByOne() {
        val blocked = listOf("+91 98765 43210", "12345", "VM-SPAM")
        val index = BlockedNumbersIndex(blocked)
        for (address in listOf("9876543210", "+919876543210", "12345", "54321", "VM-SPAM", "AD-SPAM", "", "9876543211")) {
            assertThat(address in index).isEqualTo(blocked.any { MmsStore.sameNumber(it, address) })
        }
        assertThat("" in BlockedNumbersIndex(emptyList())).isFalse()
    }
}
