package com.theveloper.pixelplay.data.spoken

import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * A server reached through its main (Tailscale) address first, then an optional backup
 * (LAN) address when the main one doesn't answer. The address that last worked is kept
 * for a short while so every request doesn't wait for the dead one to time out.
 */
class ServerAddress(
    primary: String,
    backup: String?
) {
    val primary: String = normalize(primary)
    val backup: String? = backup?.takeIf { it.isNotBlank() }?.let(::normalize)

    @Volatile
    private var preferBackupUntil = 0L

    /** The address requests should go to right now. */
    val current: String
        get() = if (backup != null && System.currentTimeMillis() < preferBackupUntil) backup else primary

    /**
     * Runs [block] against the current address; if that fails because the server can't be
     * reached, tries the other address once and remembers it.
     */
    fun <T> call(block: (baseUrl: String) -> T): T {
        val first = current
        try {
            return block(first)
        } catch (e: IOException) {
            val other = if (first == primary) backup else primary
            if (other == null || !isUnreachable(e)) throw e
            val result = block(other)
            preferBackupUntil = if (other == backup) System.currentTimeMillis() + PREFER_MS else 0L
            return result
        }
    }

    companion object {
        private const val PREFER_MS = 2 * 60 * 1000L

        fun normalize(url: String): String {
            var u = url.trim().trimEnd('/')
            if (u.isNotEmpty() && !u.startsWith("http://") && !u.startsWith("https://")) u = "https://$u"
            return u
        }

        fun isUnreachable(e: Throwable): Boolean = when (e) {
            is UnknownHostException, is ConnectException, is NoRouteToHostException,
            is SocketTimeoutException, is SSLException -> true
            else -> e.cause?.let(::isUnreachable) ?: false
        }
    }
}
