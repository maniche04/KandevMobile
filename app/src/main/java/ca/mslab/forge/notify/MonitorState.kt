package ca.mslab.forge.notify

import ca.mslab.forge.data.db.TaskRow

internal val TaskRow.needsMonitor: Boolean get() = running && pendingAction == null

/** A null deadline keeps the local monitor ready while the app is visible. */
internal data class MonitorState(val working: Boolean, val push: Boolean, val online: Boolean, val showProgress: Boolean = true) {
    val shouldStart: Boolean get() = working && !push && online && showProgress

    fun remaining(visible: Boolean, backgroundMs: Long): Long? {
        if (push || !showProgress) return 0
        val budget = if (visible) Long.MAX_VALUE else (2 * 60 * 60_000L - backgroundMs).coerceAtLeast(0)
        return when {
            !working -> minOf(budget, 20_000L) // Confirmation and local alert grace.
            !online -> minOf(budget, 120_000L)
            visible -> null
            else -> budget
        }
    }
}
