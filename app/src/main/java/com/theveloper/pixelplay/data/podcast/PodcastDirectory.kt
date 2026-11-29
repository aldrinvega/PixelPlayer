package com.theveloper.pixelplay.data.podcast

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** A show found in Apple's free podcast directory. */
@Immutable
data class DirectoryShow(
    val title: String,
    val author: String,
    val feedUrl: String,
    val artworkUrl: String
)

/**
 * Discovery for the Podcasts Section, the same as the flip phone's Podcasts app: Apple's free
 * podcast directory (search, Philippine charts, categories) and a hand-picked list.
 * Subscribing happens in Audiobookshelf, not here.
 */
@Singleton
class PodcastDirectory @Inject constructor(
    @ApplicationContext context: Context,
    okHttpClient: OkHttpClient
) {
    private val client = okHttpClient.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()
    private val prefs = context.getSharedPreferences("podcast_directory", Context.MODE_PRIVATE)

    suspend fun search(text: String): Result<List<DirectoryShow>> = io {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("media", "podcast")
            .addQueryParameter("limit", "40")
            .addQueryParameter("country", COUNTRY)
            .addQueryParameter("term", text.trim())
            .build().toString()
        shows(JSONObject(get(url)).optJSONArray("results"))
    }

    /** Top shows in the Philippines, overall or in one category (Apple genre id). */
    suspend fun top(genreId: String? = null): Result<List<DirectoryShow>> = io {
        val url = "https://itunes.apple.com/ph/rss/toppodcasts/limit=50" + (genreId?.let { "/genre=$it" } ?: "") + "/json"
        val feed = JSONObject(get(url)).getJSONObject("feed")
        val entries = when (val e = feed.opt("entry")) {
            is JSONArray -> e
            is JSONObject -> JSONArray().put(e)
            else -> JSONArray()
        }
        val ids = (0 until entries.length()).map {
            entries.getJSONObject(it).getJSONObject("id").getJSONObject("attributes").getString("im:id")
        }
        lookup(ids)
    }

    /** The hand-picked list, looked up once a week. */
    suspend fun suggested(): Result<List<DirectoryShow>> = io {
        val cachedAt = prefs.getLong("suggestedAt", 0L)
        if (System.currentTimeMillis() - cachedAt < WEEK_MS) {
            val cached = fromJson(prefs.getString("suggested", "[]") ?: "[]")
            if (cached.isNotEmpty()) return@io cached
        }
        val out = SUGGESTED.mapNotNull { name ->
            runCatching {
                val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
                    .addQueryParameter("media", "podcast")
                    .addQueryParameter("limit", "1")
                    .addQueryParameter("term", name)
                    .build().toString()
                shows(JSONObject(get(url)).optJSONArray("results")).firstOrNull()
            }.getOrNull()
        }
        if (out.isEmpty()) throw IOException("The podcast directory can't be reached")
        prefs.edit {
            putString("suggested", toJson(out).toString())
            putLong("suggestedAt", System.currentTimeMillis())
        }
        out
    }

    private fun lookup(ids: List<String>): List<DirectoryShow> {
        if (ids.isEmpty()) return emptyList()
        val arr = JSONObject(get("https://itunes.apple.com/lookup?country=$COUNTRY&id=" + ids.joinToString(","))).optJSONArray("results")
            ?: return emptyList()
        val byId = HashMap<String, DirectoryShow>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            show(o)?.let { byId[o.optLong("collectionId").toString()] = it }
        }
        return ids.mapNotNull { byId[it] }
    }

    private fun shows(arr: JSONArray?): List<DirectoryShow> =
        (0 until (arr?.length() ?: 0)).mapNotNull { show(arr!!.getJSONObject(it)) }

    private fun show(o: JSONObject): DirectoryShow? {
        val feed = o.optString("feedUrl")
        if (feed.isBlank()) return null
        return DirectoryShow(
            title = o.optString("collectionName").ifBlank { o.optString("title") },
            author = o.optString("artistName").ifBlank { o.optString("author") },
            feedUrl = feed,
            artworkUrl = o.optString("artworkUrl600").ifBlank { o.optString("art") }
        )
    }

    private fun toJson(list: List<DirectoryShow>) = JSONArray().apply {
        list.forEach { put(JSONObject().put("title", it.title).put("author", it.author).put("feedUrl", it.feedUrl).put("art", it.artworkUrl)) }
    }

    private fun fromJson(text: String): List<DirectoryShow> = runCatching {
        val arr = JSONArray(text)
        (0 until arr.length()).mapNotNull { show(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun get(url: String): String {
        client.newCall(Request.Builder().url(url).header("User-Agent", "PixelPlayer").get().build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("Podcast directory error ${r.code}")
            return r.body.string()
        }
    }

    private suspend fun <T> io(block: () -> T): Result<T> = withContext(Dispatchers.IO) { runCatching(block) }

    companion object {
        private const val COUNTRY = "PH"
        private const val WEEK_MS = 7 * 86_400_000L

        /** Categories with real value first; Apple genre ids. Same as the flip phone. */
        val GENRES: List<Pair<String, String>> = listOf(
            "Self-improvement" to "1500", "Mental health" to "1517", "Health & fitness" to "1512",
            "Education" to "1304", "Philosophy" to "1443", "Science" to "1533", "History" to "1487",
            "Religion & spirituality" to "1314", "Technology" to "1318", "Society & culture" to "1324",
            "News" to "1489"
        )

        /** Hand-picked: focus, habits, the mind, meaning. Same as the flip phone. */
        val SUGGESTED: List<String> = listOf(
            "The Cal Newport Show", "Huberman Lab", "Hidden Brain", "The Daily Stoic",
            "Feel Better, Live More", "Ten Percent Happier", "The Knowledge Project Shane Parrish",
            "The Mel Robbins Podcast", "Philosophize This!", "TED Talks Daily", "Freakonomics Radio",
            "Adulting With Joyce Pring"
        )
    }
}
