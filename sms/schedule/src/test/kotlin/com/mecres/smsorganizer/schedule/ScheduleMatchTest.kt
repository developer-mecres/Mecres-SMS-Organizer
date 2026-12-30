package com.mecres.smsorganizer.schedule

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ScheduleMatchTest {
    private fun item(id: String, batch: String, address: String, people: List<String>, thread: Long? = null, due: Long = 10, state: ScheduleState = ScheduleState.PENDING) =
        ScheduledMessage(id, batch, address, people, "hi", dueAt = due, createdAt = 0, exact = true, threadId = thread, state = state)

    private val all = listOf(
        item("a", "b1", "+1", listOf("+1")),
        item("b", "b2", "+1", listOf("+1", "+2"), due = 5), item("c", "b2", "+2", listOf("+1", "+2"), due = 5),
        item("d", "b3", "+3", listOf("+3"), thread = 7),
        item("e", "b4", "+1", listOf("+1"), thread = 9),
    )

    @Test fun `a one-person chat shows its own texts, not the group's`() {
        assertThat(ScheduleMatch.forConversation(all, threadId = 1, people = setOf("+1")).map { b -> b.map { it.id } }).containsExactly(listOf("a"))
    }

    @Test fun `a group chat shows the batch for exactly its people, as one entry`() {
        assertThat(ScheduleMatch.forConversation(all, threadId = 2, people = setOf("+2", "+1")).map { b -> b.map { it.id } }).containsExactly(listOf("b", "c"))
        assertThat(ScheduleMatch.forConversation(all, threadId = 3, people = setOf("+1", "+2", "+3"))).isEmpty()
    }

    @Test fun `a text written in a conversation shows there only`() {
        assertThat(ScheduleMatch.forConversation(all, threadId = 7, people = setOf("+9")).map { b -> b.map { it.id } }).containsExactly(listOf("d"))
        assertThat(ScheduleMatch.forConversation(all, threadId = 9, people = setOf("+1")).map { b -> b.map { it.id } }).containsExactly(listOf("a"), listOf("e")).inOrder()
    }

    @Test fun `the list puts what needs the user first, then by time`() {
        val failed = item("f", "b5", "+5", listOf("+5"), due = 100, state = ScheduleState.FAILED)
        assertThat(ScheduleMatch.forList(all + failed).map { it.first().batchId }).containsExactly("b5", "b2", "b1", "b3", "b4").inOrder()
    }
}
