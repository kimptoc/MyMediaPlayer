package com.example.mymediaplayer.shared

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.IOException
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// #578: asking Gemini how songs feel, and keeping its answers.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MoodRaterTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val songs = (1..5).map {
        MediaFileInfo(
            uriString = "content://test/$it", displayName = "$it.mp3", sizeBytes = 1L,
            title = "Song $it", artist = "Band", album = "Album", genre = "Other"
        )
    }
    private val sent = mutableListOf<String>()

    @Before
    fun setup() = MoodRatings.resetForTesting()

    @After
    fun tearDown() {
        MoodRatings.setEnabled(app, false)
        MoodRatings.resetForTesting()
        MoodRatings.rater = MoodRater()
    }

    private fun answer(vararg rows: String): String = JSONObject().put(
        "candidates",
        JSONArray().put(
            JSONObject().put(
                "content",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", rows.joinToString(",", "[", "]"))))
            )
        )
    ).toString()

    private fun row(id: Int, energy: Int = 80) = """{"id":$id,"energy":$energy,"positivity":60}"""

    /** Replies in turn with each (status, body); throws once they run out. */
    private fun rater(vararg replies: Pair<Int, String>): MoodRater {
        val left = ArrayDeque(replies.toList())
        val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            sent += Buffer().also { chain.request().body!!.writeTo(it) }.readUtf8()
            val (code, body) = left.removeFirstOrNull() ?: throw IOException("offline")
            if (code == NO_CONNECTION) throw IOException("offline")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()
        return MoodRater(url = "https://gemini.test/", client = client, batchSize = 2, retryDelayMs = 0, offlineRetryDelayMs = 0)
    }

    private fun rateWith(rater: MoodRater): Pair<MoodRater.Outcome, Map<String, MoodScore>> = runBlocking {
        val got = mutableMapOf<String, MoodScore>()
        rater.rate(moodCandidatesOf(songs), "key") { got += it } to got
    }

    @Test
    fun ratesEverySongInBatches() {
        val pair = answer(row(0), row(1))
        val (outcome, scores) = rateWith(rater(200 to pair, 200 to pair, 200 to answer(row(0))))
        assertEquals(MoodRater.Outcome.FINISHED, outcome)
        assertEquals(songs.map(::moodKeyOf).toSet(), scores.keys)
        assertEquals(3, sent.size)
        assertTrue(sent[0].contains("Song 1") && !sent[0].contains("Song 3"))
        // Nothing but names: no file address, and no genre when it isn't known.
        assertFalse(sent[0].contains("content:"))
        assertFalse(sent[0].contains("Other"))
    }

    @Test
    fun keepsScoresInRangeAndDropsSongsItWasntAskedAbout() {
        val batch = moodCandidatesOf(songs).take(2)
        val scores = MoodRater.parseScores(answer(row(0, energy = 140), row(7), row(-1)), batch)
        assertEquals(mapOf(batch[0].key to MoodScore(100, 60)), scores)
    }

    @Test
    fun aRefusedKeyStopsAtOnce() {
        val (outcome, scores) = rateWith(rater(403 to "{}"))
        assertEquals(MoodRater.Outcome.KEY_REFUSED, outcome)
        assertTrue(scores.isEmpty())
        assertEquals(1, sent.size)
    }

    @Test
    fun aFullQuotaOrBadAnswerIsTriedAgainThenGivenUp() {
        val pair = answer(row(0), row(1))
        val (outcome, scores) = rateWith(
            rater(429 to "{}", 200 to pair, 200 to "nonsense", 200 to answer(), 500 to "{}")
        )
        assertEquals(MoodRater.Outcome.BUSY, outcome)
        assertEquals(2, scores.size)
        assertEquals(5, sent.size)
    }

    @Test
    fun losingTheConnectionKeepsWhatWasRated() {
        val (outcome, scores) = rateWith(rater(200 to answer(row(0), row(1))))
        assertEquals(MoodRater.Outcome.OFFLINE, outcome)
        assertEquals(2, scores.size)
    }

    @Test
    fun aShortLossOfConnectionIsTriedAgain() {
        val pair = answer(row(0), row(1))
        val (outcome, scores) = rateWith(
            rater(200 to pair, NO_CONNECTION to "", NO_CONNECTION to "", 200 to pair, 200 to answer(row(0)))
        )
        assertEquals(MoodRater.Outcome.FINISHED, outcome)
        assertEquals(5, scores.size)
    }

    @Test
    fun comingBackToTheAppRatesTheRest() = runBlocking {
        val pair = answer(row(0), row(1))
        MoodRatings.apiKeyOf = { "key" }
        MoodRatings.setEnabled(app, true)
        MoodRatings.rater = rater(200 to pair)
        MoodRatings.rateLibrary(app, songs)
        MoodRatings.joinForTesting()
        assertEquals(MoodRatingStatus.Offline, MoodRatings.status.value)

        sent.clear()
        MoodRatings.rater = rater(200 to pair, 200 to answer(row(0)))
        MoodRatings.carryOn(app, songs)
        MoodRatings.joinForTesting()
        assertEquals(MoodRatingStatus.Done, MoodRatings.status.value)
        assertFalse(sent.any { it.contains("Song 1") })

        sent.clear()
        MoodRatings.carryOn(app, songs + songs[0].copy(title = "New"))
        MoodRatings.joinForTesting()
        assertTrue("finished runs are left alone", sent.isEmpty())
    }

    @Test
    fun comingBackAfterARefusedKeyOrTurningItOffSendsNothing() = runBlocking {
        MoodRatings.apiKeyOf = { "key" }
        MoodRatings.setEnabled(app, true)
        MoodRatings.rater = rater(403 to "{}")
        MoodRatings.rateLibrary(app, songs)
        MoodRatings.joinForTesting()
        assertEquals(MoodRatingStatus.KeyRefused, MoodRatings.status.value)
        sent.clear()
        MoodRatings.carryOn(app, songs)
        MoodRatings.joinForTesting()

        MoodRatings.setEnabled(app, false)
        MoodRatings.carryOn(app, songs)
        MoodRatings.joinForTesting()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun nothingIsSentUntilTurnedOn() = runBlocking {
        MoodRatings.rater = rater(200 to answer(row(0)))
        MoodRatings.apiKeyOf = { "key" }
        assertFalse(MoodRatings.isEnabled(app))
        MoodRatings.rateLibrary(app, songs)
        MoodRatings.joinForTesting()
        assertTrue(sent.isEmpty())
    }

    @Test
    fun withoutAKeyNothingIsSent() = runBlocking {
        MoodRatings.rater = rater(200 to answer(row(0)))
        MoodRatings.apiKeyOf = { null }
        MoodRatings.setEnabled(app, true)
        MoodRatings.rateLibrary(app, songs)
        MoodRatings.joinForTesting()
        assertTrue(sent.isEmpty())
        assertEquals(MoodRatingStatus.NoKey, MoodRatings.status.value)
    }

    @Test
    fun scoresOutliveTheProcessAndOnlyUnratedSongsAreSentAgain() = runBlocking {
        val pair = answer(row(0), row(1))
        MoodRatings.apiKeyOf = { "key" }
        MoodRatings.setEnabled(app, true)
        MoodRatings.rater = rater(200 to pair)
        MoodRatings.rateLibrary(app, songs)
        MoodRatings.joinForTesting()
        assertEquals(MoodRatingStatus.Offline, MoodRatings.status.value)

        MoodRatings.resetForTesting()
        sent.clear()
        MoodRatings.rater = rater(200 to pair, 200 to answer(row(0)))
        MoodRatings.rateLibrary(app, songs)
        MoodRatings.joinForTesting()
        assertEquals(MoodRatingStatus.Done, MoodRatings.status.value)
        assertEquals(5, MoodRatings.scores.value.size)
        assertEquals(2, sent.size)
        assertFalse(sent.any { it.contains("Song 1") })
    }

    @Test
    fun aLibraryArrivingDuringARunIsRatedAfterIt() = runBlocking {
        val pair = answer(row(0), row(1))
        MoodRatings.setEnabled(app, true)
        MoodRatings.rater = rater(200 to pair, 200 to pair, 200 to answer(row(0)))
        val gate = java.util.concurrent.CountDownLatch(1)
        MoodRatings.apiKeyOf = { gate.await(); "key" }
        MoodRatings.rateLibrary(app, songs.take(2))
        MoodRatings.rateLibrary(app, songs)
        gate.countDown()
        MoodRatings.joinForTesting()
        assertEquals(5, MoodRatings.scores.value.size)
        assertEquals(MoodRatingStatus.Done, MoodRatings.status.value)
    }

    @Test
    fun songsGeminiLeavesOutAreNotCountedAsRated() = runBlocking {
        MoodRatings.apiKeyOf = { "key" }
        MoodRatings.setEnabled(app, true)
        MoodRatings.rater = rater(200 to answer(row(0)), 200 to answer(row(0), row(1)), 200 to answer(row(0)))
        MoodRatings.rateLibrary(app, songs)
        MoodRatings.joinForTesting()
        assertEquals(MoodRatingStatus.Partial(4, 5), MoodRatings.status.value)
    }

    @Test
    fun aKeyCorrectedDuringARefusedRunIsUsed() = runBlocking {
        MoodRatings.setEnabled(app, true)
        MoodRatings.rater = rater(403 to "{}", 200 to answer(row(0), row(1)))
        val gate = java.util.concurrent.CountDownLatch(1)
        MoodRatings.apiKeyOf = { gate.await(); "key" }
        MoodRatings.rateLibrary(app, songs.take(2))
        MoodRatings.rateLibrary(app, songs.take(2))
        gate.countDown()
        MoodRatings.joinForTesting()
        assertEquals(MoodRatingStatus.Done, MoodRatings.status.value)
        assertEquals(2, sent.size)
    }

    private companion object {
        /** Stands for a request that never gets through. */
        const val NO_CONNECTION = 0
    }
}
