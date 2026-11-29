package com.sonara.app.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class SleepTimer(
    private val onFire: () -> Unit,
) {
    private var job: Job? = null

    private val _endsAtMs = MutableStateFlow<Long?>(null)

    val endsAtMs: StateFlow<Long?> = _endsAtMs.asStateFlow()

    val isActive: Boolean get() = _endsAtMs.value != null

    fun start(scope: CoroutineScope, delayMs: Long) {
        cancel()
        if (delayMs <= 0L) return
        _endsAtMs.value = System.currentTimeMillis() + delayMs
        job = scope.launch {
            delay(delayMs)
            _endsAtMs.value = null
            onFire()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        _endsAtMs.value = null
    }
}
