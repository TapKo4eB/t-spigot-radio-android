package net.tspigot.radio.data.cover

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ItunesCoverProviderTest {

    @Test
    fun buildItunesSearchUrl_stripsTrailingAnnotationAndEncodesParameters() {
        val url = buildItunesSearchUrl(
            SongCoverQuery(
                title = "Put Everything Together (1972 Poland)",
                artist = "PLUS"
            )
        )!!

        assertEquals("https", url.scheme)
        assertEquals("itunes.apple.com", url.host)
        assertEquals("/search", url.encodedPath)
        assertEquals("PLUS Put Everything Together", url.queryParameter("term"))
        assertEquals("music", url.queryParameter("media"))
        assertEquals("song", url.queryParameter("entity"))
        assertEquals("5", url.queryParameter("limit"))
    }

    @Test
    fun buildItunesSearchUrl_handlesBlankArtistAndBlankTitle() {
        val titleOnly = buildItunesSearchUrl(SongCoverQuery(title = "Bohemian Rhapsody", artist = "   "))!!
        assertEquals("Bohemian Rhapsody", titleOnly.queryParameter("term"))

        assertNull(buildItunesSearchUrl(SongCoverQuery(title = "   ", artist = "Queen")))
    }

    @Test
    fun upgradeItunesArtworkUrl_upgradesSizeAndHttps() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music/v4/aa/bb/100x100bb/600x600bb.jpg",
            upgradeItunesArtworkUrl(
                "http://is1-ssl.mzstatic.com/image/thumb/Music/v4/aa/bb/100x100bb/100x100bb.jpg",
                sizePx = 600
            )
        )
        assertEquals(
            "https://a1.itunes.apple.com/r10/Music/3b/6a/33/600x600bb.jpg",
            upgradeItunesArtworkUrl(
                "http://a1.itunes.apple.com/r10/Music/3b/6a/33/100x100-75.jpg",
                sizePx = 600
            )
        )
        assertEquals(
            "https://example.com/custom-cover.png",
            upgradeItunesArtworkUrl("http://example.com/custom-cover.png", sizePx = 600)
        )
    }

    @Test
    fun parseItunesCoverResult_picksBestMatchingTrackOverUnrelatedFirstResult() {
        val payload = JSONObject().put(
            "results",
            JSONArray()
                .put(
                    JSONObject()
                        .put("trackName", "Upside Down (Karaoke Tribute)")
                        .put("artistName", "Studio Karaoke Band")
                        .put("artworkUrl100", "https://example.com/wrong/100x100bb.jpg")
                )
                .put(
                    JSONObject()
                        .put("trackName", "Upside Down (Remastered)")
                        .put("artistName", "Jack Johnson")
                        .put("collectionName", "Curious George")
                        .put("artworkUrl100", "http://example.com/right/100x100bb.jpg")
                )
        ).toString()

        val result = parseItunesCoverResult(
            jsonText = payload,
            query = SongCoverQuery(title = "Upside Down (2006 USA)", artist = "Jack Johnson")
        )!!

        assertEquals("itunes", result.source)
        assertEquals("https://example.com/right/600x600bb.jpg", result.imageUrl)
        assertEquals(listOf("https://example.com/right/100x100bb.jpg"), result.fallbackImageUrls)
    }

    @Test
    fun parseItunesCoverResult_rejectsUnrelatedResultsForObscureTrack() {
        val payload = JSONObject().put(
            "results",
            JSONArray().put(
                JSONObject()
                    .put("trackName", "Totally Different Song")
                    .put("artistName", "Unrelated Artist")
                    .put("artworkUrl100", "https://example.com/unrelated/100x100bb.jpg")
            )
        ).toString()

        val result = parseItunesCoverResult(
            jsonText = payload,
            query = SongCoverQuery(title = "Obscure Track (1972 Poland)", artist = "Rare Band")
        )

        assertNull(result)
    }

    @Test
    fun parseItunesCoverResult_matchesDiacriticsAndNonLatinScripts() {
        val payload = JSONObject().put(
            "results",
            JSONArray()
                .put(
                    JSONObject()
                        .put("trackName", "Jóga")
                        .put("artistName", "Björk")
                        .put("artworkUrl100", "https://example.com/bjork/100x100bb.jpg")
                )
                .put(
                    JSONObject()
                        .put("trackName", "Группа крови")
                        .put("artistName", "Кино")
                        .put("artworkUrl100", "https://example.com/kino/100x100bb.jpg")
                )
        ).toString()

        val bjork = parseItunesCoverResult(
            jsonText = payload,
            query = SongCoverQuery(title = "Joga", artist = "Bjork")
        )
        assertEquals("https://example.com/bjork/600x600bb.jpg", bjork?.imageUrl)

        val kino = parseItunesCoverResult(
            jsonText = payload,
            query = SongCoverQuery(title = "Группа крови (1988)", artist = "Кино")
        )
        assertEquals("https://example.com/kino/600x600bb.jpg", kino?.imageUrl)
    }

    @Test
    fun parseItunesCoverResult_returnsNullOnMalformedOrEmptyJson() {
        val query = SongCoverQuery(title = "Song", artist = "Artist")
        assertNull(parseItunesCoverResult("", query))
        assertNull(parseItunesCoverResult("{not json", query))
        assertNull(parseItunesCoverResult("""{"resultCount":0,"results":[]}""", query))
    }
}
