package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream

/** Batch D (v0.1.7): bounded reads/caches, sample maths, chunk
 *  listing, cancellation seams. Destructive cases use temp folders. */
class PerfTest {
    @get:Rule val tmp = TemporaryFolder()

    private class CountingStream(private val data: ByteArray) : InputStream() {
        var pos = 0; var maxReadEnd = 0
        override fun read(): Int =
            if (pos >= data.size) -1 else { maxReadEnd = maxOf(maxReadEnd, pos + 1); data[pos++].toInt() and 0xFF }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (pos >= data.size) return -1
            val n = minOf(len, data.size - pos)
            System.arraycopy(data, pos, b, off, n); pos += n
            maxReadEnd = maxOf(maxReadEnd, pos); return n
        }
    }

    @Test fun boundedReadNeverReadsWholeLargeFile() {
        val data = ByteArray(5 * 1024 * 1024) { (it % 251).toByte() }
        val stream = CountingStream(data)
        val result = readBounded(stream, 2 * 1024 * 1024)
        assertEquals(2 * 1024 * 1024, result.bytes.size)
        assertTrue(result.truncated)
        // At most one probe byte past the limit was consumed.
        assertTrue(stream.maxReadEnd <= 2 * 1024 * 1024 + 1)
        assertArrayEquals(data.copyOf(2 * 1024 * 1024), result.bytes)
    }

    @Test fun boundedReadExactAndSmall() {
        val exact = readBounded(ByteArrayInputStream(ByteArray(100) { 7 }), 100)
        assertEquals(100, exact.bytes.size); assertFalse(exact.truncated)
        val small = readBounded(ByteArrayInputStream("hi".toByteArray()), 100)
        assertEquals("hi", small.bytes.toString(Charsets.UTF_8))
        assertFalse(small.truncated)
        val zero = readBounded(ByteArrayInputStream("x".toByteArray()), 0)
        assertEquals(0, zero.bytes.size); assertTrue(zero.truncated)
    }

    @Test fun boundedReadCancellation() {
        val stream = CountingStream(ByteArray(1024 * 1024))
        var checks = 0
        val result = readBounded(stream, 1024 * 1024) { ++checks > 2 }
        assertTrue(result.bytes.size < 1024 * 1024)
    }

    @Test fun sampleSizeMaths() {
        assertEquals(1, imageSampleSize(1000, 800, 1000, 800))
        assertEquals(4, imageSampleSize(4000, 3000, 1000, 750))
        assertEquals(8, imageSampleSize(8000, 6000, 1000, 750))
        // Both dimensions must stay >= request: narrow image limits it.
        assertEquals(2, imageSampleSize(8000, 1000, 1000, 400))
        assertEquals(1, imageSampleSize(0, 0, 100, 100))
        assertEquals(1, imageSampleSize(4000, 3000, 0, 0))
        assertEquals(2560 to 1440, cappedDecodeRequest(5120, 2880))
        assertEquals(1080 to 2400, cappedDecodeRequest(1080, 2400))
    }

    @Test fun boundedCacheEvictsLruAndWeight() {
        val cache = BoundedCache<String, List<Int>>(
            maxEntries = 3, maxWeight = 10) { it.size.toLong() }
        cache["a"] = listOf(1, 2, 3, 4)
        cache["b"] = listOf(1, 2, 3, 4)
        cache["c"] = listOf(1, 2, 3, 4) // weight 12 > 10 -> evict a
        assertNull(cache["a"]); assertNotNull(cache["b"]); assertNotNull(cache["c"])
        assertTrue(cache.weight() <= 10)
        cache["b"] // touch: b becomes most-recent
        cache["d"] = listOf(1, 2, 3, 4) // evicts c (LRU), not b
        assertNotNull(cache["b"]); assertNull(cache["c"])
        // Single oversized value refused, cache not blown.
        cache["huge"] = List(50) { it }
        assertNull(cache["huge"]); assertTrue(cache.weight() <= 10)
        cache.trimTo(1); assertEquals(1, cache.size())
        cache.clear(); assertEquals(0, cache.size()); assertEquals(0L, cache.weight())
    }

    @Test fun boundedCacheUpdateAllInvalidates() {
        val cache = BoundedCache<String, List<String>>(maxEntries = 4) { it.size.toLong() }
        cache["f1"] = listOf("x", "y"); cache["f2"] = listOf("y", "z")
        cache.updateAll { _, v -> v.filterNot { it == "y" } }
        assertEquals(listOf("x"), cache["f1"])
        assertEquals(listOf("z"), cache["f2"])
    }

    @Test fun listingChunksMaths() {
        assertEquals(listOf(0 until 400, 400 until 800, 800 until 1000),
            listingChunks(1000, 400))
        assertTrue(listingChunks(0, 400).isEmpty())
        assertEquals(listOf(0 until 5), listingChunks(5, 400))
    }

    @Test fun progressiveListingChunksAndCountsLazy() {
        val dir = tmp.newFolder("big")
        repeat(25) { File(dir, "file%02d.txt".format(it)).writeText("x") }
        val sub = File(dir, "sub"); sub.mkdir(); File(sub, "a.txt").writeText("y")
        val chunks = mutableListOf<Pair<Int, Boolean>>()
        val result = FileEngine.listPathProgressive("internal", dir.absolutePath,
            chunkSize = 10, onChunk = { items, done -> chunks.add(items.size to done) })
        val items = (result as ListResult.Ok).items
        assertEquals(26, items.size)
        assertEquals(listOf(10 to false, 20 to false, 26 to true), chunks)
        // No child counts paid during listing.
        assertTrue(items.all { it.childCount == null })
        // Lazy fill afterwards.
        val updates = mutableMapOf<String, Int>()
        FileEngine.fillChildCounts(items) { updates.putAll(it) }
        assertEquals(1, updates[sub.absolutePath])
    }

    @Test fun progressiveListingCancellation() {
        val dir = tmp.newFolder("cancel")
        repeat(30) { File(dir, "f$it.txt").writeText("x") }
        var chunkCalls = 0
        val result = FileEngine.listPathProgressive("internal", dir.absolutePath,
            chunkSize = 10, isCancelled = { chunkCalls >= 1 },
            onChunk = { _, _ -> chunkCalls++ })
        assertTrue((result as ListResult.Ok).items.size <= 10)
    }

    @Test fun searchCancellationSeam() {
        val dir = tmp.newFolder("search")
        repeat(50) { File(dir, "needle$it.txt").writeText("x") }
        val (found, _) = FileEngine.searchLocal(listOf(dir),
            SearchFilter(query = "needle"), showHidden = false,
            isCancelled = { true })
        assertTrue(found.isEmpty())
        val (all, _) = FileEngine.searchLocal(listOf(dir),
            SearchFilter(query = "needle"), showHidden = false)
        assertEquals(50, all.size)
    }

    @Test fun folderSizeCacheValidityAndInvalidation() {
        assertTrue(folderSizeCacheValid(100, 100, 1000, 2000))
        assertFalse(folderSizeCacheValid(100, 101, 1000, 2000)) // mtime moved
        assertFalse(folderSizeCacheValid(100, 100, 1000, 1000 + 61_000)) // TTL
        val dir = tmp.newFolder("sizes")
        File(dir, "a.bin").writeBytes(ByteArray(100))
        val (bytes, count) = FileEngine.folderSize(dir.absolutePath)
        assertEquals(100L, bytes); assertEquals(1, count)
        FileEngine.invalidateFolderSizes()
        File(dir, "b.bin").writeBytes(ByteArray(50))
        val (bytes2, count2) = FileEngine.folderSize(dir.absolutePath)
        assertEquals(150L, bytes2); assertEquals(2, count2)
    }

    @Test fun animationsOffDecision() {
        assertFalse(animationsEnabledForScale(0f))
        assertTrue(animationsEnabledForScale(1f))
        assertTrue(animationsEnabledForScale(0.5f))
        assertTrue(animationsEnabledForScale(null))
    }
}
