package net.tspigot.radio.data.cover

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicBrainzCoverProviderTest {

    @Test
    fun buildMusicBrainzSearchUrl_formatsLuceneQueryAndEscapesQuotes() {
        val url = buildMusicBrainzSearchUrl(
            SongCoverQuery(
                title = "Instant Crush (2013 France)",
                artist = "Daft Punk"
            ),
            limit = 5
        )!!

        assertEquals("https", url.scheme)
        assertEquals("musicbrainz.org", url.host)
        assertEquals("/ws/2/recording/", url.encodedPath)
        assertEquals("recording:\"Instant Crush\" AND artist:\"Daft Punk\"", url.queryParameter("query"))
        assertEquals("json", url.queryParameter("fmt"))
        assertEquals("5", url.queryParameter("limit"))

        val quoted = buildMusicBrainzSearchUrl(
            SongCoverQuery(
                title = "Rock \"N\" Roll \\ Live",
                artist = "The \"Band\""
            )
        )!!
        assertEquals(
            "recording:\"Rock \\\"N\\\" Roll \\\\ Live\" AND artist:\"The \\\"Band\\\"\"",
            quoted.queryParameter("query")
        )
    }

    @Test
    fun buildMusicBrainzSearchUrl_handlesTitleOnlyAndBlankTitle() {
        val titleOnly = buildMusicBrainzSearchUrl(SongCoverQuery(title = "Instant Crush", artist = "  "))!!
        assertEquals("recording:\"Instant Crush\"", titleOnly.queryParameter("query"))

        assertNull(buildMusicBrainzSearchUrl(SongCoverQuery(title = "   ", artist = "Daft Punk")))
    }

    @Test
    fun parseMusicBrainzCoverResult_prefersOfficialAlbumAndBuildsCaaFallbacks() {
        val bootlegId = "11111111-1111-1111-1111-111111111111"
        val officialId = "22222222-2222-2222-2222-222222222222"
        val officialRgId = "33333333-3333-3333-3333-333333333333"

        val payload = JSONObject().put(
            "recordings",
            JSONArray().put(
                JSONObject()
                    .put("id", "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa")
                    .put("score", 100)
                    .put("title", "Instant Crush")
                    .put(
                        "artist-credit",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("name", "Daft Punk")
                                    .put("joinphrase", " feat. ")
                                    .put("artist", JSONObject().put("name", "Daft Punk"))
                            )
                            .put(
                                JSONObject()
                                    .put("name", "Julian Casablancas")
                                    .put("artist", JSONObject().put("name", "Julian Casablancas"))
                            )
                    )
                    .put(
                        "releases",
                        JSONArray()
                            .put(
                                JSONObject()
                                    .put("id", bootlegId)
                                    .put("title", "Live Bootleg")
                                    .put("status", "Bootleg")
                            )
                            .put(
                                JSONObject()
                                    .put("id", officialId)
                                    .put("title", "Random Access Memories")
                                    .put("status", "Official")
                                    .put(
                                        "release-group",
                                        JSONObject()
                                            .put("id", officialRgId)
                                            .put("primary-type", "Album")
                                    )
                            )
                    )
            )
        ).toString()

        val result = parseMusicBrainzCoverResult(
            jsonText = payload,
            query = SongCoverQuery(title = "Instant Crush", artist = "Daft Punk")
        )!!

        assertEquals("musicbrainz", result.source)
        assertEquals("https://coverartarchive.org/release/$officialId/front-500", result.imageUrl)
        assertEquals(
            listOf(
                "https://coverartarchive.org/release/$bootlegId/front-500",
                "https://coverartarchive.org/release-group/$officialRgId/front-500",
                "https://coverartarchive.org/release/$officialId/front"
            ),
            result.fallbackImageUrls
        )
    }

    @Test
    fun parseMusicBrainzCoverResult_rejectsUnrelatedRecordingsAndInvalidMbids() {
        val payload = JSONObject().put(
            "recordings",
            JSONArray()
                .put(
                    JSONObject()
                        .put("score", 95)
                        .put("title", "Completely Different Song")
                        .put(
                            "artist-credit",
                            JSONArray().put(JSONObject().put("name", "Other Artist"))
                        )
                        .put(
                            "releases",
                            JSONArray().put(JSONObject().put("id", "44444444-4444-4444-4444-444444444444"))
                        )
                )
                .put(
                    JSONObject()
                        .put("score", 100)
                        .put("title", "Instant Crush")
                        .put(
                            "artist-credit",
                            JSONArray().put(JSONObject().put("name", "Daft Punk"))
                        )
                        .put(
                            "releases",
                            JSONArray().put(JSONObject().put("id", "../not-a-valid-uuid"))
                        )
                )
        ).toString()

        assertNull(
            parseMusicBrainzCoverResult(
                jsonText = payload,
                query = SongCoverQuery(title = "Instant Crush", artist = "Daft Punk")
            )
        )
    }

    @Test
    fun awaitRateLimit_waitsWhenRequestsAreCloserThanMinInterval() = runBlocking {
        var fakeClockMs = 1_000L
        val sleeps = mutableListOf<Long>()

        val provider = MusicBrainzCoverProvider(
            minRequestIntervalMs = 1_100L,
            nowMillis = { fakeClockMs },
            sleepMillis = { waitMs ->
                sleeps += waitMs
                fakeClockMs += waitMs
            }
        )

        provider.awaitRateLimit()
        assertTrue(sleeps.isEmpty())

        // 300ms later -> should wait 800ms to satisfy 1100ms interval.
        fakeClockMs += 300L
        provider.awaitRateLimit()
        assertEquals(listOf(800L), sleeps)

        // 2000ms later -> no wait needed.
        fakeClockMs += 2_000L
        provider.awaitRateLimit()
        assertEquals(listOf(800L), sleeps)
    }

    @Test
    fun defaultProviders_registersItunesMusicBrainzAndDeezer() {
        assertEquals(
            listOf("itunes", "musicbrainz", "deezer"),
            SongCoverRepository.defaultProviders.map { it.id }
        )
    }
}
