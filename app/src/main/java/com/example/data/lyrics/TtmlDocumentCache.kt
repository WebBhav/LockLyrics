package com.example.data.lyrics

/**
 * Short-lived, thread-safe in-memory cache for fetched TTML documents keyed by canonical HTTPS
 * URL (for example `https://lrc.red/s/USQX91300809.ttml`) so compatible lookups like BiniLyrics
 * and lrc.red never download the exact same document twice.
 */
class TtmlDocumentCache(
    private val maxEntries: Int = 16,
    private val ttlMs: Long = 120_000L,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    data class Entry(
        val ttml: String,
        val resolvedHost: String,
        val fetchedAtMs: Long,
    )

    private val lock = Any()
    private val entries = object : LinkedHashMap<String, Entry>(maxEntries, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean {
            return size > maxEntries
        }
    }

    fun get(canonicalUrl: String): Entry? = synchronized(lock) {
        val key = canonicalUrl.trim()
        val entry = entries[key] ?: return null
        if ((clockMs() - entry.fetchedAtMs) > ttlMs) {
            entries.remove(key)
            return null
        }
        entry
    }

    fun put(canonicalUrl: String, ttml: String, resolvedHost: String) {
        synchronized(lock) {
            val key = canonicalUrl.trim()
            if (key.isEmpty() || ttml.isBlank()) return
            entries[key] = Entry(
                ttml = ttml,
                resolvedHost = resolvedHost.lowercase(),
                fetchedAtMs = clockMs(),
            )
        }
    }
}
