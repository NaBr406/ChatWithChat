package cn.nabr.chatwithchat.presentation.ui.chat

import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MainCloudScheduledTaskFacadeTest {
    @Test
    fun disconnectedFacadeRejectsWithoutReturningAnEmptyTaskList() {
        runBlocking {
        val scope = CoroutineScope(Dispatchers.Unconfined)
        try {
            val conversation = MainCloudConversation(scope)
            assertThrows(CloudScheduledTaskAccountUnavailable::class.java) {
                runBlocking { conversation.listScheduledTasks() }
            }
        } finally {
            scope.cancel()
        }
        }
    }

    @Test
    fun accountEpochChangeDuringRequestDiscardsTheOldAccountResult() {
        runBlocking {
        val account = Any()
        val epoch = AtomicLong(4)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<String>()
        val request = async(SupervisorJob()) {
            checkedCloudAccountCall(
                expectedEpoch = 4,
                expectedClient = account,
                currentEpoch = epoch::get,
                currentClient = { account },
                connected = { true }
            ) {
                started.complete(Unit)
                finish.await()
            }
        }
        started.await()
        epoch.incrementAndGet()
        finish.complete("old-account-data")
        val failure = runCatching { request.await() }.exceptionOrNull()
        assertTrue(failure is CloudScheduledTaskAccountUnavailable)
        }
    }

    @Test
    fun clientReplacementDiscardsTheOldAccountResult() {
        runBlocking {
        val first = Any()
        val second = Any()
        val current = AtomicReference<Any?>(first)
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val request = async(SupervisorJob()) {
            checkedCloudAccountCall(
                expectedEpoch = 1,
                expectedClient = first,
                currentEpoch = { 1 },
                currentClient = current::get,
                connected = { true }
            ) {
                started.complete(Unit)
                finish.await()
            }
        }
        started.await()
        current.set(second)
        finish.complete(Unit)
        val failure = runCatching { request.await() }.exceptionOrNull()
        assertTrue(failure is CloudScheduledTaskAccountUnavailable)
        }
    }

    @Test
    fun disconnectedCallDoesNotInvokeTheAuthenticatedRequest() {
        runBlocking {
        var calls = 0
        val error = assertThrows(CloudScheduledTaskAccountUnavailable::class.java) {
            runBlocking {
                checkedCloudAccountCall(
                    expectedEpoch = 1,
                    expectedClient = Any(),
                    currentEpoch = { 1 },
                    currentClient = { null },
                    connected = { false }
                ) {
                    calls++
                    "should-not-run"
                }
            }
        }
        assertEquals("cloud_account_unavailable", error.message)
        assertEquals(0, calls)
        }
    }
}
