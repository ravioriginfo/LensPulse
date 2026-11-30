package com.ravi.lenspulse.trace

import android.os.Looper
import android.os.SystemClock
import com.ravi.lenspulse.model.CallNode

/**
 * Runtime target of the `com.ravi.lenspulse` Gradle plugin, which injects
 * `PulseTrace.enter(owner, method)` / `PulseTrace.exit(owner, method)` into app methods.
 *
 * When LensPulse is off the cost is one volatile read per call. When on, each thread builds a
 * call tree; finished root calls are coalesced (40x onBindViewHolder -> one node "x40") and handed
 * to [sink] as complete trees.
 */
object PulseTrace {
    @Volatile
    @JvmStatic
    var active: Boolean = false
        internal set

    internal var maxDepth = 6
    private const val MAX_CHILDREN = 40
    private const val COALESCE_GAP_MS = 300L

    /** (root, threadName, isMainThread) */
    @Volatile
    internal var sink: ((CallNode, String, Boolean) -> Unit)? = null

    private val mainThread: Thread = Looper.getMainLooper()?.thread ?: Thread.currentThread()
    private val mainState = ThreadState(true, "main")
    private val states = object : ThreadLocal<ThreadState>() {
        override fun initialValue() = ThreadState(false, Thread.currentThread().name)
    }
    private val names = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, String>>()

    private fun cachedName(owner: String, method: String): String {
        val byMethod = names.getOrPut(owner) { java.util.concurrent.ConcurrentHashMap() }
        return byMethod.getOrPut(method) { displayName(owner, method) }
    }
    private val allStates = java.util.Collections.newSetFromMap(java.util.WeakHashMap<ThreadState, Boolean>())

    @JvmStatic
    fun enter(owner: String, method: String) {
        if (!active) return
        state().enter(owner, method)
    }

    @JvmStatic
    fun exit(owner: String, method: String) {
        if (!active) return
        state().exit(owner, method)
    }

    private fun state(): ThreadState {
        val t = Thread.currentThread()
        return if (t === mainThread) mainState else states.get()!!.also { st ->
            if (!st.registered) {
                synchronized(allStates) { allStates.add(st) }
                st.registered = true
            }
        }
    }

    /** Emits coalesced roots that have been idle long enough. Called periodically. */
    internal fun flushIdle(force: Boolean = false) {
        mainState.flushPending(force)
        val copy = synchronized(allStates) { allStates.toList() }
        copy.forEach { it.flushPending(force) }
    }

    internal fun reset() {
        mainState.reset()
        synchronized(allStates) { allStates.toList() }.forEach { it.reset() }
    }

    private class Frame(val owner: String, val method: String, val startNs: Long, val node: CallNode?)

    private class ThreadState(val isMain: Boolean, val threadName: String) {
        var registered = false
        private val stack = ArrayList<Frame>(16)
        private var pending: CallNode? = null
        private var pendingEndMs = 0L
        private val lock = Any()

        fun reset() {
            stack.clear()
            synchronized(lock) { pending = null }
        }

        fun enter(owner: String, method: String) {
            val depth = stack.size
            val now = SystemClock.elapsedRealtimeNanos()
            val node: CallNode? = if (depth == 0) {
                CallNode(cachedName(owner, method), System.currentTimeMillis())
            } else {
                val parent = stack[depth - 1].node
                if (parent == null || depth >= maxDepth) {
                    null
                } else {
                    val name = cachedName(owner, method)
                    val last = parent.children.lastOrNull()
                    when {
                        last != null && last.name == name -> last.also { it.count++ }
                        parent.children.size >= MAX_CHILDREN -> { parent.dropped++; null }
                        else -> CallNode(name, System.currentTimeMillis()).also { parent.children.add(it) }
                    }
                }
            }
            stack.add(Frame(owner, method, now, node))
        }

        fun exit(owner: String, method: String) {
            // Pop to the matching frame: exceptions thrown by callees skip their exit() calls.
            var i = stack.size - 1
            while (i >= 0) {
                val f = stack[i]
                if (f.method === method && f.owner === owner || f.method == method && f.owner == owner) break
                i--
            }
            if (i < 0) return
            val now = SystemClock.elapsedRealtimeNanos()
            while (stack.size > i) {
                val f = stack.removeAt(stack.size - 1)
                f.node?.let { it.durUs += (now - f.startNs) / 1000 }
                if (stack.isEmpty()) f.node?.let(::finishRoot)
            }
        }

        private fun finishRoot(root: CallNode) {
            val nowMs = System.currentTimeMillis()
            val toEmit: CallNode?
            synchronized(lock) {
                val p = pending
                if (p != null && p.name == root.name && root.startMs - pendingEndMs <= COALESCE_GAP_MS) {
                    p.count += root.count
                    p.durUs += root.durUs
                    mergeChildren(p, root)
                    pendingEndMs = nowMs
                    return
                }
                toEmit = p
                pending = root
                pendingEndMs = nowMs
            }
            toEmit?.let(::emit)
        }

        fun flushPending(force: Boolean) {
            val toEmit: CallNode?
            synchronized(lock) {
                val p = pending ?: return
                if (!force && System.currentTimeMillis() - pendingEndMs < COALESCE_GAP_MS) return
                toEmit = p
                pending = null
            }
            emit(toEmit!!)
        }

        private fun emit(root: CallNode) {
            // Off the main thread only keep calls that mattered.
            if (!isMain && root.durUs < 1_000 && root.children.isEmpty()) return
            sink?.invoke(root, threadName, isMain)
        }

        private fun mergeChildren(into: CallNode, from: CallNode) {
            for (c in from.children) {
                val same = into.children.firstOrNull { it.name == c.name }
                if (same != null) {
                    same.count += c.count
                    same.durUs += c.durUs
                } else if (into.children.size < MAX_CHILDREN) {
                    into.children.add(c)
                } else {
                    into.dropped++
                }
            }
        }
    }

    /** Readable names: `MainActivity$onCreate$1.onClick` -> `MainActivity.onCreate › onClick`. */
    fun displayName(owner: String, method: String): String {
        val m = prettyMethod(method)
        if (owner.isEmpty()) return m
        val parts = owner.split('$').filter { it.isNotEmpty() && !it.all(Char::isDigit) }
        val base = parts.firstOrNull() ?: owner
        return if (parts.size <= 1) "$base.$m" else base + "." + parts.drop(1).joinToString(" › ") + " › " + m
    }

    private fun prettyMethod(method: String): String = when {
        method.startsWith("lambda$") -> method.removePrefix("lambda$").substringBefore('$') + " λ"
        method.contains("\$lambda") -> method.substringBefore("\$lambda") + " λ"
        else -> method
    }
}
