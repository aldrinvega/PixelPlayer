package com.theveloper.pixelplay.data.audiobookshelf

import com.theveloper.pixelplay.data.spoken.ServerAddress
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

class AbsHttpException(val code: Int, message: String) : IOException(message)

/** Tokens returned by a login or a refresh. */
data class AbsTokens(val accessToken: String, val refreshToken: String?, val username: String, val isAdmin: Boolean)

/**
 * Plain HTTP calls to an Audiobookshelf server. Blocking: call from Dispatchers.IO.
 * Parsing is defensive because Audiobookshelf's JSON differs a little between versions.
 */
internal class AbsApi(private val client: OkHttpClient) {

    private val json = "application/json; charset=utf-8".toMediaType()

    fun login(address: ServerAddress, username: String, password: String): AbsTokens = address.call { base ->
        val body = JSONObject().put("username", username).put("password", password).toString()
        val req = Request.Builder()
            .url("$base/login")
            .header("x-return-tokens", "true")
            .post(body.toRequestBody(json))
            .build()
        tokensFrom(execute(req))
    }

    fun refresh(address: ServerAddress, refreshToken: String): AbsTokens = address.call { base ->
        val req = Request.Builder()
            .url("$base/auth/refresh")
            .header("x-refresh-token", refreshToken)
            .header("x-return-tokens", "true")
            .post("".toRequestBody(json))
            .build()
        tokensFrom(execute(req))
    }

    private fun tokensFrom(text: String): AbsTokens {
        val user = JSONObject(text).optJSONObject("user") ?: throw IOException("Unexpected login reply")
        val access = user.optString("accessToken").ifBlank { user.optString("token") }
        if (access.isBlank()) throw IOException("The server didn't return a token")
        val type = user.optString("type")
        return AbsTokens(
            accessToken = access,
            refreshToken = user.optString("refreshToken").takeIf { it.isNotBlank() },
            username = user.optString("username"),
            isAdmin = type == "root" || type == "admin"
        )
    }

    fun get(address: ServerAddress, token: String, path: String): String = address.call { base ->
        execute(Request.Builder().url(base + path).header("Authorization", "Bearer $token").get().build())
    }

    fun send(address: ServerAddress, token: String, method: String, path: String, body: Any?): String = address.call { base ->
        val payload = when (body) {
            null -> "".toRequestBody(json)
            is JSONObject -> body.toString().toRequestBody(json)
            is JSONArray -> body.toString().toRequestBody(json)
            else -> body.toString().toRequestBody(json)
        }
        execute(
            Request.Builder().url(base + path)
                .header("Authorization", "Bearer $token")
                .method(method, payload)
                .build()
        )
    }

    private fun execute(req: Request): String {
        client.newCall(req).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) {
                val msg = when (resp.code) {
                    401 -> "Wrong username or password"
                    403 -> "Not allowed on this account"
                    404 -> "Not found on the server"
                    else -> text.take(160).ifBlank { "Server error ${resp.code}" }
                }
                throw AbsHttpException(resp.code, msg)
            }
            return text
        }
    }

    // ───────────────────────────── parsing

    fun parseLibraries(text: String): List<AbsLibrary> {
        val arr = JSONObject(text).optJSONArray("libraries") ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val folders = o.optJSONArray("folders")
            AbsLibrary(
                id = o.optString("id"),
                name = o.optString("name"),
                mediaType = o.optString("mediaType", "book"),
                folders = (0 until (folders?.length() ?: 0)).map { j ->
                    val f = folders!!.getJSONObject(j)
                    AbsFolder(f.optString("id"), f.optString("fullPath"))
                }
            )
        }
    }

    fun parseItems(text: String): JSONArray =
        JSONObject(text).optJSONArray("results") ?: JSONArray()

    fun bookFrom(o: JSONObject): AbsBook {
        val media = o.optJSONObject("media") ?: JSONObject()
        val md = media.optJSONObject("metadata") ?: JSONObject()
        return AbsBook(
            itemId = o.optString("id"),
            libraryId = o.optString("libraryId"),
            title = md.optString("title").ifBlank { "Untitled" },
            author = md.optString("authorName").ifBlank { names(md.optJSONArray("authors")) },
            narrator = md.optString("narratorName").ifBlank { strings(md.optJSONArray("narrators")).joinToString(", ") },
            series = seriesNames(md),
            durationSec = media.optDouble("duration", 0.0).let { if (it.isNaN()) 0.0 else it },
            addedAt = o.optLong("addedAt"),
            hasCover = !media.isNull("coverPath") && media.optString("coverPath").isNotBlank()
        )
    }

    fun podcastFrom(o: JSONObject): AbsPodcast {
        val media = o.optJSONObject("media") ?: JSONObject()
        val md = media.optJSONObject("metadata") ?: JSONObject()
        val episodes = media.optJSONArray("episodes")
        return AbsPodcast(
            itemId = o.optString("id"),
            libraryId = o.optString("libraryId"),
            title = md.optString("title").ifBlank { "Untitled" },
            author = md.optString("author"),
            feedUrl = md.optString("feedUrl").takeUnless { md.isNull("feedUrl") } ?: "",
            episodeCount = media.optInt("numEpisodes", episodes?.length() ?: 0),
            addedAt = o.optLong("addedAt"),
            hasCover = !media.isNull("coverPath") && media.optString("coverPath").isNotBlank()
        )
    }

    fun episodeFrom(itemId: String, podcastTitle: String, e: JSONObject): AbsEpisode {
        val audioFile = e.optJSONObject("audioFile")
        val track = e.optJSONObject("audioTrack")
        val ino = audioFile?.optString("ino")?.takeIf { it.isNotBlank() }
            ?: track?.optString("contentUrl")?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
        val duration = listOf(
            e.optDouble("duration", Double.NaN),
            audioFile?.optDouble("duration", Double.NaN) ?: Double.NaN,
            track?.optDouble("duration", Double.NaN) ?: Double.NaN
        ).firstOrNull { !it.isNaN() && it > 0 } ?: 0.0
        return AbsEpisode(
            itemId = e.optString("libraryItemId").ifBlank { itemId },
            episodeId = e.optString("id"),
            title = e.optString("title").ifBlank { "Episode" },
            podcastTitle = podcastTitle,
            description = stripHtml(e.optString("description")),
            publishedAt = e.optLong("publishedAt"),
            durationSec = duration,
            ino = ino
        )
    }

    fun bookDetailFrom(o: JSONObject): AbsBookDetail {
        val media = o.optJSONObject("media") ?: JSONObject()
        val md = media.optJSONObject("metadata") ?: JSONObject()
        val audioFiles = media.optJSONArray("audioFiles") ?: JSONArray()
        val sizes = HashMap<String, Long>()
        val names = HashMap<String, String>()
        for (i in 0 until audioFiles.length()) {
            val f = audioFiles.getJSONObject(i)
            val meta = f.optJSONObject("metadata")
            sizes[f.optString("ino")] = meta?.optLong("size") ?: 0L
            names[f.optString("ino")] = meta?.optString("filename") ?: ""
        }
        val tracksJson = media.optJSONArray("tracks") ?: JSONArray()
        val tracks = (0 until tracksJson.length()).mapNotNull { i ->
            val t = tracksJson.getJSONObject(i)
            val ino = t.optString("contentUrl").substringAfterLast('/').takeIf { it.isNotBlank() }
                ?: t.optJSONObject("metadata")?.optString("ino")
                ?: return@mapNotNull null
            AbsTrack(
                ino = ino,
                startOffsetSec = t.optDouble("startOffset", 0.0),
                durationSec = t.optDouble("duration", 0.0),
                mimeType = t.optString("mimeType").takeIf { it.isNotBlank() },
                fileName = names[ino] ?: t.optJSONObject("metadata")?.optString("filename").orEmpty(),
                sizeBytes = sizes[ino] ?: 0L
            )
        }.sortedBy { it.startOffsetSec }
        val chaptersJson = media.optJSONArray("chapters") ?: JSONArray()
        val chapters = (0 until chaptersJson.length()).map { i ->
            val c = chaptersJson.getJSONObject(i)
            AbsChapter(c.optDouble("start", 0.0), c.optDouble("end", 0.0), c.optString("title").ifBlank { "Chapter ${i + 1}" })
        }
        return AbsBookDetail(
            book = bookFrom(o),
            description = stripHtml(md.optString("description").takeUnless { md.isNull("description") } ?: ""),
            tracks = tracks,
            chapters = chapters
        )
    }

    fun podcastDetailFrom(o: JSONObject): AbsPodcastDetail {
        val podcast = podcastFrom(o)
        val media = o.optJSONObject("media") ?: JSONObject()
        val md = media.optJSONObject("metadata") ?: JSONObject()
        val eps = media.optJSONArray("episodes") ?: JSONArray()
        val episodes = (0 until eps.length())
            .map { episodeFrom(podcast.itemId, podcast.title, eps.getJSONObject(it)) }
            .sortedByDescending { it.publishedAt }
        return AbsPodcastDetail(
            podcast = podcast.copy(episodeCount = episodes.size),
            description = stripHtml(md.optString("description").takeUnless { md.isNull("description") } ?: ""),
            episodes = episodes
        )
    }

    fun progressFrom(p: JSONObject): AbsProgress = AbsProgress(
        itemId = p.optString("libraryItemId"),
        episodeId = p.optString("episodeId").takeIf { it.isNotBlank() && !p.isNull("episodeId") },
        currentTimeSec = p.optDouble("currentTime", 0.0),
        durationSec = p.optDouble("duration", 0.0),
        isFinished = p.optBoolean("isFinished"),
        lastUpdate = p.optLong("lastUpdate")
    )

    private fun names(arr: JSONArray?): String =
        (0 until (arr?.length() ?: 0)).joinToString(", ") { arr!!.optJSONObject(it)?.optString("name").orEmpty() }

    private fun strings(arr: JSONArray?): List<String> =
        (0 until (arr?.length() ?: 0)).map { arr!!.optString(it) }.filter { it.isNotBlank() }

    private fun seriesNames(md: JSONObject): List<String> {
        val arr = md.optJSONArray("series")
        if (arr != null && arr.length() > 0) {
            return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
        }
        val raw = md.optString("seriesName").takeUnless { md.isNull("seriesName") } ?: return emptyList()
        return raw.split(", ").map { it.substringBeforeLast(" #").trim() }.filter { it.isNotBlank() }.distinct()
    }

    companion object {
        fun stripHtml(s: String): String =
            android.text.Html.fromHtml(s, android.text.Html.FROM_HTML_MODE_COMPACT).toString().trim()
    }
}
