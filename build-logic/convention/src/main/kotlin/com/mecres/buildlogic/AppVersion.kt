package com.mecres.buildlogic

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** versionName = YYYY.MM.DD, versionCode = YYYYMMDDNN (NN = same-day counter 01..99). Handoff S8. */
object AppVersion {
    private val nameFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd")

    fun versionName(date: LocalDate): String = date.format(nameFormat)

    fun versionCode(date: LocalDate, counter: Int): Int {
        require(counter in 1..99) { "same-day counter must be 1..99, was $counter" }
        return (date.year * 10_000 + date.monthValue * 100 + date.dayOfMonth) * 100 + counter
    }
}

data class VersionState(val date: LocalDate, val counter: Int) {
    fun next(today: LocalDate): VersionState = when {
        today.isBefore(date) -> error("build date $today is before the last build date $date")
        today == date -> {
            check(counter < 99) { "99 builds already made on $date" }
            copy(counter = counter + 1)
        }
        else -> VersionState(today, 1)
    }

    fun toProperties(): String =
        "# Same-day build counter for versionCode YYYYMMDDNN. CI bumps it with ./gradlew bumpVersion.\n" +
            "date=$date\ncounter=$counter\n"

    companion object {
        fun parse(text: String): VersionState? {
            val map = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .mapNotNull { line -> line.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }
                .toMap()
            val d = map["date"] ?: return null
            val c = map["counter"]?.toIntOrNull() ?: return null
            return VersionState(LocalDate.parse(d), c)
        }
    }
}
