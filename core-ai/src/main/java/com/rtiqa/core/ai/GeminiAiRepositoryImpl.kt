package com.rtiqa.core.ai

import com.rtiqa.core.database.dao.AiInsightDao
import com.rtiqa.core.domain.error.RtiqaError
import com.rtiqa.core.domain.model.AiInsight
import com.rtiqa.core.domain.repository.AiRepositoryContract
import com.rtiqa.core.domain.result.RtiqaResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class GeminiAiRepositoryImpl(
    private val aiInsightDao: AiInsightDao,
    private val generate: suspend (String) -> AiInsight
) : AiRepositoryContract, RtiqaAiEngine {

    override suspend fun generateEducationalSummary(prompt: String): String = generate(prompt).response

    override suspend fun askAiTutor(question: String, courseContext: String?): RtiqaResult<AiInsight> {
        return try {
            val prompt = if (courseContext == null) question else "Context ($courseContext): $question"
            RtiqaResult.Success(generate(prompt))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            RtiqaResult.Error(RtiqaError.AiServiceError("AI service unavailable", e))
        }
    }

    override fun getAiHistory(): Flow<List<AiInsight>> {
        return aiInsightDao.getAllInsights().map { entities ->
            entities.map {
                AiInsight(
                    id = it.id,
                    prompt = it.prompt,
                    response = it.response,
                    timestamp = it.timestamp,
                    modelVersion = it.modelVersion
                )
            }
        }
    }

    override suspend fun generateExplanation(concept: String): String {
        return generateEducationalSummary("Explain concept: $concept")
    }

    override suspend fun summarizeLesson(lessonTitle: String, content: String): String {
        return generateEducationalSummary("Summarize lesson: $lessonTitle\n$content")
    }

    override suspend fun generateQuizQuestions(topic: String, count: Int): String {
        return generateEducationalSummary("Generate $count quiz questions for: $topic")
    }
}
