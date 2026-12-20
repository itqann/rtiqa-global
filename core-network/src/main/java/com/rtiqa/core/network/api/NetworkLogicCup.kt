package com.rtiqa.core.network.api

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST

interface LogicCupApi {
    @GET("api/v1/logic-cup")
    suspend fun getLogicCup(): Response<NetworkLogicCup>

    @POST("api/v1/logic-cup/register")
    suspend fun registerForLogicCup(): Response<NetworkLogicCupAction>

    @POST("api/v1/logic-cup/start")
    suspend fun startLogicCup(): Response<NetworkLogicCupAction>

    @POST("api/v1/logic-cup/submit")
    suspend fun submitLogicCup(@Body answers: Map<String, Int>): Response<NetworkLogicCupAction>
}

data class NetworkLogicCup(
    val status: String,
    val id: String? = null,
    val titleAr: String = "",
    val titleEn: String = "",
    val descriptionAr: String = "",
    val descriptionEn: String = "",
    val eligibility: String = "SIGN_IN",
    val startsAt: Long? = null,
    val endsAt: Long? = null,
    val serverTime: Long? = null,
    val durationMinutes: Int = 0,
    val totalQuestions: Int = 0,
    val participantStatus: String? = null,
    val startedAt: Long? = null,
    val deadline: Long? = null,
    val submittedAt: Long? = null,
    val score: Int? = null,
    val correctCount: Int? = null,
    val rank: Int? = null,
    val questions: List<NetworkTournamentQuestionDto> = emptyList(),
    val leaderboard: List<NetworkLogicCupStanding> = emptyList()
)

data class NetworkLogicCupStanding(
    val rank: Int,
    val number: Int,
    val score: Int,
    val isCurrentUser: Boolean
)

data class NetworkLogicCupAction(val status: String)
