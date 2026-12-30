package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.junit.Test

/**
 * Android's regex engine (ICU) refuses some Java regex flags that the desktop JVM and CI accept, and a regex is
 * usually built when its class loads, so one such flag breaks the whole feature on a phone while every JVM test
 * passes. Found on the emulator, 30 Dec 2026: `(?U)` in [CommunityPayloads] stopped every category change from
 * showing Undo or being shared. This test reads the app's own sources, because no JVM test can run ICU itself.
 */
class AndroidRegexTest {
    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }

    /** Inline `(?U)` or any inline flag group holding U, and the two flags Android documents as unsupported. */
    private val unsupported = listOf(
        Regex("""\(\?[a-zA-Z]*U[a-zA-Z]*[):]"""),
        Regex("""UNICODE_CHARACTER_CLASS"""),
        Regex("""\bCANON_EQ\b"""),
    )

    @Test fun noAppSourceUsesARegexFlagAndroidRefuses() {
        val sources = root.walkTopDown()
            .onEnter { it.name != "build" && it.name != ".gradle" && it.name != "node_modules" && it.name != "test" && it.name != "androidTest" }
            .filter { it.isFile && it.extension == "kt" && "/src/main/" in it.invariantSeparatorsPath }
            .toList()
        assertWithMessage("found no app sources under $root").that(sources.size).isGreaterThan(50)
        val found = sources.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line -> if (unsupported.any { it.containsMatchIn(line) }) "${f.relativeTo(root)}:${i + 1}: ${line.trim()}" else null }
        }
        assertWithMessage("regex flags Android refuses (use explicit character classes instead)").that(found).isEmpty()
    }

    @Test fun theCheckItselfCatchesTheFlagThatBrokeTheEmulator() {
        assertThat(unsupported.any { it.containsMatchIn("""private val spaces = Regex("(?U)\\s+")""") }).isTrue()
        assertThat(unsupported.any { it.containsMatchIn("""Regex("(?iU)abc")""") }).isTrue()
        assertThat(unsupported.any { it.containsMatchIn("""Regex("(?i)abc")""") }).isFalse()
        assertThat(unsupported.any { it.containsMatchIn("""Regex("(?<name>x)")""") }).isFalse()
    }

    /** The Worker's cleanName uses JavaScript's \s, which takes in all of these; the phone must clean names the same way. */
    @Test fun everyKindOfSpaceTheWorkerFoldsIsFoldedOnThePhoneToo() {
        val spaces = listOf('\t', '\n', '\u000B', '\u000C', '\r', '\u00A0', '\u1680', '\u2000', '\u2005', '\u200A', '\u2028', '\u2029', '\u202F', '\u205F', '\u3000', '\uFEFF')
        for (c in spaces) {
            assertWithMessage("U+%s", "%04X".format(c.code)).that(CommunityPayloads.cleanVendorName("Cafe${c}${c}Noir")).isEqualTo("cafe noir")
        }
    }
}
