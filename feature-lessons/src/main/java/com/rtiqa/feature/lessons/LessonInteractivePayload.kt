package com.rtiqa.feature.lessons

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * Structured interactive payload parsed safely from Lesson.interactivePayloadJson.
 * Supports step-by-step concept explanations, key takeaways, an interactive parameter
 * simulation rendered on Compose Canvas, and lesson-specific checkpoint questions.
 */
data class LessonInteractivePayload(
    val summaryAr: String? = null,
    val summaryEn: String? = null,
    val steps: List<LessonConceptStep> = emptyList(),
    val takeawaysAr: List<String> = emptyList(),
    val takeawaysEn: List<String> = emptyList(),
    val simulation: LessonSimulationConfig? = null,
    val checkpoints: List<LessonCheckpointQuestion> = emptyList()
) {
    fun localizedSummary(isArabic: Boolean): String? =
        if (isArabic) summaryAr?.takeIf { it.isNotBlank() } ?: summaryEn
        else summaryEn?.takeIf { it.isNotBlank() } ?: summaryAr

    fun localizedTakeaways(isArabic: Boolean): List<String> =
        if (isArabic) takeawaysAr.ifEmpty { takeawaysEn }
        else takeawaysEn.ifEmpty { takeawaysAr }

    val hasInteractiveContent: Boolean
        get() = !summaryAr.isNullOrBlank() ||
            !summaryEn.isNullOrBlank() ||
            steps.isNotEmpty() ||
            takeawaysAr.isNotEmpty() ||
            takeawaysEn.isNotEmpty() ||
            simulation != null ||
            checkpoints.isNotEmpty()
}

data class LessonConceptStep(
    val titleAr: String,
    val titleEn: String? = null,
    val bodyAr: String,
    val bodyEn: String? = null
) {
    fun localizedTitle(isArabic: Boolean): String =
        if (isArabic) titleAr.ifBlank { titleEn.orEmpty() }
        else titleEn?.takeIf { it.isNotBlank() } ?: titleAr

    fun localizedBody(isArabic: Boolean): String =
        if (isArabic) bodyAr.ifBlank { bodyEn.orEmpty() }
        else bodyEn?.takeIf { it.isNotBlank() } ?: bodyAr
}

data class LessonCheckpointQuestion(
    val questionAr: String,
    val questionEn: String? = null,
    val optionsAr: List<String>,
    val optionsEn: List<String> = emptyList(),
    val correctIndex: Int,
    val hintAr: String? = null,
    val hintEn: String? = null,
    val explanationAr: String? = null,
    val explanationEn: String? = null
) {
    fun localizedQuestion(isArabic: Boolean): String =
        if (isArabic) questionAr.ifBlank { questionEn.orEmpty() }
        else questionEn?.takeIf { it.isNotBlank() } ?: questionAr

    fun localizedOptions(isArabic: Boolean): List<String> =
        if (isArabic) optionsAr.ifEmpty { optionsEn }
        else optionsEn.ifEmpty { optionsAr }

    fun localizedHint(isArabic: Boolean): String? =
        if (isArabic) hintAr?.takeIf { it.isNotBlank() } ?: hintEn
        else hintEn?.takeIf { it.isNotBlank() } ?: hintAr

    fun localizedExplanation(isArabic: Boolean): String? =
        if (isArabic) explanationAr?.takeIf { it.isNotBlank() } ?: explanationEn
        else explanationEn?.takeIf { it.isNotBlank() } ?: explanationAr
}

/**
 * Interactive mathematical/scientific mini-simulation configuration.
 * Supported formula keys: "linear" (a*x + b), "quadratic" (a*x^2 + b), "wave" (a*sin(b*x)).
 */
data class LessonSimulationConfig(
    val type: String = "linear",
    val titleAr: String,
    val titleEn: String? = null,
    val paramALabelAr: String = "المعامل أ",
    val paramALabelEn: String = "Factor A",
    val paramBLabelAr: String = "المعامل ب",
    val paramBLabelEn: String = "Offset B",
    val paramAMin: Float = -5f,
    val paramAMax: Float = 5f,
    val paramAInitial: Float = 1f,
    val paramBMin: Float = -5f,
    val paramBMax: Float = 5f,
    val paramBInitial: Float = 0f
) {
    fun localizedTitle(isArabic: Boolean): String =
        if (isArabic) titleAr.ifBlank { titleEn.orEmpty() }
        else titleEn?.takeIf { it.isNotBlank() } ?: titleAr

    fun localizedParamALabel(isArabic: Boolean): String =
        if (isArabic) paramALabelAr else paramALabelEn

    fun localizedParamBLabel(isArabic: Boolean): String =
        if (isArabic) paramBLabelAr else paramBLabelEn
}

object LessonPayloadParser {
    /**
     * Parses untrusted JSON safely; returns null when empty or malformed so the UI falls back
     * cleanly to plain lesson content without crashing or displaying fabricated questions.
     */
    fun parse(rawJson: String?): LessonInteractivePayload? {
        if (rawJson.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(rawJson)
            val summaryAr = root.optStringNonBlank("summary_ar") ?: root.optStringNonBlank("summary")
            val summaryEn = root.optStringNonBlank("summary_en")

            val steps = parseSteps(root.optJSONArray("steps"))
            val takeawaysAr = parseStringList(root.optJSONArray("takeaways_ar") ?: root.optJSONArray("takeaways"))
            val takeawaysEn = parseStringList(root.optJSONArray("takeaways_en"))
            val simulation = root.optJSONObject("simulation")?.let(::parseSimulation)
            val checkpoints = parseCheckpoints(root.optJSONArray("checkpoints"))

            val payload = LessonInteractivePayload(
                summaryAr = summaryAr,
                summaryEn = summaryEn,
                steps = steps,
                takeawaysAr = takeawaysAr,
                takeawaysEn = takeawaysEn,
                simulation = simulation,
                checkpoints = checkpoints
            )
            payload.takeIf { it.hasInteractiveContent }
        }.getOrNull()
    }

    private fun parseSteps(array: JSONArray?): List<LessonConceptStep> {
        if (array == null) return emptyList()
        val result = mutableListOf<LessonConceptStep>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val titleAr = obj.optStringNonBlank("title_ar") ?: obj.optStringNonBlank("title") ?: ""
            val titleEn = obj.optStringNonBlank("title_en")
            val bodyAr = obj.optStringNonBlank("body_ar") ?: obj.optStringNonBlank("body") ?: ""
            val bodyEn = obj.optStringNonBlank("body_en")
            if (bodyAr.isNotBlank() || !bodyEn.isNullOrBlank()) {
                result.add(
                    LessonConceptStep(
                        titleAr = titleAr,
                        titleEn = titleEn,
                        bodyAr = bodyAr,
                        bodyEn = bodyEn
                    )
                )
            }
        }
        return result
    }

    private fun parseCheckpoints(array: JSONArray?): List<LessonCheckpointQuestion> {
        if (array == null) return emptyList()
        val result = mutableListOf<LessonCheckpointQuestion>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val qAr = obj.optStringNonBlank("question_ar") ?: obj.optStringNonBlank("question") ?: ""
            val qEn = obj.optStringNonBlank("question_en")
            val optsAr = parseStringList(obj.optJSONArray("options_ar") ?: obj.optJSONArray("options"))
            val optsEn = parseStringList(obj.optJSONArray("options_en"))
            val effectiveSize = maxOf(optsAr.size, optsEn.size)
            val correctIndex = obj.optInt("correct_index", -1)
            if ((qAr.isNotBlank() || !qEn.isNullOrBlank()) &&
                effectiveSize >= 2 &&
                correctIndex in 0 until effectiveSize
            ) {
                result.add(
                    LessonCheckpointQuestion(
                        questionAr = qAr,
                        questionEn = qEn,
                        optionsAr = optsAr,
                        optionsEn = optsEn,
                        correctIndex = correctIndex,
                        hintAr = obj.optStringNonBlank("hint_ar") ?: obj.optStringNonBlank("hint"),
                        hintEn = obj.optStringNonBlank("hint_en"),
                        explanationAr = obj.optStringNonBlank("explanation_ar") ?: obj.optStringNonBlank("explanation"),
                        explanationEn = obj.optStringNonBlank("explanation_en")
                    )
                )
            }
        }
        return result
    }

    private fun parseSimulation(obj: JSONObject): LessonSimulationConfig? {
        val rawType = obj.optStringNonBlank("type")?.lowercase() ?: "linear"
        val type = if (rawType in setOf("linear", "quadratic", "wave")) rawType else "linear"
        val titleAr = obj.optStringNonBlank("title_ar") ?: obj.optStringNonBlank("title") ?: ""
        val titleEn = obj.optStringNonBlank("title_en")
        if (titleAr.isBlank() && titleEn.isNullOrBlank()) return null

        val aMin = obj.optDouble("param_a_min", -5.0).toFloat().coerceIn(-50f, 50f)
        val aMax = obj.optDouble("param_a_max", 5.0).toFloat().coerceIn(aMin + 0.5f, 50f)
        val aInit = obj.optDouble("param_a_initial", 1.0).toFloat().coerceIn(aMin, aMax)

        val bMin = obj.optDouble("param_b_min", -5.0).toFloat().coerceIn(-50f, 50f)
        val bMax = obj.optDouble("param_b_max", 5.0).toFloat().coerceIn(bMin + 0.5f, 50f)
        val bInit = obj.optDouble("param_b_initial", 0.0).toFloat().coerceIn(bMin, bMax)

        return LessonSimulationConfig(
            type = type,
            titleAr = titleAr,
            titleEn = titleEn,
            paramALabelAr = obj.optStringNonBlank("param_a_label_ar") ?: "المعامل أ",
            paramALabelEn = obj.optStringNonBlank("param_a_label_en") ?: "Factor A",
            paramBLabelAr = obj.optStringNonBlank("param_b_label_ar") ?: "المعامل ب",
            paramBLabelEn = obj.optStringNonBlank("param_b_label_en") ?: "Offset B",
            paramAMin = aMin,
            paramAMax = aMax,
            paramAInitial = aInit,
            paramBMin = bMin,
            paramBMax = bMax,
            paramBInitial = bInit
        )
    }

    private fun parseStringList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        val result = mutableListOf<String>()
        for (i in 0 until array.length()) {
            val value = array.optString(i)?.trim()
            if (!value.isNullOrBlank()) result.add(value)
        }
        return result
    }

    private fun JSONObject.optStringNonBlank(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).trim().takeIf { it.isNotEmpty() }
    }
}

/**
 * Validates external media/source URLs strictly to http/https schemes with a non-empty host.
 * Implemented with java.net.URI so it is testable on both JVM and Android.
 */
fun isSafeHttpUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    return (scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()
}
