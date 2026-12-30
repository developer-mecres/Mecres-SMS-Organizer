package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

class AtomicFilesTest {
    private val dir: File = Files.createTempDirectory("atomic").toFile()

    @Test fun replacesAnExistingFile() {
        val target = File(dir, "a.json").apply { writeText("old") }
        val tmp = File(dir, "a.json.tmp").apply { writeText("new") }
        AtomicFiles.replace(tmp, target)
        assertThat(target.readText()).isEqualTo("new")
        assertThat(tmp.exists()).isFalse()
    }

    @Test fun writesWhenNothingIsThereYetAndMakesTheFolder() {
        val target = File(dir, "sub/b.json")
        AtomicFiles.write(target, "x".toByteArray())
        assertThat(target.readText()).isEqualTo("x")
        AtomicFiles.write(target, "y".toByteArray())
        assertThat(target.readText()).isEqualTo("y")
        assertThat(File(dir, "sub/b.json.tmp").exists()).isFalse()
    }

    @Test fun aReaderAlwaysSeesAWholeFile() {
        val target = File(dir, "c.json")
        AtomicFiles.write(target, "a".repeat(10_000).toByteArray())
        val pool = Executors.newFixedThreadPool(2)
        val done = CountDownLatch(1)
        var torn = 0
        pool.execute {
            repeat(200) { i -> synchronized(this) { AtomicFiles.write(target, (if (i % 2 == 0) "b" else "a").repeat(10_000).toByteArray()) } }
            done.countDown()
        }
        pool.execute {
            while (done.count > 0) {
                val t = runCatching { target.readText() }.getOrNull() ?: continue
                if (t.length != 10_000 || t.toSet().size != 1) torn++
            }
        }
        assertThat(done.await(30, TimeUnit.SECONDS)).isTrue()
        pool.shutdown()
        pool.awaitTermination(5, TimeUnit.SECONDS)
        assertThat(torn).isEqualTo(0)
    }
}
