package com.arybishal.filespace

import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Batch D (v0.1.7) memory/perf primitives. Pure logic (no Android
 * types) so every bound is unit-testable on the JVM: bounded LRU
 * caches, bounded stream reads, image sample-size maths, listing
 * chunk maths, and the animations-off decision.
 */

/** Access-order LRU with hard entry + total-weight bounds. Weight is
 *  caller-defined (e.g. list size for listing caches); a single value
 *  heavier than [maxWeight] is refused rather than evicting everything
 *  and still blowing the bound. Thread-safe: listing/search work runs
 *  on IO while composition reads on main. */
class BoundedCache<K, V>(
    private val maxEntries: Int,
    private val maxWeight: Long = Long.MAX_VALUE,
    private val weigher: (V) -> Long = { 1L },
) {
    private val map = LinkedHashMap<K, V>(16, 0.75f, true)
    private var totalWeight = 0L

    @Synchronized operator fun get(key: K): V? = map[key]

    @Synchronized operator fun set(key: K, value: V) {
        val w = weigher(value).coerceAtLeast(0)
        map.remove(key)?.let { totalWeight -= weigher(it).coerceAtLeast(0) }
        if (w > maxWeight || maxEntries <= 0) return
        map[key] = value
        totalWeight += w
        evictLocked()
    }

    @Synchronized fun getOrPut(key: K, create: () -> V): V {
        map[key]?.let { return it }
        val value = create()
        this[key] = value
        return value
    }

    @Synchronized fun remove(key: K): V? =
        map.remove(key)?.also { totalWeight -= weigher(it).coerceAtLeast(0) }

    /** Transform every value in place (cache invalidation by item id). */
    @Synchronized fun updateAll(transform: (K, V) -> V?) {
        val it = map.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            totalWeight -= weigher(e.value).coerceAtLeast(0)
            val next = transform(e.key, e.value)
            if (next == null) it.remove()
            else {
                e.setValue(next)
                totalWeight += weigher(next).coerceAtLeast(0)
            }
        }
        evictLocked()
    }

    /** Drop least-recently-used entries until at most [keepEntries]
     *  remain (onTrimMemory). */
    @Synchronized fun trimTo(keepEntries: Int) {
        val it = map.entries.iterator()
        while (map.size > keepEntries && it.hasNext()) {
            val e = it.next()
            totalWeight -= weigher(e.value).coerceAtLeast(0)
            it.remove()
        }
    }

    @Synchronized fun clear() { map.clear(); totalWeight = 0 }

    @Synchronized fun size(): Int = map.size
    @Synchronized fun weight(): Long = totalWeight
    @Synchronized fun keysSnapshot(): List<K> = map.keys.toList()

    private fun evictLocked() {
        val it = map.entries.iterator()
        while ((map.size > maxEntries || totalWeight > maxWeight) && it.hasNext()) {
            val e = it.next()
            totalWeight -= weigher(e.value).coerceAtLeast(0)
            it.remove()
        }
    }
}

data class BoundedRead(val bytes: ByteArray, val truncated: Boolean) {
    override fun equals(other: Any?): Boolean =
        other is BoundedRead && truncated == other.truncated && bytes.contentEquals(other.bytes)
    override fun hashCode(): Int = 31 * bytes.contentHashCode() + truncated.hashCode()
}

/** Read at most [limit] bytes from [input], streaming in fixed chunks.
 *  Reads at most one byte past the limit (to report truncation), so a
 *  multi-GB file is never pulled into memory. Caller closes [input]. */
fun readBounded(input: InputStream, limit: Int, isCancelled: () -> Boolean = { false }): BoundedRead {
    require(limit >= 0)
    val out = ByteArrayOutputStream(minOf(limit, 64 * 1024))
    val buf = ByteArray(64 * 1024)
    var remaining = limit
    var truncated = false
    while (true) {
        if (isCancelled()) break
        // +1 past the limit is the truncation probe; never more.
        val want = minOf(buf.size, remaining + 1)
        val n = input.read(buf, 0, want)
        if (n < 0) break
        if (n > remaining) {
            if (remaining > 0) out.write(buf, 0, remaining)
            truncated = true
            break
        }
        out.write(buf, 0, n)
        remaining -= n
        if (remaining == 0) {
            // Exactly at the limit: one probe byte decides truncation.
            truncated = input.read() >= 0
            break
        }
    }
    return BoundedRead(out.toByteArray(), truncated)
}

/** Largest power-of-two sample size that keeps both decoded
 *  dimensions >= the requested display size (BitmapFactory rules).
 *  Unknown/invalid source or request sizes decode at 1 (no guess). */
fun imageSampleSize(srcWidth: Int, srcHeight: Int, reqWidth: Int, reqHeight: Int): Int {
    if (srcWidth <= 0 || srcHeight <= 0 || reqWidth <= 0 || reqHeight <= 0) return 1
    var sample = 1
    while (srcWidth / (sample * 2) >= reqWidth && srcHeight / (sample * 2) >= reqHeight) {
        sample *= 2
        if (sample >= 1024) break
    }
    return sample
}

/** Cap a decode request so a huge display/zoom target cannot ask for
 *  an unbounded bitmap: longest edge at most [maxEdge] px. */
fun cappedDecodeRequest(reqWidth: Int, reqHeight: Int, maxEdge: Int = 2560): Pair<Int, Int> {
    val w = reqWidth.coerceAtLeast(1); val h = reqHeight.coerceAtLeast(1)
    val longest = maxOf(w, h)
    if (longest <= maxEdge) return w to h
    val scale = maxEdge.toFloat() / longest
    return (w * scale).toInt().coerceAtLeast(1) to (h * scale).toInt().coerceAtLeast(1)
}

/** Chunk ranges for progressive listing: [0,400), [400,800), … */
fun listingChunks(total: Int, chunkSize: Int): List<IntRange> {
    if (total <= 0 || chunkSize <= 0) return emptyList()
    val out = mutableListOf<IntRange>()
    var start = 0
    while (start < total) {
        val end = minOf(total, start + chunkSize)
        out.add(start until end)
        start = end
    }
    return out
}

/** System animations-off: animator duration scale 0 (or unreadable
 *  values treated as on — never freeze UI on a bad read). */
fun animationsEnabledForScale(scale: Float?): Boolean =
    scale == null || scale.isNaN() || scale > 0f

/** Folder-size cache entry validity: same folder mtime and fresh
 *  enough. Deep changes do not move the top folder's mtime, hence
 *  the TTL + explicit invalidation after every mutation. */
fun folderSizeCacheValid(cachedMtime: Long, currentMtime: Long,
                         cachedAtMs: Long, nowMs: Long, ttlMs: Long = 60_000): Boolean =
    cachedMtime == currentMtime && nowMs - cachedAtMs in 0..ttlMs
