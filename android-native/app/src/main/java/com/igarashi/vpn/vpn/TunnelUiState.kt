package com.igarashi.vpn.vpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

object TunnelUiState {
    data class LogLine(val time: String, val message: String, val warning: Boolean = false)

    private val mutableStatus = MutableStateFlow("Disconnected")
    val status = mutableStatus.asStateFlow()

    private val mutableLogs = MutableStateFlow<List<LogLine>>(listOf())
    val logs = mutableLogs.asStateFlow()

    private val mutableHostKeyPrompt = MutableStateFlow<String?>(null)
    val hostKeyPrompt = mutableHostKeyPrompt.asStateFlow()

    @Volatile private var pendingTrust: CompletableFuture<Boolean>? = null

    @Synchronized fun setStatus(value: String) { mutableStatus.value = value }

    @Synchronized fun log(message: String, warning: Boolean = false) {
        val time = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date())
        mutableLogs.value = (listOf(LogLine(time, message, warning)) + mutableLogs.value).take(80)
    }

    fun requestHostKeyApproval(prompt: String): Boolean {
        val decision = CompletableFuture<Boolean>()
        synchronized(this) {
            pendingTrust = decision
            mutableHostKeyPrompt.value = prompt
        }
        return try {
            decision.get(120, TimeUnit.SECONDS)
        } catch (_: Exception) {
            false
        } finally {
            synchronized(this) {
                if (pendingTrust === decision) pendingTrust = null
                mutableHostKeyPrompt.value = null
            }
        }
    }

    @Synchronized fun answerHostKeyApproval(approved: Boolean) {
        pendingTrust?.complete(approved)
        pendingTrust = null
        mutableHostKeyPrompt.value = null
    }
}
