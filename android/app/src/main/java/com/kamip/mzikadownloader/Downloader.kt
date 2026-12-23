package com.kamip.mzikadownloader

import android.content.Context
import android.util.Log
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The current (or last) download. Same states as app.py, so both share one page. */
object Downloader {
    private const val AT_ONCE = 2
    private const val TAG = "MzikaDownloader"

    private class Row(val song: Song) {
        var state = "waiting"
        var percent = 0
        var text = "Waiting"
    }

    private class Stopped : Exception()

    private var rows = listOf<Row>()
    private var name = ""
    private var status = ""
    private var error = ""
    private val converting = ConcurrentHashMap.newKeySet<Process>()
    @Volatile private var stopping = false
    @Volatile var running = false
        private set

    /** Called after every change, for the notification. */
    @Volatile var onChange: () -> Unit = {}

    @Synchronized
    fun snapshot(): JSONObject = JSONObject()
        .put("running", running).put("status", status).put("error", error).put("name", name)
        .put("songs", JSONArray(rows.map {
            JSONObject().put("id", it.song.id).put("title", it.song.title).put("artist", it.song.artists.joinToString(", "))
                .put("state", it.state).put("percent", it.percent).put("text", it.text)
        }))

    /** Name, finished songs and all songs, for the notification. */
    @Synchronized
    fun progress() = Triple(name.ifEmpty { status }, rows.count { it.state == "done" || it.state == "failed" }, rows.size)

    @Synchronized
    fun start(context: Context, link: String, format: String) {
        if (running) throw UserError("A download is already running.")
        val app = context.applicationContext
        running = true
        stopping = false
        rows = emptyList()
        name = ""
        error = ""
        status = "Starting…"
        Thread { run(app, link, format) }.start()
    }

    fun stop() {
        if (!running) return
        stopping = true
        say("Stopping…")
        synchronized(this) { rows.map { it.song.id } }.forEach(YoutubeDL::destroyProcessById)
        converting.forEach(Process::destroy)
    }

    private fun say(text: String) {
        synchronized(this) { status = text }
        onChange()
    }

    private fun update(row: Row, state: String, percent: Int, text: String) {
        synchronized(this) {
            row.state = state
            row.percent = percent
            row.text = text
        }
        onChange()
    }

    private fun checkStop() {
        if (stopping) throw Stopped()
    }

    private fun run(context: Context, link: String, format: String) {
        val temp = File(context.cacheDir, "songs").apply { deleteRecursively(); mkdirs() }
        var problem = ""
        try {
            say("Reading the list from Spotify…")
            val tape = Spotify.read(link)
            checkStop()
            synchronized(this) {
                name = tape.name
                rows = tape.songs.map(::Row)
            }
            prepareTools(context)
            say("Downloading…")
            val folder = Library.ROOT + if (tape.isList) "/${Converter.safeName(tape.name)}" else ""
            val pool = Executors.newFixedThreadPool(AT_ONCE)
            rows.forEach { row -> pool.execute { download(context, row, folder, format, temp) } }
            pool.shutdown()
            pool.awaitTermination(1, TimeUnit.DAYS)
        } catch (_: Stopped) {
        } catch (e: UserError) {
            problem = e.message.orEmpty()
        } catch (e: IOException) {
            Log.e(TAG, "Download failed", e)
            problem = "No connection to Spotify. Check your internet and try again. (${e.message})"
        } catch (e: Exception) {
            Log.e(TAG, "Download failed", e)
            problem = "${e.javaClass.simpleName}: ${e.message}"
        }
        temp.deleteRecursively()
        synchronized(this) {
            rows.filter { it.state == "waiting" || it.state == "active" }.forEach {
                it.state = "stopped"
                it.percent = 0
                it.text = "Not downloaded"
            }
            val done = "${rows.count { it.state == "done" }} of ${rows.size} songs saved"
            error = problem
            status = if (problem.isNotEmpty()) "Something went wrong" else if (stopping) "Stopped: $done" else "Finished: $done"
            running = false
        }
        onChange()
    }

    private fun prepareTools(context: Context) {
        say("Getting the tools ready…")
        YoutubeDL.init(context)
        FFmpeg.init(context)
        // YouTube changes often; an old yt-dlp is the usual reason downloads fail.
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - settings.getLong("updated", 0) > TimeUnit.DAYS.toMillis(1)) {
            checkStop()
            say("Updating yt-dlp…")
            try {
                YoutubeDL.updateYoutubeDL(context)
                settings.edit().putLong("updated", now).apply()
            } catch (e: Exception) {
                Log.w(TAG, "yt-dlp update failed, using the current one", e)
            }
        }
        checkStop()
    }

    private fun download(context: Context, row: Row, folder: String, format: String, temp: File) {
        val song = row.song
        val library = Library(context)
        val fileName = Converter.safeName("${song.artists.joinToString(", ")} - ${song.title}") + ".$format"
        try {
            checkStop()
            if (library.has(folder, fileName)) return update(row, "done", 100, "Already had it")

            update(row, "active", 5, "Searching for song")
            val video = YouTubeMusic.findVideo(song) ?: throw UserError("No match found on YouTube")
            checkStop()

            update(row, "active", 15, "Downloading")
            val request = YoutubeDLRequest("https://www.youtube.com/watch?v=$video")
                .addOption("--no-playlist")
                .addOption("-f", if (format == "m4a") "bestaudio[ext=m4a]/bestaudio/best" else "bestaudio/best")
                .addOption("-o", "${temp.path}/${song.id}.%(ext)s")
            YoutubeDL.execute(request, song.id) { percent, _, _ ->
                if (percent > 0) update(row, "active", 15 + (percent * 0.6).toInt(), "Downloading")
            }
            checkStop()
            val audio = temp.listFiles { file -> file.nameWithoutExtension == song.id }?.firstOrNull()
                ?: throw IOException("yt-dlp saved nothing")

            update(row, "active", 78, "Converting")
            val cover = song.cover?.let { url ->
                try {
                    File(temp, "${song.id}.cover").also { Net.save(url, it) }
                } catch (e: IOException) {
                    Log.w(TAG, "No cover for ${song.title}", e)
                    null // a song without its cover is still fine
                }
            }
            val output = File(temp, "${song.id}.out")
            ffmpeg(context, Converter.arguments(audio, cover, song, format, output))
            checkStop()
            library.add(output, folder, fileName, Converter.FORMATS.getValue(format))
            update(row, "done", 100, "Saved")
        } catch (e: Exception) {
            if (stopping) return
            Log.e(TAG, "Failed: ${song.title}", e)
            update(row, "failed", 0, explain(e))
        } finally {
            temp.listFiles { file -> file.name.startsWith(song.id) }?.forEach(File::delete)
        }
    }

    private fun ffmpeg(context: Context, arguments: List<String>) {
        val packages = File(context.noBackupFilesDir, "youtubedl-android/packages")
        val program = File(context.applicationInfo.nativeLibraryDir, "libffmpeg.so")
        val process = ProcessBuilder(listOf(program.path) + arguments).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = "$packages/python/usr/lib:$packages/ffmpeg/usr/lib"
        }.start()
        converting += process
        try {
            val output = process.inputStream.bufferedReader().readText()
            if (process.waitFor() != 0) throw IOException("Converting failed: ${output.trim().takeLast(200)}")
        } finally {
            converting -= process
        }
    }

    private fun explain(e: Exception): String {
        if (e is UserError) return e.message.orEmpty()
        if (e is HttpError && (e.code == 403 || e.code == 429)) return "YouTube is limiting searches. Wait a while, then try again"
        val lines = e.message.orEmpty().lines()
        val line = lines.lastOrNull { it.startsWith("ERROR:") } ?: lines.firstOrNull { it.isNotBlank() }
        return line?.removePrefix("ERROR:")?.trim()?.take(200) ?: e.javaClass.simpleName
    }
}
