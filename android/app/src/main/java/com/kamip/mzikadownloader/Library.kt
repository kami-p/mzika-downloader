package com.kamip.mzikadownloader

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** The phone's shared Music folder, where Mzika and other players look. */
class Library(context: Context) {
    private val resolver = context.contentResolver
    private val songs = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun has(folder: String, name: String): Boolean =
        resolver.query(
            songs, arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} = ?",
            arrayOf("$folder/", name), null,
        )?.use { it.count > 0 } ?: false

    fun add(file: File, folder: String, name: String, type: String) {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "$folder/")
            put(MediaStore.Audio.Media.MIME_TYPE, type)
            put(MediaStore.Audio.Media.IS_PENDING, 1) // hidden until complete
        }
        val uri: Uri = resolver.insert(songs, values) ?: throw IOException("Couldn't create the file")
        try {
            val target = resolver.openOutputStream(uri) ?: throw IOException("Couldn't write the file")
            target.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(ContentUris.withAppendedId(songs, ContentUris.parseId(uri)), null, null)
            throw e
        }
    }

    companion object {
        const val ROOT = "Music/Mzika Downloader"
    }
}
