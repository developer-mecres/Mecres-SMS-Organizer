package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class AppScopeTest {
    @Test fun `a failing background launch is handled and later work still runs`() {
        val dispatcher = StandardTestDispatcher()
        val errors = mutableListOf<Throwable>()
        val scope = AppScope.create(dispatcher) { errors += it }
        var ran = false
        scope.launch { error("scan failed with no app list") }
        scope.launch { ran = true }
        TestScope(dispatcher).advanceUntilIdle()
        assertThat(errors.single().message).isEqualTo("scan failed with no app list")
        assertThat(ran).isTrue()
    }

    @Test fun `an error reporter that itself throws doesn't crash either`() {
        val dispatcher = StandardTestDispatcher()
        val scope = AppScope.create(dispatcher) { error("reporter broke") }
        var ran = false
        scope.launch { error("boom") }
        scope.launch { ran = true }
        TestScope(dispatcher).advanceUntilIdle()
        assertThat(ran).isTrue()
    }
}
