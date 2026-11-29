package com.sonara.app.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AutoSyncLoop(
    private val intervalMs: Long = DEFAULT_INTERVAL_MS,
    private val tick: suspend () -> Unit,
) {
    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                delay(intervalMs)
                tick()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    val running: Boolean get() = job?.isActive == true

    companion object {
        const val DEFAULT_INTERVAL_MS: Long = 60_000L
    }
}
