package com.example.mymediaplayer.shared

import android.util.Log
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Asks Gemini how songs feel, from their names alone: no audio is sent (#578). Songs go in
 * batches, and each batch's scores are handed over as they arrive, so stopping early loses little.
 */
internal class MoodRater(
    private val url: String = TtsModels.GEMINI_TEXT_URL,
    private val client: OkHttpClient = defaultClient,
    private val batchSize: Int = BATCH_SIZE,
    private val retryDelayMs: Long = RETRY_DELAY_MS,
    private val offlineRetryDelayMs: Long = OFFLINE_RETRY_DELAY_MS
) {
    enum class Outcome {
        /** Every batch was tried. */
        FINISHED,
        /** Gemini turned the key down. */
        KEY_REFUSED,
        /** The quota is used up, or Gemini kept failing. */
        BUSY,
        OFFLINE
    }

    private sealed interface Reply {
        data class Scores(val byKey: Map<String, MoodScore>) : Reply
        data object Refused : Reply
        data object Failed : Reply
    }

    /** Rates [songs], calling [onScores] after each batch. */
    suspend fun rate(
        songs: List<MoodCandidate>,
        apiKey: String,
        onScores: suspend (Map<String, MoodScore>) -> Unit
    ): Outcome {
        for (batch in songs.chunked(batchSize)) {
            var attempt = 1
            var offlineAttempt = 1
            while (true) {
                val reply = try {
                    ask(batch, apiKey)
                } catch (e: IOException) {
                    Log.w(TAG, "Could not reach Gemini: ${e.javaClass.simpleName}")
                    if (offlineAttempt == MAX_ATTEMPTS) return Outcome.OFFLINE
                    offlineAttempt++
                    delay(offlineRetryDelayMs)
                    continue
                }
                when (reply) {
                    is Reply.Scores -> onScores(reply.byKey)
                    Reply.Refused -> return Outcome.KEY_REFUSED
                    Reply.Failed -> {
                        if (attempt == MAX_ATTEMPTS) return Outcome.BUSY
                        attempt++
                        delay(retryDelayMs)
                        continue
                    }
                }
                break
            }
        }
        return Outcome.FINISHED
    }

    private suspend fun ask(batch: List<MoodCandidate>, apiKey: String): Reply {
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", apiKey)
            .post(requestBody(batch).toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        var status = 200
        val text = client.newCall(request).awaitStringOrNull { status = it.code }
        if (status != 200) Log.w(TAG, "Gemini mood rating HTTP $status")
        // Gemini answers 400 for a key it doesn't know. A request it can't read is a 400 too, and
        // trying that again wouldn't help either.
        if (status == 400 || status == 401 || status == 403) return Reply.Refused
        if (text == null) return Reply.Failed
        return try {
            Reply.Scores(parseScores(text, batch))
        } catch (e: JSONException) {
            Log.w(TAG, "Gemini mood rating gave an unreadable answer")
            Reply.Failed
        }
    }

    companion object {
        private const val TAG = "MoodRater"
        private const val BATCH_SIZE = 25
        private const val MAX_ATTEMPTS = 3
        // The free quota is counted by the minute.
        private const val RETRY_DELAY_MS = 60_000L
        // Long enough to change network. A locked phone stays cut off for longer: see carryOn.
        private const val OFFLINE_RETRY_DELAY_MS = 10_000L

        private val defaultClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                // A batch is one long answer, sent only once it's complete.
                .readTimeout(90, TimeUnit.SECONDS)
                .build()
        }

        private const val PROMPT =
            "Rate how each recording feels to a listener. energy: 0 = very calm, 100 = very intense. " +
                "positivity: 0 = very sad or dark, 100 = very happy. Judge the actual sound of this " +
                "artist's recording, not the words in its title. If you don't know the recording, give " +
                "your best guess from the artist and genre. Return one entry per song, keeping its id.\n\n"

        internal fun requestBody(batch: List<MoodCandidate>): String {
            val songs = batch.mapIndexed { id, song ->
                JSONObject().apply {
                    put("id", id)
                    put("title", song.file.cleanTitle)
                    song.file.artist?.takeIf { it.isNotBlank() }?.let { put("artist", it) }
                    song.file.album?.takeIf { it.isNotBlank() }?.let { put("album", it) }
                    song.file.genre?.takeIf { it.isNotBlank() && it != "Other" }?.let { put("genre", it) }
                }.toString()
            }
            val number = JSONObject().put("type", "INTEGER")
            val schema = JSONObject()
                .put("type", "ARRAY")
                .put(
                    "items",
                    JSONObject()
                        .put("type", "OBJECT")
                        .put(
                            "properties",
                            JSONObject().put("id", number).put("energy", number).put("positivity", number)
                        )
                        .put("required", JSONArray(listOf("id", "energy", "positivity")))
                )
            return JSONObject()
                .put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put(
                            "parts",
                            JSONArray().put(JSONObject().put("text", PROMPT + songs.joinToString("\n")))
                        )
                    )
                )
                .put(
                    "generationConfig",
                    JSONObject().put("responseMimeType", "application/json").put("responseSchema", schema)
                )
                .toString()
        }

        /** The scores in Gemini's answer. Entries for songs that weren't asked about are dropped. */
        @Throws(JSONException::class)
        internal fun parseScores(response: String, batch: List<MoodCandidate>): Map<String, MoodScore> {
            val parts = JSONObject(response).getJSONArray("candidates")
                .getJSONObject(0).getJSONObject("content").getJSONArray("parts")
            val text = (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
            val rows = JSONArray(text)
            val scores = LinkedHashMap<String, MoodScore>()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val song = batch.getOrNull(row.getInt("id")) ?: continue
                scores[song.key] = MoodScore(
                    energy = row.getInt("energy").coerceIn(0, 100),
                    positivity = row.getInt("positivity").coerceIn(0, 100)
                )
            }
            if (scores.isEmpty()) throw JSONException("No songs rated")
            return scores
        }
    }
}
