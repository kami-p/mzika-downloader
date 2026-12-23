package com.kamip.mzikadownloader

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import kotlin.math.abs

/** Finds the YouTube Music recording that matches a Spotify song. */
object YouTubeMusic {
    class Result(val videoId: String, val title: String, val artists: String, val seconds: Int)

    private const val SONGS = "EgWKAQIIAWoKEAkQBRAKEAMQBA=="
    private const val VIDEOS = "EgWKAQIQAWoKEAkQBRAKEAMQBA=="
    private val TIME = Regex("""(?:(\d+):)?(\d+):(\d\d)""")
    private val EXTRAS = Regex("""[(\[](feat|ft|with)\b[^)\]]*[)\]]|\b(feat|ft)\. .*""")
    private val WORD = Regex("""[\p{L}\p{N}]+""")
    private val VARIANTS = setOf(
        "live", "remix", "karaoke", "cover", "instrumental", "acoustic", "sped", "slowed", "nightcore", "8d", "tribute",
    )

    fun findVideo(song: Song): String? {
        val query = "${song.artists.joinToString(" ")} ${song.title}"
        return best(song, search(query, SONGS)) ?: best(song, search(query, VIDEOS))
    }

    fun search(query: String, filter: String = SONGS): List<Result> {
        val client = JSONObject().put("clientName", "WEB_REMIX").put("clientVersion", "1.20251215.01.00").put("hl", "en")
        val body = JSONObject().put("context", JSONObject().put("client", client)).put("query", query).put("params", filter)
        val answer = Net.text(
            "https://youtubei.googleapis.com/youtubei/v1/search?prettyPrint=false",
            mapOf("Content-Type" to "application/json", "Origin" to "https://music.youtube.com"),
            body.toString(),
        )
        val rows = mutableListOf<JSONObject>()
        collect(JSONObject(answer), rows)
        return rows.mapNotNull(::parse)
    }

    private fun collect(node: Any?, rows: MutableList<JSONObject>) {
        when (node) {
            is JSONObject -> {
                val row = node.optJSONObject("musicResponsiveListItemRenderer")
                if (row != null) rows += row else node.keys().forEach { collect(node.opt(it), rows) }
            }
            is JSONArray -> for (i in 0 until node.length()) collect(node.opt(i), rows)
        }
    }

    private fun parse(row: JSONObject): Result? {
        val id = row.optJSONObject("playlistItemData")?.optString("videoId")?.ifBlank { null } ?: return null
        val columns = row.optJSONArray("flexColumns")?.objects().orEmpty().map { column ->
            column.optJSONObject("musicResponsiveListItemFlexColumnRenderer")?.optJSONObject("text")
                ?.optJSONArray("runs")?.objects().orEmpty().map { it.optString("text") }
        }
        val title = columns.getOrNull(0)?.joinToString("") ?: return null
        val details = columns.getOrNull(1).orEmpty() // artist, " • ", album or views, " • ", time
        val time = details.lastOrNull()?.let(TIME::matchEntire) ?: return null
        val (hours, minutes, seconds) = time.destructured
        return Result(
            id, title, details.takeWhile { it != " • " }.joinToString(""),
            (hours.ifEmpty { "0" }.toInt() * 60 + minutes.toInt()) * 60 + seconds.toInt(),
        )
    }

    fun best(song: Song, results: List<Result>): String? {
        val title = words(song.title)
        val artists = words(song.artists.joinToString(" "))
        return results.mapIndexedNotNull { rank, result ->
            val off = abs(result.seconds - song.seconds)
            if (off > 20) return@mapIndexedNotNull null
            // Videos often name the artist in the title, so look for both everywhere.
            val found = words(result.title)
            val titleMatch = title.share(found)
            val artistMatch = artists.share(words(result.artists) + found)
            // Same length and top of the list also counts: names may be in another alphabet.
            if (titleMatch + artistMatch < 0.8 && !(rank == 0 && off <= 2)) return@mapIndexedNotNull null
            val wrongVersion = (found intersect VARIANTS) - words(song.title, keepExtras = true)
            val score = 2 * titleMatch + artistMatch - off / 10.0 - rank * 0.1 - wrongVersion.size * 1.5
            score to result
        }.maxByOrNull { it.first }?.second?.videoId
    }

    private fun Set<String>.share(other: Set<String>) = if (isEmpty()) 0.0 else count { it in other }.toDouble() / size

    private fun words(text: String, keepExtras: Boolean = false): Set<String> {
        val plain = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("""\p{Mn}+"""), "")
        return WORD.findAll(if (keepExtras) plain else plain.replace(EXTRAS, "")).map { it.value }.toSet()
    }
}
