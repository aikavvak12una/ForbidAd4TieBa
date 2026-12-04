package com.forbidad4tieba.hook.feature.ad

import java.lang.ref.WeakReference
import java.util.ArrayDeque

/** Bounded identity deduplication; counting must not retain host cards or invoke their equals/hashCode. */
internal class RecentBlockedAds(private val capacity: Int = 64) {
    private class Entry(target: Any, val hash: Int) : WeakReference<Any>(target)

    private val buckets = HashMap<Int, MutableList<Entry>>()
    private val order = ArrayDeque<Entry>()

    init { require(capacity > 0) }

    @Synchronized
    fun add(target: Any): Boolean {
        val hash = System.identityHashCode(target)
        if (buckets[hash]?.any { it.get() === target } == true) return false
        if (order.size == capacity) {
            val oldest = order.removeFirst()
            val bucket = checkNotNull(buckets[oldest.hash])
            bucket.remove(oldest)
            if (bucket.isEmpty()) buckets.remove(oldest.hash)
        }
        val entry = Entry(target, hash)
        buckets.getOrPut(hash) { ArrayList(1) }.add(entry)
        order.addLast(entry)
        return true
    }
}
