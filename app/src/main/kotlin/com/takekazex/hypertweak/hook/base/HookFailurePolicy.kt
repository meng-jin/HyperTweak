package com.takekazex.hypertweak.hook.base

import com.takekazex.hypertweak.util.logging.DebugLog
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Small fail-open boundary for code running inside another process. */
object HookFailurePolicy {

    // Inline: callers sit on per-frame host paths, and a non-inline boundary allocated a closure
    // per call.
    inline fun <T> open(scope: String, operation: String, fallback: T, block: () -> T): T {
        return try { block() } catch (t: Throwable) {
            report(scope, operation, t)
            fallback
        }
    }

    private val failures = ConcurrentHashMap<String, AtomicLong>()

    // A missing host contract is an expected OTA mismatch, not a framework failure.
    private val contractMisses = setOf(
        "java.lang.NoSuchMethodException",
        "java.lang.NoSuchFieldException",
        "java.lang.ClassNotFoundException",
        "java.util.NoSuchElementException",
    )

    /** Failure/skip path only; repeated failures of one operation follow [FailureLogBudget]. */
    @PublishedApi internal fun report(scope: String, operation: String, t: Throwable) {
        val count = failures.computeIfAbsent("$scope\u0000$operation") { AtomicLong() }.incrementAndGet()
        val contractMiss = t.javaClass.name in contractMisses
        when (FailureLogBudget.entry(count)) {
            FailureLogBudget.Entry.FULL -> if (contractMiss)
                DebugLog.w(scope, "hook extension skipped operation=$operation (host contract unavailable)", t)
            else DebugLog.e(scope, "hook extension failed operation=$operation", t)
            FailureLogBudget.Entry.SUMMARY -> if (contractMiss)
                DebugLog.i(scope, "hook extension skipped operation=$operation " +
                    "failures=$count last=${t.javaClass.name}: ${t.message}")
            else DebugLog.e(scope, "hook extension failed operation=$operation " +
                "failures=$count last=${t.javaClass.name}: ${t.message}")
            FailureLogBudget.Entry.NONE -> Unit
        }
    }
}
