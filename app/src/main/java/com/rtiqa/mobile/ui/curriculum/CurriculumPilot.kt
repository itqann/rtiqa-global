package com.rtiqa.mobile.ui.curriculum

import android.content.res.AssetManager
import com.rtiqa.feature.lessons.LessonCheckpointQuestion
import com.rtiqa.feature.lessons.LessonConceptStep
import org.json.JSONObject

internal const val BODY_PILOT_ASSET = "curriculum/body_pilot.json"
internal const val BODY_PILOT_ID = "YE-AD-G01-SCI-P01-2017-U01-L01"
internal const val PHYSICS_PILOT_ID = "PHYSICS-OHM-LAW-PILOT"
internal const val PHYSICS_PILOT_ASSET = "curriculum/ohms_law.json"
private const val MAX_ASSET_BYTES = 32_768
private val previewAssets = linkedMapOf(BODY_PILOT_ID to BODY_PILOT_ASSET, PHYSICS_PILOT_ID to PHYSICS_PILOT_ASSET)

internal data class PilotNarration(val ar: String, val en: String) {
    fun text(arabic: Boolean) = if (arabic) ar else en
}

internal data class PilotRegion(val id: String, val label: PilotNarration, val description: PilotNarration) {
    fun label(arabic: Boolean) = label.text(arabic)
    fun description(arabic: Boolean) = description.text(arabic)
}

/** Data-selected, native, bounded renderers. No scripts, WebViews, remote paths or evaluated formulae. */
internal sealed interface PilotBlock {
    val id: String
    data class Explanation(override val id: String, val step: LessonConceptStep, val voice: PilotNarration) : PilotBlock
    data class Explore(override val id: String, val step: LessonConceptStep, val voice: PilotNarration,
        val regions: List<PilotRegion>, val alt: PilotNarration) : PilotBlock
    data class Formula(override val id: String, val step: LessonConceptStep, val formula: String, val voice: PilotNarration) : PilotBlock
    data class Simulation(override val id: String, val trial: OhmsLawTrial, val alt: PilotNarration) : PilotBlock
    data class Prediction(override val id: String, val prompt: PilotNarration,
        val choicesAr: List<String>, val choicesEn: List<String>) : PilotBlock
    data class Quiz(override val id: String, val question: LessonCheckpointQuestion) : PilotBlock
}

internal data class CurriculumPilot(
    val id: String,
    val title: PilotNarration,
    val subtitle: PilotNarration,
    val takeawaysAr: List<String>,
    val takeawaysEn: List<String>,
    val blocks: List<PilotBlock>
) {
    fun title(arabic: Boolean) = title.text(arabic)
    fun takeaways(arabic: Boolean) = if (arabic) takeawaysAr else takeawaysEn
    val quizCount get() = blocks.count { it is PilotBlock.Quiz }
}

internal fun loadCurriculumPilots(assets: AssetManager): List<CurriculumPilot> =
    previewAssets.keys.mapNotNull { loadCurriculumPilot(assets, it) }

/** Only named, committed debug assets are accepted, never a caller-supplied file path. */
internal fun loadCurriculumPilot(assets: AssetManager, id: String = BODY_PILOT_ID): CurriculumPilot? = runCatching {
    assets.open(checkNotNull(previewAssets[id])).use { stream ->
        val buffer = ByteArray(4096)
        val output = java.io.ByteArrayOutputStream()
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            check(output.size() + count <= MAX_ASSET_BYTES)
            output.write(buffer, 0, count)
        }
        parseCurriculumPilot(output.toByteArray().toString(Charsets.UTF_8), id)
    }
}.getOrNull()

private fun JSONObject.fields(required: Set<String>, optional: Set<String> = emptySet()) {
    val keys = keys().asSequence().toSet()
    check(keys.containsAll(required) && keys.all { it in required || it in optional })
}

private val unsafeText = Regex("<|>|javascript:|data:|https?://", RegexOption.IGNORE_CASE)
private fun plain(value: Any): String = (value as? String ?: error("Invalid text")).also {
    check(it.isNotBlank() && it.length <= 3000 && it.none { c -> c.code < 32 } && !unsafeText.containsMatchIn(it))
}
private fun JSONObject.text(key: String) = plain(get(key))
private fun JSONObject.integer(key: String): Int = get(key) as? Int ?: error("Invalid integer")
private fun JSONObject.pair(prefix: String) = PilotNarration(text("${prefix}_ar"), text("${prefix}_en"))
private fun JSONObject.strings(key: String, min: Int = 2, max: Int = 6): List<String> =
    getJSONArray(key).let { array ->
        check(array.length() in min..max)
        (0 until array.length()).map { plain(array.get(it)) }.also { check(it.distinct().size == it.size) }
    }
private fun JSONObject.step() = LessonConceptStep(text("title_ar"), text("title_en"), text("body_ar"), text("body_en"))
private val textFields = setOf("title_ar", "title_en", "body_ar", "body_en")
private val narrationFields = setOf("narration_ar", "narration_en")
private val altFields = setOf("alt_text_ar", "alt_text_en")
private val choiceFields = setOf("question_ar", "question_en", "options_ar", "options_en")
private val quizFields = setOf("correct_index", "hint_ar", "hint_en", "explanation_ar", "explanation_en")

internal fun parseCurriculumPilot(raw: String, expectedId: String = BODY_PILOT_ID): CurriculumPilot? = runCatching {
    check(raw.toByteArray(Charsets.UTF_8).size <= MAX_ASSET_BYTES)
    val root = JSONObject(raw)
    root.fields(setOf("schema_version", "mode", "lesson_id", "title_ar", "title_en",
        "subtitle_ar", "subtitle_en", "source_note", "takeaways_ar", "takeaways_en", "blocks"))
    check(root.integer("schema_version") == 2 && root.text("mode") == "DRAFT_ONLY")
    check(expectedId.matches(Regex("[A-Za-z0-9_-]{1,100}")) && root.text("lesson_id") == expectedId)
    root.text("source_note")
    val takeawaysAr = root.strings("takeaways_ar", 1, 10)
    val takeawaysEn = root.strings("takeaways_en", 1, 10)
    check(takeawaysAr.size == takeawaysEn.size)
    val array = root.getJSONArray("blocks")
    check(array.length() in 1..30)
    val seenIds = mutableSetOf<String>()
    val blocks = (0 until array.length()).map { i ->
        val b = array.getJSONObject(i)
        b.fields(setOf("id", "block_type", "sort_order", "payload_json", "accessibility_json"))
        val id = b.text("id")
        check(id != "finished" && id.matches(Regex("[a-z0-9-]{1,60}")) && seenIds.add(id) && b.integer("sort_order") == i + 1)
        val p = b.getJSONObject("payload_json")
        val a = b.getJSONObject("accessibility_json")
        when (b.text("block_type")) {
            "explanation", "explore", "formula" -> {
                val kind = b.text("block_type")
                val extraFields = when (kind) {
                    "explore" -> setOf("widget", "regions")
                    "formula" -> setOf("formula")
                    else -> emptySet()
                }
                p.fields(textFields + extraFields, narrationFields)
                check(p.has("narration_ar") == p.has("narration_en"))
                val step = p.step()
                val voice = if (p.has("narration_ar")) p.pair("narration") else p.pair("body")
                when (kind) {
                    "explore" -> {
                        check(p.text("widget") == "body_regions")
                        a.fields(altFields)
                        val regions = p.getJSONArray("regions")
                        check(regions.length() == 3)
                        val list = (0..2).map { index ->
                            val r = regions.getJSONObject(index)
                            r.fields(setOf("region_id", "label_ar", "label_en", "description_ar", "description_en"))
                            check(r.text("region_id") == listOf("head", "torso", "limbs")[index])
                            PilotRegion(r.text("region_id"), r.pair("label"), r.pair("description"))
                        }
                        PilotBlock.Explore(id, step, voice, list, a.pair("alt_text"))
                    }
                    "formula" -> {
                        a.fields(setOf("spoken_ar", "spoken_en"))
                        PilotBlock.Formula(id, step, p.text("formula"), a.pair("spoken"))
                    }
                    else -> {
                        a.fields(emptySet())
                        PilotBlock.Explanation(id, step, voice)
                    }
                }
            }
            "simulation" -> {
                a.fields(altFields)
                p.fields(setOf("widget"))
                val trial = when (p.text("widget")) {
                    "ohms_voltage" -> OhmsLawTrial.VOLTAGE
                    "ohms_resistance" -> OhmsLawTrial.RESISTANCE
                    else -> error("Unsupported widget")
                }
                PilotBlock.Simulation(id, trial, a.pair("alt_text"))
            }
            "quiz", "prediction" -> {
                a.fields(emptySet())
                val isQuiz = b.text("block_type") == "quiz"
                p.fields(choiceFields + if (isQuiz) quizFields else emptySet())
                val ar = p.strings("options_ar")
                val en = p.strings("options_en")
                check(ar.size == en.size)
                val question = p.pair("question")
                if (isQuiz) {
                    val correct = p.integer("correct_index")
                    check(correct in ar.indices)
                    val hint = p.pair("hint")
                    val explanation = p.pair("explanation")
                    PilotBlock.Quiz(id, LessonCheckpointQuestion(question.ar, question.en, ar, en, correct,
                        hint.ar, hint.en, explanation.ar, explanation.en))
                } else PilotBlock.Prediction(id, question, ar, en)
            }
            else -> error("Unsupported block type")
        }
    }
    check(blocks.any { it is PilotBlock.Quiz })
    CurriculumPilot(expectedId, root.pair("title"), root.pair("subtitle"), takeawaysAr, takeawaysEn, blocks)
}.getOrNull()

/** The sequence and mastery gates depend solely on the current block, not on a subject or index. */
internal data class PilotProgress(
    val stage: Int = 0,
    val visitedMask: Int = 0,
    val focusedRegion: Int = -1,
    val choice: Int = -1,
    val firstTryCorrect: Int = 0,
    val attempts: Int = 0
) {
    val visitedCount: Int get() = Integer.bitCount(visitedMask and 7)
    fun finished(lesson: CurriculumPilot) = stage == lesson.blocks.size
    fun visit(index: Int, lesson: CurriculumPilot): PilotProgress =
        if (lesson.blocks.getOrNull(stage) is PilotBlock.Explore && index in 0..2)
            copy(visitedMask = visitedMask or (1 shl index), focusedRegion = index) else this

    fun choose(index: Int, lesson: CurriculumPilot): PilotProgress {
        val block = lesson.blocks.getOrNull(stage)
        return when (block) {
            is PilotBlock.Quiz -> if (index in block.question.optionsAr.indices && !canAdvance(lesson))
                copy(choice = index, attempts = (attempts + 1).coerceAtMost(10_000),
                    firstTryCorrect = firstTryCorrect + if (attempts == 0 && index == block.question.correctIndex) 1 else 0)
                else this
            is PilotBlock.Prediction -> if (index in block.choicesAr.indices) copy(choice = index) else this
            else -> this
        }
    }
    fun canAdvance(lesson: CurriculumPilot): Boolean = when (val block = lesson.blocks.getOrNull(stage)) {
        is PilotBlock.Explore -> visitedCount == block.regions.size
        is PilotBlock.Quiz -> choice == block.question.correctIndex
        is PilotBlock.Prediction -> choice in block.choicesAr.indices
        is PilotBlock.Explanation, is PilotBlock.Formula -> true
        else -> false
    }
    fun advance(lesson: CurriculumPilot): PilotProgress = if (canAdvance(lesson)) next() else this
    fun recordSimulation(lesson: CurriculumPilot, setting: Int): PilotProgress {
        val block = lesson.blocks.getOrNull(stage) as? PilotBlock.Simulation ?: return this
        return if (setting == block.trial.target) next() else this
    }
    private fun next() = copy(stage = stage + 1, visitedMask = 0, focusedRegion = -1, choice = -1, attempts = 0)

    // Stable block IDs, with only bounded native interaction state; no answers or code from a server.
    fun encode(lesson: CurriculumPilot): String = listOf(lesson.blocks.getOrNull(stage)?.id ?: "finished",
        visitedMask, focusedRegion, choice, firstTryCorrect, attempts).joinToString("|")

    companion object {
        fun decode(value: String, lesson: CurriculumPilot): PilotProgress {
            val parts = value.split('|')
            if (parts.size != 6) return PilotProgress()
            val stage = if (parts[0] == "finished") lesson.blocks.size else lesson.blocks.indexOfFirst { it.id == parts[0] }
            if (stage !in 0..lesson.blocks.size) return PilotProgress()
            val mask = parts[1].toIntOrNull() ?: return PilotProgress()
            val focus = parts[2].toIntOrNull() ?: return PilotProgress()
            val choice = parts[3].toIntOrNull() ?: return PilotProgress()
            val score = parts[4].toIntOrNull() ?: return PilotProgress()
            val attempts = parts[5].toIntOrNull() ?: return PilotProgress()
            val block = lesson.blocks.getOrNull(stage)
            val completeQuizzes = lesson.blocks.take(stage).count { it is PilotBlock.Quiz }
            val firstTry = block is PilotBlock.Quiz && choice == block.question.correctIndex && attempts == 1
            if (score !in 0..(completeQuizzes + if (firstTry) 1 else 0)) return PilotProgress()
            if (block is PilotBlock.Explore) {
                if (mask !in 0..7 || focus !in -1..2 || (focus == -1 && mask != 0) ||
                    (focus >= 0 && (mask and (1 shl focus)) == 0)) return PilotProgress()
            } else if (mask != 0 || focus != -1) return PilotProgress()
            val validChoice = when (block) {
                is PilotBlock.Quiz -> choice in -1..block.question.optionsAr.lastIndex &&
                    attempts in 0..10_000 && ((choice == -1) == (attempts == 0))
                is PilotBlock.Prediction -> choice in -1..block.choicesAr.lastIndex && attempts == 0
                else -> choice == -1 && attempts == 0
            }
            if (!validChoice) return PilotProgress()
            return PilotProgress(stage, mask, focus, choice, score, attempts)
        }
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
