package com.kamip.mzikadownloader

import java.io.File

/** Builds the FFmpeg command that converts, tags and adds the cover in one go. */
object Converter {
    val FORMATS = mapOf("mp3" to "audio/mpeg", "m4a" to "audio/mp4")

    fun arguments(input: File, cover: File?, song: Song, format: String, output: File): List<String> = buildList {
        this += listOf("-y", "-nostdin", "-loglevel", "error", "-i", input.path)
        if (cover != null) this += listOf("-i", cover.path, "-map", "0:a:0", "-map", "1:v:0", "-c:v", "mjpeg", "-disposition:v", "attached_pic")
        else this += listOf("-map", "0:a:0")
        this += when {
            format == "mp3" -> listOf("-c:a", "libmp3lame", "-b:a", "192k", "-id3v2_version", "3")
            input.extension == "m4a" -> listOf("-c:a", "copy")
            else -> listOf("-c:a", "aac", "-b:a", "160k")
        }
        this += listOf("-map_metadata", "-1")
        val tags = mapOf(
            "title" to song.title,
            "artist" to song.artists.joinToString(", "),
            "album" to song.album,
            "album_artist" to song.albumArtist,
            "date" to song.date,
            "track" to song.track.takeIf { it > 0 }?.toString().orEmpty(),
        )
        for ((name, value) in tags) if (value.isNotBlank()) this += listOf("-metadata", "$name=$value")
        this += listOf("-f", if (format == "m4a") "mp4" else format, output.path)
    }

    /** A name that is safe as a file or folder on Android. */
    fun safeName(name: String): String =
        name.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "-").trim(' ', '.').take(120).trim().ifEmpty { "Untitled" }
}
