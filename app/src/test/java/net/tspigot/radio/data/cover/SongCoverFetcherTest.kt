package net.tspigot.radio.data.cover

import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SongCoverFetcherTest {

    private class FakeProvider(
        override val id: String,
        private val handler: (SongCoverQuery) -> SongCoverResult?,
    ) : SongCoverProvider {
        override val displayName: String = id
        var calls = 0
        override suspend fun findCover(query: SongCoverQuery): SongCoverResult? {
            calls++
            return handler(query)
        }
    }

    @Test
    fun getCover_fallsBackAcrossProvidersWhenEarlierReturnsNullOrThrows() = runBlocking {
        val failingProvider = FakeProvider("failing") { throw IOException("timeout") }
        val emptyProvider = FakeProvider("empty") { null }
        val workingProvider = FakeProvider("backup") {
            SongCoverResult(imageUrl = "https://backup.example/cover.jpg", source = "backup")
        }

        val fetcher = SongCoverFetcher(
            providers = listOf(failingProvider, emptyProvider, workingProvider),
            fetchImage = { url, _ -> "image:$url" }
        )

        val result = fetcher.getCover(SongCoverQuery(title = "Song", artist = "Artist"))

        assertEquals("image:https://backup.example/cover.jpg", result)
        assertEquals(1, failingProvider.calls)
        assertEquals(1, emptyProvider.calls)
        assertEquals(1, workingProvider.calls)
    }

    @Test
    fun getCover_usesFallbackImageUrlBeforeNextProvider() = runBlocking {
        val primary = FakeProvider("itunes") {
            SongCoverResult(
                imageUrl = "https://cdn.example/600x600bb.jpg",
                source = "itunes",
                fallbackImageUrls = listOf("https://cdn.example/100x100bb.jpg")
            )
        }
        val secondary = FakeProvider("other") {
            SongCoverResult(imageUrl = "https://other.example/cover.jpg", source = "other")
        }

        val attemptedUrls = mutableListOf<String>()
        val fetcher = SongCoverFetcher(
            providers = listOf(primary, secondary),
            fetchImage = { url, _ ->
                attemptedUrls += url
                if (url.endsWith("100x100bb.jpg")) "small-cover" else null
            }
        )

        val result = fetcher.getCover(SongCoverQuery(title = "Song", artist = "Artist"))

        assertEquals("small-cover", result)
        assertEquals(
            listOf("https://cdn.example/600x600bb.jpg", "https://cdn.example/100x100bb.jpg"),
            attemptedUrls
        )
        assertEquals(0, secondary.calls)
    }

    @Test
    fun getCover_fallsBackToNextProviderWhenAllCandidateUrlsFail() = runBlocking {
        val primary = FakeProvider("itunes") {
            SongCoverResult(imageUrl = "https://broken.example/cover.jpg", source = "itunes")
        }
        val secondary = FakeProvider("deezer") {
            SongCoverResult(imageUrl = "https://working.example/cover.jpg", source = "deezer")
        }

        val fetcher = SongCoverFetcher(
            providers = listOf(primary, secondary),
            fetchImage = { url, _ ->
                if (url.contains("working")) "working-cover" else null
            }
        )

        val result = fetcher.getCover(SongCoverQuery(title = "Song", artist = "Artist"))

        assertEquals("working-cover", result)
        assertEquals(1, primary.calls)
        assertEquals(1, secondary.calls)
    }

    @Test
    fun getCover_cachesHitsAndConfirmedMissesButNotTransientErrors() = runBlocking {
        var shouldThrow = true
        var imageCalls = 0

        val provider = FakeProvider("itunes") { query ->
            when {
                query.title == "Transient" && shouldThrow -> throw IOException("offline")
                query.title == "Missing" -> null
                else -> SongCoverResult(imageUrl = "https://cdn.example/${query.title}.jpg", source = "itunes")
            }
        }

        val fetcher = SongCoverFetcher(
            providers = listOf(provider),
            fetchImage = { url, _ ->
                imageCalls++
                "img:$url"
            }
        )

        // Hit is cached (both metadata and image).
        val hitQuery = SongCoverQuery(title = "Hit (1972)", artist = "Artist")
        assertEquals("img:https://cdn.example/Hit (1972).jpg", fetcher.getCover(hitQuery))
        assertEquals("img:https://cdn.example/Hit (1972).jpg", fetcher.getCover(SongCoverQuery("hit", "artist")))
        assertEquals(1, provider.calls)
        assertEquals(1, imageCalls)

        // Confirmed miss is cached.
        val missQuery = SongCoverQuery(title = "Missing", artist = "Artist")
        assertNull(fetcher.getCover(missQuery))
        assertNull(fetcher.getCover(missQuery))
        assertEquals(2, provider.calls)

        // Transient error is NOT cached, so a subsequent call retries and succeeds.
        val transientQuery = SongCoverQuery(title = "Transient", artist = "Artist")
        assertNull(fetcher.getCover(transientQuery))
        assertEquals(3, provider.calls)

        shouldThrow = false
        assertEquals("img:https://cdn.example/Transient.jpg", fetcher.getCover(transientQuery))
        assertEquals(4, provider.calls)
    }

    @Test
    fun songCoverLog_recordsProviderAndDownloadEventsUnderSingleTag() = runBlocking {
        assertEquals("SongCoverApi", SongCoverLog.TAG)

        val messages = mutableListOf<String>()
        val previousLogger = SongCoverLog.logger
        SongCoverLog.logger = object : CoverLogger {
            override fun d(message: String) {
                messages += "D:$message"
            }

            override fun w(message: String, throwable: Throwable?) {
                messages += "W:$message"
            }
        }

        try {
            val provider = FakeProvider("musicbrainz") {
                SongCoverResult(imageUrl = "https://coverartarchive.org/release/x/front-500", source = "musicbrainz")
            }
            val fetcher = SongCoverFetcher(
                providers = listOf(provider),
                fetchImage = { url, _ -> "img:$url" }
            )

            fetcher.getCover(SongCoverQuery(title = "Instant Crush", artist = "Daft Punk"))
        } finally {
            SongCoverLog.logger = previousLogger
        }

        assertEquals(true, messages.any { it.contains("[repo] Trying provider=musicbrainz") })
        assertEquals(true, messages.any { it.contains("[repo] Cover resolved by provider=musicbrainz") })
    }

    @Test
    fun updateProviders_reordersInvalidatesMetadataCacheAndSupportsDisablingAll() = runBlocking {
        val itunes = FakeProvider("itunes") {
            SongCoverResult(imageUrl = "https://itunes.example/cover.jpg", source = "itunes")
        }
        val musicBrainz = FakeProvider("musicbrainz") {
            SongCoverResult(imageUrl = "https://mb.example/cover.jpg", source = "musicbrainz")
        }
        val fetcher = SongCoverFetcher(
            providers = listOf(itunes, musicBrainz),
            fetchImage = { url, _ -> "img:$url" }
        )
        val query = SongCoverQuery(title = "Song", artist = "Artist")

        // Initially uses iTunes first.
        assertEquals("img:https://itunes.example/cover.jpg", fetcher.getCover(query))

        // Reorder so MusicBrainz comes first -> invalidates metadata cache and resolves from MusicBrainz.
        assertEquals(true, fetcher.updateProviders(listOf(musicBrainz, itunes)))
        assertEquals("img:https://mb.example/cover.jpg", fetcher.getCover(query))

        // Same order again -> no-op.
        assertEquals(false, fetcher.updateProviders(listOf(musicBrainz, itunes)))

        // Disabling all providers -> returns null without calling any provider.
        assertEquals(true, fetcher.updateProviders(emptyList()))
        assertNull(fetcher.getCover(query))
        assertEquals(1, itunes.calls)
        assertEquals(1, musicBrainz.calls)
    }

    @Test
    fun coverProviderPreferences_serializeParseReconcileAndMove() {
        val saved = listOf(
            CoverProviderPreference("musicbrainz", enabled = true),
            CoverProviderPreference("removed_api", enabled = false),
            CoverProviderPreference("itunes", enabled = false),
        )
        val roundTripped = parseCoverProviderPreferences(serializeCoverProviderPreferences(saved))
        assertEquals(saved, roundTripped)

        // Reconciling drops removed APIs and appends newly registered APIs as enabled.
        val reconciled = reconcileCoverProviderPreferences(
            saved = roundTripped,
            availableIds = listOf("itunes", "musicbrainz", "deezer")
        )
        assertEquals(
            listOf(
                CoverProviderPreference("musicbrainz", enabled = true),
                CoverProviderPreference("itunes", enabled = false),
                CoverProviderPreference("deezer", enabled = true),
            ),
            reconciled
        )

        // Move item up / down and clamp at bounds.
        val movedUp = moveItemByDelta(reconciled, index = 2, delta = -1)
        assertEquals(listOf("musicbrainz", "deezer", "itunes"), movedUp.map { it.id })
        assertEquals(movedUp, moveItemByDelta(movedUp, index = 0, delta = -1))
        assertEquals(movedUp, moveItemByDelta(movedUp, index = 2, delta = 1))

        // Resetting order restores default order while preserving enabled flags.
        val resetOrder = reorderByDefaultIds(
            items = movedUp,
            defaultOrderIds = listOf("itunes", "musicbrainz", "deezer")
        ) { it.id }
        assertEquals(
            listOf(
                CoverProviderPreference("itunes", enabled = false),
                CoverProviderPreference("musicbrainz", enabled = true),
                CoverProviderPreference("deezer", enabled = true),
            ),
            resetOrder
        )
    }
}
