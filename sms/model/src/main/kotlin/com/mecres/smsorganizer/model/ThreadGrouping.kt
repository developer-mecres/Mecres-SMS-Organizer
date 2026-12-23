package com.mecres.smsorganizer.model

/** One row per conversation: its newest message, unread if anything in the conversation is unread. */
fun latestPerThread(messages: List<MessageSummary>): List<MessageSummary> =
    messages.groupBy { it.threadId }.values
        .map { thread -> thread.maxBy { it.dateMillis }.copy(unread = thread.any { it.unread }) }
        .sortedByDescending { it.dateMillis }
