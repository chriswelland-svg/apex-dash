package com.apexdash.core.engine

/**
 * Spots the moment the GPS locks on: the first fix after [reset] (Apex starting), or the first
 * after the signal has been gone for [relockMs] (the car parked in a garage, the head unit asleep).
 * Shorter drop-outs, like a tunnel, don't count, so the dash doesn't greet you again mid-drive.
 */
class GpsLock(private val relockMs: Long = RELOCK_MS) {
    private var lastFixMs: Long? = null

    fun reset() {
        lastFixMs = null
    }

    /** A fix arrived at [nowMs] (elapsed realtime). True if this is the GPS locking on. */
    fun onFix(nowMs: Long): Boolean {
        val last = lastFixMs
        lastFixMs = nowMs
        return last == null || nowMs - last >= relockMs
    }

    companion object {
        const val RELOCK_MS = 5 * 60_000L
    }
}
