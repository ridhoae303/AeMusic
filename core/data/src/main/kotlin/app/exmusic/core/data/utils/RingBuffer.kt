@file:OptIn(ExperimentalTime::class)

package app.exmusic.core.data.utils

import android.net.Uri
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

open class RingBuffer<T>(val size: Int, private val init: (index: Int) -> T) : Iterable<T> {
    init {
        require(size > 0) { "RingBuffer size must be greater than zero." }
    }

    private val list = MutableList(size, init)

    @get:Synchronized
    @set:Synchronized
    private var index = 0

    @Synchronized
    operator fun get(index: Int) = list.getOrNull(index)

    @Synchronized
    operator fun set(index: Int, element: T) {
        list[index] = element
    }

    @Synchronized
    operator fun plusAssign(element: T) {
        list[index++ % size] = element
    }

    /** Iterate over a stable snapshot so readers never race with cache updates. */
    @Synchronized
    override fun iterator() = list.toList().iterator()

    @Synchronized
    fun clear() = list.indices.forEach {
        list[it] = init(it)
    }
}

class UriCache<Key : Any, Meta>(size: Int = 16) {
    private val buffer = RingBuffer<CachedUri<Key, Meta>?>(size) { null }

    data class CachedUri<Key, Meta> internal constructor(
        val key: Key,
        val meta: Meta,
        val uri: Uri,
        val validUntil: Instant?
    )

    @Synchronized
    operator fun get(key: Key) = buffer.find {
        it != null && it.key == key && (it.validUntil == null || it.validUntil > Clock.System.now())
    }

    @Synchronized
    fun remove(key: Key) {
        for (index in 0 until buffer.size) {
            if (buffer[index]?.key == key) buffer[index] = null
        }
    }

    @Synchronized
    fun push(
        key: Key,
        meta: Meta,
        uri: Uri,
        validUntil: Instant? = null
    ) {
        if (validUntil != null && validUntil <= Clock.System.now()) return

        buffer += CachedUri(key, meta, uri, validUntil)
    }

    @Synchronized
    fun clear() = buffer.clear()
}
