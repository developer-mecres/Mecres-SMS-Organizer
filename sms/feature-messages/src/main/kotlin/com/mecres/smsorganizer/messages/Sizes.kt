package com.mecres.smsorganizer.messages

import java.util.Locale

/** A file size as the person sees it before and while sending, e.g. "0.23 MB". */
fun megabytes(bytes: Long): String = String.format(Locale.getDefault(), "%.2f MB", bytes / 1_048_576.0)
