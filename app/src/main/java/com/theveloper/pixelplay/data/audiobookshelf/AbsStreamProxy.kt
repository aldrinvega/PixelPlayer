package com.theveloper.pixelplay.data.audiobookshelf

import android.net.Uri
import com.theveloper.pixelplay.data.stream.CloudStreamProxy
import okhttp3.OkHttpClient
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Local proxy for Audiobookshelf audio files.
 *
 * Resolves `abs:///{itemId}~{ino}` to an authenticated file URL on the server, refreshing
 * the token as needed, and streams it to ExoPlayer with range support.
 */
@Singleton
class AbsStreamProxy @Inject constructor(
    private val repository: AudiobookshelfRepository,
    okHttpClient: OkHttpClient
) : CloudStreamProxy<String>(okHttpClient) {

    override val allowedHostSuffixes: Set<String>
        get() = repository.allowedHosts()

    // Tokens are refreshed when they get close to expiry, so keep resolved URLs briefly.
    override val cacheExpirationMs = 5L * 60 * 1000

    override val proxyTag = "AbsStreamProxy"
    override val routePath = "/abs/{key}"
    override val routeParamName = "key"
    override val uriScheme = SCHEME
    override val routePrefix = "/abs"

    override fun parseRouteParam(value: String): String? = value.takeIf { it.isNotBlank() }

    override fun validateId(id: String): Boolean = KEY_REGEX.matches(id)

    override fun formatIdForUrl(id: String): String = id

    override suspend fun resolveStreamUrl(id: String): String? = try {
        val (itemId, ino) = id.split('~', limit = 2)
        repository.fileUrl(itemId, ino)
    } catch (e: Exception) {
        Timber.w(e, "AbsStreamProxy: can't resolve $id")
        null
    }

    override fun extractIdFromUri(uri: Uri): String? =
        uri.path?.removePrefix("/")?.takeIf { it.isNotBlank() } ?: uri.host

    fun resolveAbsUri(uriString: String): String? = resolveUri(uriString)

    companion object {
        const val SCHEME = "abs"
        private val KEY_REGEX = Regex("^[A-Za-z0-9_-]{1,64}~[A-Za-z0-9_-]{1,40}$")

        fun uriFor(itemId: String, ino: String): String = "$SCHEME:///$itemId~$ino"

        /** (itemId, ino) from an `abs:` URI, or null. */
        fun parse(uriString: String): Pair<String, String>? {
            if (!uriString.startsWith("$SCHEME:")) return null
            val key = uriString.substringAfter("$SCHEME:").trimStart('/')
            val parts = key.split('~', limit = 2)
            return if (parts.size == 2) parts[0] to parts[1] else null
        }
    }
}
