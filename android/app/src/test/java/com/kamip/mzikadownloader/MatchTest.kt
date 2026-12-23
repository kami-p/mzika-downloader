package com.kamip.mzikadownloader

import com.kamip.mzikadownloader.YouTubeMusic.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MatchTest {
    private fun song(title: String, vararg artists: String, seconds: Int = 200) =
        Song("id", title, artists.toList(), seconds, "Album", artists[0], "2020-01-01", 1, null)

    @Test fun prefersTheOriginalOverOtherVersions() = assertEquals(
        "original",
        YouTubeMusic.best(
            song("Neon Kick", "Test Band"),
            listOf(Result("live", "Neon Kick (Live)", "Test Band", 201), Result("original", "Neon Kick", "Test Band", 200)),
        ),
    )

    @Test fun keepsTheVersionThatWasAskedFor() = assertEquals(
        "remix",
        YouTubeMusic.best(
            song("Neon Kick - Remix", "Test Band"),
            listOf(Result("original", "Neon Kick", "Test Band", 200), Result("remix", "Neon Kick (Remix)", "Test Band", 200)),
        ),
    )

    @Test fun ignoresAccentsAndFeaturedArtists() = assertEquals(
        "match",
        YouTubeMusic.best(
            song("Café (feat. Someone Else)", "Zoé"), listOf(Result("match", "Cafe", "Zoe", 202)),
        ),
    )

    @Test fun acceptsNamesInAnotherAlphabet() = assertEquals(
        "match", YouTubeMusic.best(song("يا رايح", "رشيد طه"), listOf(Result("match", "Ya Rayah", "Rachid Taha", 201))),
    )

    @Test fun refusesUnrelatedSongs() {
        assertNull(YouTubeMusic.best(song("Neon Kick", "Test Band"), listOf(Result("x", "Something", "Nobody", 210))))
        assertNull(YouTubeMusic.best(song("Neon Kick", "Test Band"), listOf(Result("x", "Neon Kick", "Test Band", 400))))
    }

    @Test fun findsLinksInSharedText() {
        assertEquals(
            "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
            Spotify.findLink("Listen: https://open.spotify.com/intl-fr/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"),
        )
        assertNull(Spotify.findLink("https://example.com/playlist/1"))
    }

    @Test fun makesSafeFileNames() {
        assertEquals("AC-DC - What-", Converter.safeName("AC/DC - What?"))
        assertEquals("Untitled", Converter.safeName("..."))
    }
}
