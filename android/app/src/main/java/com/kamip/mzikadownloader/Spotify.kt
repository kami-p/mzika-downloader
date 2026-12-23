package com.kamip.mzikadownloader

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

data class Song(
    val id: String,
    val title: String,
    val artists: List<String>,
    val seconds: Int,
    val album: String,
    val albumArtist: String,
    val date: String,
    val track: Int,
    val cover: String?,
)

class Tape(val name: String, val isList: Boolean, val songs: List<Song>)

/** A problem to show to the user as it is. */
class UserError(message: String) : Exception(message)

/**
 * Reads public playlists, albums and songs the way Spotify's own web player does.
 * The embed page hands out an anonymous token, and the player's script holds the
 * ids ("hashes") of the queries it may ask.
 */
object Spotify {
    private val LINK = Regex("""https?://open\.spotify\.com/(?:intl-[a-z-]+/)?(playlist|album|track)/([A-Za-z0-9]+)""")
    private const val PAGE = 100

    /** The first Spotify link in some text, without tracking extras. */
    fun findLink(text: String): String? =
        LINK.find(text)?.destructured?.let { (kind, id) -> "https://open.spotify.com/$kind/$id" }

    fun read(link: String): Tape {
        val (kind, id) = LINK.find(link)?.destructured
            ?: throw UserError("That doesn't look like a Spotify playlist, album or song link.")
        val session = Session(kind, id)
        val tape = when (kind) {
            "playlist" -> playlist(session, "spotify:playlist:$id")
            "album" -> album(session, "spotify:album:$id")
            else -> track(session, "spotify:track:$id")
        }
        if (tape.songs.isEmpty()) throw UserError("No songs found. Is it empty or private?")
        return tape
    }

    private class Session(kind: String, id: String) {
        private val token = Regex(""""accessToken":"([^"]+)"""")
            .find(Net.text("https://open.spotify.com/embed/$kind/$id"))?.groupValues?.get(1)
            ?: throw UserError("Spotify didn't open that link. Is it private?")
        private val script = Regex("""https://open\.spotifycdn\.com/cdn/build/web-player/web-player\.[0-9a-f]+\.js""")
            .find(Net.text("https://open.spotify.com/"))?.value?.let { Net.text(it) }
            ?: throw UserError("Spotify's website has changed. This app needs an update.")

        fun query(name: String, variables: JSONObject): JSONObject {
            val hash = Regex(""""$name","query","([0-9a-f]{64})"""").find(script)?.groupValues?.get(1)
                ?: throw UserError("Spotify's website has changed. This app needs an update.")
            val extensions = JSONObject().put("persistedQuery", JSONObject().put("version", 1).put("sha256Hash", hash))
            val url = "https://api-partner.spotify.com/pathfinder/v1/query?operationName=$name" +
                "&variables=${encode(variables)}&extensions=${encode(extensions)}"
            val headers = mapOf("Authorization" to "Bearer $token", "Accept" to "application/json", "app-platform" to "WebPlayer")
            return JSONObject(Net.text(url, headers)).optJSONObject("data")
                ?: throw UserError("Spotify didn't return this one. Is it private?")
        }

        private fun encode(json: JSONObject) = URLEncoder.encode(json.toString(), "UTF-8")
    }

    private fun playlist(session: Session, uri: String): Tape {
        val songs = mutableListOf<Song>()
        var name = ""
        var offset = 0
        do {
            val page = session.query(
                "fetchPlaylist",
                JSONObject().put("uri", uri).put("offset", offset).put("limit", PAGE).put("enableWatchFeedEntrypoint", false),
            ).getJSONObject("playlistV2")
            val content = page.optJSONObject("content")
                ?: throw UserError("Spotify can't find that playlist. Is it private?")
            name = page.optString("name").ifBlank { name }
            for (item in content.getJSONArray("items").objects()) {
                val track = item.optJSONObject("itemV2")?.optJSONObject("data") ?: continue
                if (track.optString("__typename") != "Track") continue // podcasts, local files
                song(track, track.optJSONObject("albumOfTrack"))?.let(songs::add)
            }
            offset += PAGE
        } while (offset < content.optInt("totalCount"))
        return Tape(name.ifBlank { "Playlist" }, true, songs.distinctBy { it.id })
    }

    private fun album(session: Session, uri: String): Tape {
        val songs = mutableListOf<Song>()
        var name = ""
        var offset = 0
        do {
            val album = session.query(
                "getAlbum", JSONObject().put("uri", uri).put("locale", "").put("offset", offset).put("limit", PAGE),
            ).getJSONObject("albumUnion")
            val tracks = album.optJSONObject("tracksV2") ?: throw UserError("Spotify can't find that album.")
            name = album.optString("name")
            for (item in tracks.getJSONArray("items").objects()) {
                song(item.optJSONObject("track") ?: continue, album)?.let(songs::add)
            }
            offset += PAGE
        } while (offset < tracks.optInt("totalCount"))
        return Tape(name.ifBlank { "Album" }, true, songs.distinctBy { it.id })
    }

    private fun track(session: Session, uri: String): Tape {
        val track = session.query("getTrack", JSONObject().put("uri", uri)).getJSONObject("trackUnion")
        val song = song(track, track.optJSONObject("albumOfTrack"))
        return Tape(song?.title.orEmpty(), false, listOfNotNull(song))
    }

    private fun song(track: JSONObject, album: JSONObject?): Song? {
        val title = track.optString("name").ifBlank { return null }
        val artists = (names(track.optJSONObject("artists")) +
            names(track.optJSONObject("firstArtist")) + names(track.optJSONObject("otherArtists"))).ifEmpty { listOf("Unknown artist") }
        val duration = track.optJSONObject("trackDuration") ?: track.optJSONObject("duration")
        val covers = album?.optJSONObject("coverArt")?.optJSONArray("sources")?.objects().orEmpty()
        return Song(
            id = track.getString("uri").substringAfterLast(':'),
            title = title,
            artists = artists,
            seconds = ((duration?.optLong("totalMilliseconds") ?: 0) / 1000).toInt(),
            album = album?.optString("name").orEmpty(),
            albumArtist = names(album?.optJSONObject("artists")).firstOrNull() ?: artists.first(),
            date = album?.optJSONObject("date")?.optString("isoString").orEmpty().take(10),
            track = track.optInt("trackNumber"),
            cover = covers.maxByOrNull { it.optInt("width") }?.optString("url"),
        )
    }

    private fun names(artists: JSONObject?): List<String> =
        artists?.optJSONArray("items")?.objects().orEmpty()
            .mapNotNull { it.optJSONObject("profile")?.optString("name")?.ifBlank { null } }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull(::optJSONObject)
