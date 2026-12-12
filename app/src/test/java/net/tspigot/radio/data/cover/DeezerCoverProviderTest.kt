package net.tspigot.radio.data.cover

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DeezerCoverProviderTest {

    @Test
    fun buildDeezerSearchUrl_stripsTrailingAnnotationAndEncodesParameters() {
        val url = buildDeezerSearchUrl(
            SongCoverQuery(
                title = "Instant Crush (2013 France)",
                artist = "Daft Punk"
            )
        )!!

        assertEquals("https", url.scheme)
        assertEquals("api.deezer.com", url.host)
        assertEquals("/search/track", url.encodedPath)
        assertEquals("Daft Punk Instant Crush", url.queryParameter("q"))
        assertEquals("5", url.queryParameter("limit"))
    }

    @Test
    fun buildDeezerSearchUrl_handlesBlankArtistAndBlankTitle() {
        val titleOnly = buildDeezerSearchUrl(SongCoverQuery(title = "Instant Crush", artist = "  "))!!
        assertEquals("Instant Crush", titleOnly.queryParameter("q"))

        assertNull(buildDeezerSearchUrl(SongCoverQuery(title = "   ", artist = "Daft Punk")))
    }

    @Test
    fun parseDeezerCoverResult_picksBestMatchPrefersCoverBigAndUpgradesHttps() {
        val payload = JSONObject().put(
            "data",
            JSONArray()
                .put(
                    JSONObject()
                        .put("title", "Instant Crush (Cover)")
                        .put("artist", JSONObject().put("name", "Tribute Band"))
                        .put(
                            "album",
                            JSONObject()
                                .put("title", "Hits")
                                .put("cover_big", "https://cdn.example/wrong-500.jpg")
                        )
                )
                .put(
                    JSONObject()
                        .put("title", "Instant Crush (feat. Julian Casablancas)")
                        .put("title_short", "Instant Crush")
                        .put("artist", JSONObject().put("name", "Daft Punk"))
                        .put(
                            "album",
                            JSONObject()
                                .put("title", "Random Access Memories")
                                .put("cover_big", "http://cdn.example/ram-500.jpg")
                                .put("cover_xl", "https://cdn.example/ram-1000.jpg")
                                .put("cover_medium", "https://cdn.example/ram-250.jpg")
                        )
                )
        ).toString()

        val result = parseDeezerCoverResult(
            jsonText = payload,
            query = SongCoverQuery(title = "Instant Crush", artist = "Daft Punk")
        )!!

        assertEquals("deezer", result.source)
        assertEquals("https://cdn.example/ram-500.jpg", result.imageUrl)
        assertEquals(
            listOf("https://cdn.example/ram-1000.jpg", "https://cdn.example/ram-250.jpg"),
            result.fallbackImageUrls
        )
    }

    @Test
    fun parseDeezerCoverResult_rejectsUnrelatedResults() {
        val payload = JSONObject().put(
            "data",
            JSONArray().put(
                JSONObject()
                    .put("title", "Other Song")
                    .put("artist", JSONObject().put("name", "Other Artist"))
                    .put("album", JSONObject().put("cover_big", "https://cdn.example/other.jpg"))
            )
        ).toString()

        assertNull(
            parseDeezerCoverResult(
                jsonText = payload,
                query = SongCoverQuery(title = "Obscure Track (1972 Poland)", artist = "Rare Band")
            )
        )
    }

    @Test
    fun parseDeezerCoverResult_throwsIOExceptionOnDeezerErrorPayload() {
        val errorPayload = JSONObject().put(
            "error",
            JSONObject()
                .put("type", "Exception")
                .put("message", "Quota limit exceeded")
                .put("code", 4)
        ).toString()

        assertThrows(IOException::class.java) {
            parseDeezerCoverResult(
                jsonText = errorPayload,
                query = SongCoverQuery(title = "Instant Crush", artist = "Daft Punk")
            )
        }
    }

    @Test
    fun parseDeezerCoverResult_returnsNullOnMalformedOrEmptyJson() {
        val query = SongCoverQuery(title = "Song", artist = "Artist")
        assertNull(parseDeezerCoverResult("", query))
        assertNull(parseDeezerCoverResult("{not json", query))
        assertNull(parseDeezerCoverResult("""{"data":[]}""", query))
    }
}
