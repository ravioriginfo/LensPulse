package com.ravi.lenspulse.core

import com.ravi.lenspulse.model.AnrEntry
import com.ravi.lenspulse.model.CrashEntry
import com.ravi.lenspulse.model.Health
import com.ravi.lenspulse.model.LogEntry
import com.ravi.lenspulse.model.NetworkEntry
import com.ravi.lenspulse.model.PulseEntry
import com.ravi.lenspulse.model.Severity
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * In-memory ring buffer of the live session. Writers never copy the list: readers observe [version]
 * (throttled in the UI) and take a [snapshot] when they actually render.
 */
class PulseStore(private val capacity: Int) {
    private val lock = Any()
    private val buffer = ArrayDeque<PulseEntry>(minOf(capacity, 1024))
    private val ids = AtomicLong(0)
    private var listener: ((PulseEntry) -> Unit)? = null

    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version

    private val _health = MutableStateFlow(Health())
    val health: StateFlow<Health> = _health

    fun nextId(): Long = ids.incrementAndGet()

    fun setListener(l: ((PulseEntry) -> Unit)?) {
        listener = l
    }

    fun add(entry: PulseEntry) {
        synchronized(lock) {
            buffer.addLast(entry)
            while (buffer.size > capacity) buffer.removeFirst()
            _health.value = _health.value.plus(entry)
            _version.value = _version.value + 1
        }
        listener?.invoke(entry)
    }

    fun snapshot(): List<PulseEntry> = synchronized(lock) { buffer.toList() }

    fun clear() {
        synchronized(lock) { buffer.clear() }
        _health.value = Health()
        _version.value = _version.value + 1
    }

    companion object {
        fun Health.plus(e: PulseEntry): Health = when (e) {
            is CrashEntry -> copy(crashes = crashes + 1)
            is AnrEntry -> copy(anrs = anrs + 1)
            is NetworkEntry -> if (e.failed) copy(httpFailures = httpFailures + 1) else this
            is LogEntry -> when (e.severity) {
                Severity.ERROR -> copy(errors = errors + 1)
                Severity.WARN -> copy(warnings = warnings + 1)
                else -> this
            }
            else -> this
        }

        fun healthOf(entries: List<PulseEntry>): Health = entries.fold(Health()) { h, e -> h.plus(e) }
    }
}
