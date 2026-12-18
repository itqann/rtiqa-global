package com.rtiqa.mobile.ui.games

import com.rtiqa.mobile.data.local.dao.MathRoundDraftDao
import com.rtiqa.mobile.data.local.entity.MathRoundDraftEntity
import org.json.JSONArray
import org.json.JSONObject

/** Room-backed journal. Compare-and-set prevents stale screens overwriting a newer round. */
class MathRoundDraftStore(private val dao: MathRoundDraftDao) {
    suspend fun load(key: MathDraftKey): MathRoundCheckpoint? {
        val row = dao.load(key.owner, key.difficulty.name, key.ageGroup.name) ?: return null
        val json = JSONObject(row.payloadJson)
        require(json.getInt("version") == 1) { "Unsupported math checkpoint" }
        val answers = json.getJSONArray("answers")
        val times = json.getJSONArray("times")
        require(answers.length() <= 10 && times.length() == answers.length())
        return MathRoundCheckpoint(
            sessionId = row.sessionId, seed = json.getInt("seed"),
            mode = MathPlayMode.valueOf(json.getString("mode")),
            answers = List(answers.length()) { answers.getInt(it) },
            times = List(times.length()) { times.getLong(it) },
            index = json.getInt("index"), startedAt = json.getLong("startedAt"), bootCount = json.getInt("bootCount"),
            ended = json.getBoolean("ended"), timeoutElapsed = json.getLong("timeoutElapsed"),
            challengeEligible = json.getBoolean("challengeEligible"), revision = row.revision
        ).validate(key.difficulty)
    }

    suspend fun save(key: MathDraftKey, previous: MathRoundCheckpoint?, next: MathRoundCheckpoint) {
        next.validate(key.difficulty)
        val payload = JSONObject().apply {
            put("version", 1); put("seed", next.seed); put("mode", next.mode.name)
            put("answers", JSONArray().apply { next.answers.forEach { put(it) } })
            put("times", JSONArray().apply { next.times.forEach { put(it) } })
            put("index", next.index); put("startedAt", next.startedAt); put("bootCount", next.bootCount)
            put("ended", next.ended); put("timeoutElapsed", next.timeoutElapsed); put("challengeEligible", next.challengeEligible)
        }.toString()
        if (previous == null) {
            check(next.revision == 0L)
            check(dao.insert(MathRoundDraftEntity(key.owner, key.difficulty.name, key.ageGroup.name,
                next.sessionId, next.revision, payload)) != -1L) { "Math checkpoint already exists" }
        } else {
            check(previous.sessionId == next.sessionId && next.revision == previous.revision + 1)
            check(dao.update(key.owner, key.difficulty.name, key.ageGroup.name, next.sessionId,
                previous.revision, next.revision, payload) == 1) { "Math checkpoint changed" }
        }
    }

    suspend fun remove(key: MathDraftKey, previous: MathRoundCheckpoint) {
        check(dao.delete(key.owner, key.difficulty.name, key.ageGroup.name,
            previous.sessionId, previous.revision) == 1) { "Math checkpoint changed" }
    }
}
