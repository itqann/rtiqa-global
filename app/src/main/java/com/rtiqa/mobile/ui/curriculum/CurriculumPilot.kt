package com.rtiqa.mobile.ui.curriculum

import android.content.res.AssetManager
import com.rtiqa.feature.lessons.LessonInteractivePayload
import com.rtiqa.feature.lessons.LessonPayloadParser
import org.json.JSONObject

internal const val BODY_PILOT_ASSET = "curriculum/body_pilot.json"
internal const val BODY_PILOT_ID = "YE-AD-G01-SCI-P01-2017-U01-L01"
private const val MAX_ASSET_BYTES = 32_768

internal data class PilotRegion(
    val id: String,
    val labelAr: String,
    val labelEn: String,
    val descriptionAr: String,
    val descriptionEn: String
) {
    fun label(arabic: Boolean) = if (arabic) labelAr else labelEn
    fun description(arabic: Boolean) = if (arabic) descriptionAr else descriptionEn
}

internal data class PilotNarration(val ar: String, val en: String) {
    fun text(arabic: Boolean) = if (arabic) ar else en
}

internal data class CurriculumPilot(
    val id: String,
    val titleAr: String,
    val titleEn: String,
    val payload: LessonInteractivePayload,
    val regions: List<PilotRegion>,
    val narration: List<PilotNarration>
) {
    fun title(arabic: Boolean) = if (arabic) titleAr else titleEn
}

/** Only the committed debug asset is accepted. Never load a remote URL or learner input. */
internal fun loadCurriculumPilot(assets: AssetManager): CurriculumPilot? = runCatching {
    assets.open(BODY_PILOT_ASSET).use { stream ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            check(output.size() + count <= MAX_ASSET_BYTES)
            output.write(buffer, 0, count)
        }
        parseCurriculumPilot(output.toByteArray().toString(Charsets.UTF_8))
    }
}.getOrNull()

internal fun parseCurriculumPilot(raw: String): CurriculumPilot? = runCatching {
    check(raw.length <= MAX_ASSET_BYTES)
    val root = JSONObject(raw)
    check(root.getInt("schema_version") == 1 && root.getString("mode") == "DRAFT_ONLY")
    check(root.getString("lesson_id") == BODY_PILOT_ID)
    fun JSONObject.requiredText(key: String): String = (get(key) as? String ?: error("Invalid text")).also {
        check(it.isNotBlank() && it.length <= 3000)
    }
    val payload = checkNotNull(LessonPayloadParser.parse(root.getJSONObject("interactive_payload").toString()))
    check(!payload.summaryAr.isNullOrBlank() && !payload.summaryEn.isNullOrBlank())
    check(payload.steps.size == 4 && payload.checkpoints.size == 2)
    check(payload.steps.all { it.titleAr.isNotBlank() && !it.titleEn.isNullOrBlank() &&
        it.bodyAr.isNotBlank() && !it.bodyEn.isNullOrBlank() })
    check(payload.checkpoints.all {
        it.questionAr.isNotBlank() && !it.questionEn.isNullOrBlank() &&
            it.optionsAr.size == 3 && it.optionsEn.size == 3 && it.correctIndex in 0..2 &&
            it.optionsAr.distinct().size == 3 && it.optionsEn.distinct().size == 3 &&
            !it.hintAr.isNullOrBlank() && !it.hintEn.isNullOrBlank() &&
            !it.explanationAr.isNullOrBlank() && !it.explanationEn.isNullOrBlank()
    })
    val regionArray = root.getJSONArray("regions")
    check(regionArray.length() == 3)
    val regions = (0 until regionArray.length()).map { i ->
        val r = regionArray.getJSONObject(i)
        PilotRegion(r.requiredText("region_id"), r.requiredText("label_ar"), r.requiredText("label_en"),
            r.requiredText("description_ar"), r.requiredText("description_en"))
    }
    check(regions.map { it.id } == listOf("head", "torso", "limbs"))
    val narrator = root.getJSONArray("narration")
    check(narrator.length() == payload.steps.size)
    val narration = (0 until narrator.length()).map {
        val entry = narrator.getJSONObject(it)
        PilotNarration(entry.requiredText("ar"), entry.requiredText("en"))
    }
    CurriculumPilot(BODY_PILOT_ID, root.requiredText("title_ar"), root.requiredText("title_en"), payload, regions, narration)
}.getOrNull()

internal data class PilotProgress(
    val stage: Int = 0,
    val visitedMask: Int = 0,
    val focusedRegion: Int = -1,
    val choice: Int = -1
) {
    val finished: Boolean get() = stage == COMPLETE
    val visitedCount: Int get() = Integer.bitCount(visitedMask and ALL_REGIONS)

    fun visit(index: Int): PilotProgress =
        if (stage == EXPLORE && index in 0..2) copy(visitedMask = visitedMask or (1 shl index), focusedRegion = index)
        else this

    fun choose(index: Int): PilotProgress =
        if (stage in FIRST_QUESTION until COMPLETE && index in 0..2) copy(choice = index)
        else this

    fun canAdvance(lesson: CurriculumPilot): Boolean = when {
        stage == EXPLORE -> (visitedMask and ALL_REGIONS) == ALL_REGIONS
        stage in FIRST_QUESTION until COMPLETE -> choice == lesson.payload.checkpoints[stage - FIRST_QUESTION].correctIndex
        stage in 0 until FIRST_QUESTION -> true
        else -> false
    }

    fun advance(lesson: CurriculumPilot): PilotProgress =
        if (canAdvance(lesson)) copy(stage = stage + 1, focusedRegion = -1, choice = -1) else this

    companion object {
        const val EXPLORE = 1
        const val FIRST_QUESTION = 4
        const val COMPLETE = 6
        const val ALL_REGIONS = 7
    }
}

/** The drawing and hit regions share the same normalized coordinate system. */
internal fun bodyRegionAt(x: Float, y: Float): Int? = when {
    x in 0.37f..0.63f && y in 0.045f..0.29f -> 0
    x in 0.38f..0.62f && y in 0.32f..0.64f -> 1
    ((x in 0.16f..0.38f || x in 0.62f..0.84f) && y in 0.35f..0.65f) ||
        (x in 0.36f..0.64f && y in 0.64f..0.92f) -> 2
    else -> null
}
