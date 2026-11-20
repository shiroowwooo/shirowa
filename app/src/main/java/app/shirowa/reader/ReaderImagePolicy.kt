package app.shirowa.reader

/**
 * Cache policy for local reader pages. The source files already live in Shirowa's private storage,
 * so duplicating them in Coil's disk cache is unnecessary. Disabling the memory cache avoids
 * retaining decoded pages after lazy list items leave the viewport.
 */
internal object ReaderImagePolicy {
    const val MEMORY_CACHE_ENABLED = false
    const val DISK_CACHE_ENABLED = false

    /** A distinct request key makes the explicit Retry action issue a fresh Coil request. */
    fun requestKey(path: String, retryCount: Int): String {
        require(path.isNotBlank()) { "Page path must not be blank." }
        require(retryCount >= 0) { "Retry count cannot be negative." }
        return "shirowa-reader:$path:$retryCount"
    }
}
