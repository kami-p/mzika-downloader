package com.kamip.mzikadownloader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Asks the real Spotify and YouTube Music. Run with LIVE=1 when lookups stop working. */
class LiveTest {
    @Before fun onlyWhenAsked() = assumeTrue(System.getenv("LIVE") == "1")

    @Test fun readsAPlaylistAndFindsItsSongs() {
        val tape = Spotify.read("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M")
        println("${tape.name}: ${tape.songs.size} songs; first: ${tape.songs.first()}")
        assertTrue(tape.songs.size > 20)
        val found = tape.songs.take(12).count { song ->
            YouTubeMusic.findVideo(song).also { println("${song.artists} - ${song.title} -> $it") } != null
        }
        assertTrue("only $found of 12 found", found >= 10)
    }

    @Test fun readsAnAlbum() {
        val tape = Spotify.read("https://open.spotify.com/album/4aawyAB9vmqN3uQ7FjRGTy")
        assertEquals("Global Warming", tape.name)
        assertEquals(18, tape.songs.size)
        println(tape.songs.last())
    }

    @Test fun readsOneSong() {
        val tape = Spotify.read("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT")
        println(tape.songs)
        assertEquals("Rick Astley", tape.songs.single().artists.joinToString())
    }

    @Test fun explainsAMissingPlaylist() {
        val error = runCatching { Spotify.read("https://open.spotify.com/playlist/0000000000000000000000") }.exceptionOrNull()
        println(error)
        assertTrue(error is UserError)
    }
}
