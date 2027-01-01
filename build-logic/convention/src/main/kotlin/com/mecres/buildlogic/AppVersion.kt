package com.mecres.buildlogic

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** versionName = build date YYYY.MM.DD. versionCode = a build number that started at 10 and goes up by [AppVersion.STEP]. */
object AppVersion {
    const val FIRST_CODE = 10

    /**
     * How far bumpVersion moves the code. Two, so the legacy build (Android 8 and 9) can take the code just below
     * the modern build's without ever reusing a code Play has seen (Arif, 30 Dec 2026; docs/legacy-android-8-9.md).
     */
    const val STEP = 2

    /** Google Play's largest versionCode. */
    const val MAX_CODE = 2_100_000_000

    private val nameFormat = DateTimeFormatter.ofPattern("yyyy.MM.dd")

    fun versionName(date: LocalDate): String = date.format(nameFormat)

    /**
     * versionCode of the legacy build for Android 8 and 9 (docs/legacy-android-8-9.md): one below the modern build's,
     * because Play gives a phone the highest code it can install and the build for the higher API level must have the
     * higher code. Never below 1.
     */
    fun legacyCode(modernCode: Int): Int {
        require(modernCode in FIRST_CODE..MAX_CODE) { "versionCode out of range: $modernCode" }
        return modernCode - 1
    }
}

data class VersionState(val date: LocalDate, val code: Int) {
    init {
        require(code in AppVersion.FIRST_CODE..AppVersion.MAX_CODE) { "versionCode out of range: $code" }
    }

    fun next(today: LocalDate): VersionState {
        check(!today.isBefore(date)) { "build date $today is before the last build date $date" }
        return VersionState(today, code + AppVersion.STEP)
    }

    fun toProperties(): String =
        "# Last build. versionCode only goes up: ./gradlew bumpVersion adds two before each release build.\n" +
            "date=$date\ncode=$code\n"

    companion object {
        fun parse(text: String): VersionState? {
            val map = text.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
                .mapNotNull { line -> line.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0].trim() to it[1].trim() } }
                .toMap()
            val d = map["date"] ?: return null
            val c = map["code"]?.toIntOrNull() ?: return null
            return VersionState(LocalDate.parse(d), c)
        }
    }
}
