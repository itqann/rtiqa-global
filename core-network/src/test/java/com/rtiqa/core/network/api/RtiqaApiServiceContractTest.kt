package com.rtiqa.core.network.api

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class RtiqaApiServiceContractTest {

    private lateinit var mockWebServer: MockWebServer
    private lateinit var apiService: RtiqaApiService

    @Before
    fun setUp() {
        mockWebServer = MockWebServer()
        mockWebServer.start()

        val moshi = Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()

        val okHttpClient = OkHttpClient.Builder().build()

        apiService = Retrofit.Builder()
            .baseUrl(mockWebServer.url("/"))
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(RtiqaApiService::class.java)
    }

    @Test fun authUsesPasswordVerbatimAndDecodesPendingAndRotatingGrants() = runTest {
        mockWebServer.enqueue(MockResponse().setResponseCode(202).setBody("""{"confirmationRequired":true}"""))
        val password = " SpacePass123 "
        val registration = apiService.register(RegisterRequestDto("Alex", "a@example.invalid", password))
        assertTrue(registration.body()!!.confirmationRequired)
        assertNull(registration.body()!!.user)
        val request = mockWebServer.takeRequest()
        assertEquals("/api/v1/auth/register", request.path)
        assertTrue(request.body.readUtf8().contains(""""password":"$password""""))
        mockWebServer.enqueue(MockResponse().setBody("""{"token":"access","refresh_token":"rotate","user":{
          "id":"a","name":"Alex","email":"a@example.invalid","totalXp":0,"streakCount":0}}"""))
        val login = apiService.login(LoginRequestDto("a@example.invalid", password))
        assertEquals("rotate", login.body()!!.refresh_token)
        assertTrue(mockWebServer.takeRequest().body.readUtf8().contains(""""password":"$password""""))
        assertEquals("AuthResponseDto(redacted)", login.body().toString())
    }

    @After
    fun tearDown() {
        mockWebServer.shutdown()
    }

    @Test
    fun getCourse_sendsCorrectPathAndReturnsCourseDetails() = runTest {
        val courseJsonResponse = """
            {
              "id": "c_ai_101",
              "title": "ذكاء اصطناعي",
              "description": "مقدمة شاملة",
              "category": "AI",
              "difficulty": "Beginner",
              "totalModules": 8,
              "completedModules": 2,
              "progressPercent": 25.0
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(courseJsonResponse)
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.getCourse("c_ai_101")
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("GET", recordedRequest.method)
        assertEquals("/api/v1/courses/c_ai_101", recordedRequest.path)
        assertTrue(response.isSuccessful)

        val course = response.body()
        assertNotNull(course)
        assertEquals("c_ai_101", course?.id)
        assertEquals("ذكاء اصطناعي", course?.title)
        assertEquals(8, course?.totalModules)
        assertEquals(25.0f, course?.progressPercent ?: 0f, 0.01f)
    }

    @Test
    fun getLesson_sendsCorrectPathAndReturnsLessonDetails() = runTest {
        val lessonJsonResponse = """
            {
              "id": "l_mod_01",
              "courseId": "c_ai_101",
              "title": "مقدمة في الشبكات العصبية",
              "content": "محتوى الدرس التدريبي",
              "moduleOrder": 1,
              "estimatedMinutes": 20,
              "isCompleted": false
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(lessonJsonResponse)
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.getLesson(courseId = "c_ai_101", lessonId = "l_mod_01")
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("GET", recordedRequest.method)
        assertEquals("/api/v1/courses/c_ai_101/lessons/l_mod_01", recordedRequest.path)
        assertTrue(response.isSuccessful)

        val lesson = response.body()
        assertNotNull(lesson)
        assertEquals("l_mod_01", lesson?.id)
        assertEquals("c_ai_101", lesson?.courseId)
        assertEquals("مقدمة في الشبكات العصبية", lesson?.title)
        assertEquals(1, lesson?.moduleOrder)
        assertEquals(20, lesson?.estimatedMinutes)
        assertEquals(false, lesson?.isCompleted)
    }

    @Test
    fun updateLessonProgress_sendsPostWithBodyAndReturnsProgressResponse() = runTest {
        val progressJsonResponse = """
            {
              "success": true,
              "lessonId": "l_mod_01",
              "courseId": "c_ai_101",
              "completed": true,
              "courseProgressPercent": 50.0,
              "completedLessons": 4,
              "totalLessons": 8
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(progressJsonResponse)
                .addHeader("Content-Type", "application/json")
        )

        val requestPayload = LessonProgressRequestDto(completed = true, score = 88)
        val response = apiService.updateLessonProgress(
            courseId = "c_ai_101",
            lessonId = "l_mod_01",
            request = requestPayload
        )
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("POST", recordedRequest.method)
        assertEquals("/api/v1/courses/c_ai_101/lessons/l_mod_01/progress", recordedRequest.path)

        val recordedBody = recordedRequest.body.readUtf8()
        assertTrue(recordedBody.contains(""""completed":true"""))
        assertTrue(recordedBody.contains(""""score":88"""))

        assertTrue(response.isSuccessful)
        val result = response.body()
        assertNotNull(result)
        assertTrue(result?.success == true)
        assertEquals("l_mod_01", result?.lessonId)
        assertEquals("c_ai_101", result?.courseId)
        assertTrue(result?.completed == true)
        assertEquals(50.0f, result?.courseProgressPercent ?: 0f, 0.01f)
        assertEquals(4, result?.completedLessons)
        assertEquals(8, result?.totalLessons)
    }

    @Test
    fun updateLessonProgress_worksWithDefaultRequestPayload() = runTest {
        val progressJsonResponse = """
            {
              "success": true,
              "lessonId": "l_mod_02",
              "courseId": "c_ai_101",
              "completed": true,
              "courseProgressPercent": 62.5,
              "completedLessons": 5,
              "totalLessons": 8
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(progressJsonResponse)
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.updateLessonProgress(
            courseId = "c_ai_101",
            lessonId = "l_mod_02"
        )
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("POST", recordedRequest.method)
        assertEquals("/api/v1/courses/c_ai_101/lessons/l_mod_02/progress", recordedRequest.path)

        val recordedBody = recordedRequest.body.readUtf8()
        assertTrue(recordedBody.contains(""""completed":true"""))

        assertTrue(response.isSuccessful)
        val result = response.body()
        assertNotNull(result)
        assertEquals(62.5f, result?.courseProgressPercent ?: 0f, 0.01f)
    }

    @Test
    fun getClassGradebook_sendsCorrectPathAndDeserializesFullPayloadWithNulls() = runTest {
        val gradebookJson = """
            {
              "classId": "cls-physics-101",
              "students": [
                {
                  "studentId": "std-001",
                  "displayName": "أحمد علي",
                  "studentNumber": null
                },
                {
                  "studentId": "std-002",
                  "displayName": "سارة أحمد",
                  "studentNumber": "SN-44102"
                }
              ],
              "assessments": [
                {
                  "assessmentId": "asm-001",
                  "title": "الاختبار النصفي",
                  "maxScore": 50.0,
                  "weight": null
                },
                {
                  "assessmentId": "asm-002",
                  "title": "الواجب الأول",
                  "maxScore": 10.0,
                  "weight": 0.15
                }
              ],
              "scores": [
                {
                  "studentId": "std-001",
                  "assessmentId": "asm-001",
                  "score": null
                },
                {
                  "studentId": "std-001",
                  "assessmentId": "asm-002",
                  "score": 0.0
                },
                {
                  "studentId": "std-002",
                  "assessmentId": "asm-001",
                  "score": 48.5
                }
              ]
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(gradebookJson)
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.getClassGradebook("cls-physics-101")
        val recordedRequest = mockWebServer.takeRequest()

        // 1. Endpoint path is exactly /api/v1/classes/{classId}/gradebook
        assertEquals("GET", recordedRequest.method)
        assertEquals("/api/v1/classes/cls-physics-101/gradebook", recordedRequest.path)

        assertTrue(response.isSuccessful)
        val gradebook = response.body()
        assertNotNull(gradebook)

        // 2. classId is passed and returned
        assertEquals("cls-physics-101", gradebook?.classId)

        // 3. Nullable studentNumber is preserved
        val students = gradebook?.students
        assertNotNull(students)
        assertEquals(2, students?.size)
        assertEquals("std-001", students?.get(0)?.studentId)
        assertEquals("أحمد علي", students?.get(0)?.displayName)
        assertNull(students?.get(0)?.studentNumber)
        assertEquals("SN-44102", students?.get(1)?.studentNumber)

        // 4. Nullable weight is preserved
        val assessments = gradebook?.assessments
        assertNotNull(assessments)
        assertEquals(2, assessments?.size)
        assertEquals("asm-001", assessments?.get(0)?.assessmentId)
        assertEquals(50.0, assessments?.get(0)?.maxScore ?: 0.0, 0.001)
        assertNull(assessments?.get(0)?.weight)
        assertEquals(0.15, assessments?.get(1)?.weight ?: 0.0, 0.001)

        // 5. Nullable score is preserved and not converted to 0
        val scores = gradebook?.scores
        assertNotNull(scores)
        assertEquals(3, scores?.size)
        assertNull(scores?.get(0)?.score)
        assertEquals(0.0, scores?.get(1)?.score ?: -1.0, 0.001)
        assertEquals(48.5, scores?.get(2)?.score ?: 0.0, 0.001)
    }

    @Test
    fun getClassGradebook_deserializesEmptyArraysCorrectly() = runTest {
        val emptyGradebookJson = """
            {
              "classId": "cls-empty-303",
              "students": [],
              "assessments": [],
              "scores": []
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(emptyGradebookJson)
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.getClassGradebook("cls-empty-303")
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("GET", recordedRequest.method)
        assertEquals("/api/v1/classes/cls-empty-303/gradebook", recordedRequest.path)

        assertTrue(response.isSuccessful)
        val gradebook = response.body()
        assertNotNull(gradebook)
        assertEquals("cls-empty-303", gradebook?.classId)
        // 6. Empty arrays deserialize correctly
        assertTrue(gradebook?.students?.isEmpty() == true)
        assertTrue(gradebook?.assessments?.isEmpty() == true)
        assertTrue(gradebook?.scores?.isEmpty() == true)
    }

    @Test
    fun getAcademicClasses_sendsCorrectPathAndReturnsClassesList() = runTest {
        val classesJson = """
            [
              {
                "id": "c_math_101",
                "name": "الصف الأول ثانوي - أ",
                "academicYear": "1446-1447",
                "term": "الفصل الأول"
              },
              {
                "id": "c_science_201",
                "name": "الصف الثاني ثانوي - ب",
                "academicYear": null,
                "term": null
              }
            ]
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(classesJson)
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.getAcademicClasses()
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("GET", recordedRequest.method)
        assertEquals("/api/v1/classes", recordedRequest.path)

        assertTrue(response.isSuccessful)
        val classes = response.body()
        assertNotNull(classes)
        assertEquals(2, classes?.size)

        val first = classes?.get(0)
        assertEquals("c_math_101", first?.id)
        assertEquals("الصف الأول ثانوي - أ", first?.name)
        assertEquals("1446-1447", first?.academicYear)
        assertEquals("الفصل الأول", first?.term)

        val second = classes?.get(1)
        assertEquals("c_science_201", second?.id)
        assertEquals("الصف الثاني ثانوي - ب", second?.name)
        assertNull(second?.academicYear)
        assertNull(second?.term)
    }

    @Test
    fun getAcademicClasses_deserializesEmptyArrayCorrectly() = runTest {
        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("[]")
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.getAcademicClasses()
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("GET", recordedRequest.method)
        assertEquals("/api/v1/classes", recordedRequest.path)

        assertTrue(response.isSuccessful)
        val classes = response.body()
        assertNotNull(classes)
        assertTrue(classes?.isEmpty() == true)
    }

    @Test
    fun syncGameRecords_sendsMetricsOnlyAndDeserializesAuthoritativeRewards() = runTest {
        val syncResponseJson = """
            {
              "success": true,
              "results": [
                {
                  "sessionId": "round-sync-001",
                  "gameType": "MATH_SPEED",
                  "difficulty": "MEDIUM",
                  "ageGroup": "JUNIORS",
                  "newlyRecorded": true,
                  "score": 815,
                  "maxScore": 1000,
                  "correctCount": 7,
                  "totalCount": 8,
                  "mistakesCount": 1,
                  "durationSeconds": 35,
                  "comboPeak": 4,
                  "accuracyPercent": 78,
                  "xpEarned": 144,
                  "coinsEarned": 5,
                  "capReachedToday": false,
                  "diminishedRewardApplied": false,
                  "dayKeyUtc": "2026-12-17",
                  "playedAt": 1770000000000
                }
              ],
              "totalXp": 1144,
              "totalCoins": 55,
              "todayGameXp": 144,
              "dailyXpCap": 600,
              "syncedAt": 1770000005000
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(syncResponseJson)
                .addHeader("Content-Type", "application/json")
        )

        val req = NetworkGameSyncBatchRequestDto(
            rounds = listOf(
                NetworkGameSessionSyncItemDto(
                    sessionId = "round-sync-001",
                    gameType = "MATH_SPEED",
                    difficulty = "MEDIUM",
                    ageGroup = "JUNIORS",
                    correctCount = 7,
                    totalCount = 8,
                    mistakesCount = 1,
                    durationSeconds = 35,
                    comboPeak = 4,
                    playedAt = 1770000000000L
                )
            )
        )
        val response = apiService.syncGameRecords(req, GameSyncSession("owner-session"))
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("POST", recordedRequest.method)
        assertEquals("/api/v1/games/records/sync", recordedRequest.path)
        val bodyStr = recordedRequest.body.readUtf8()
        assertTrue(bodyStr.contains("round-sync-001"))
        assertTrue(!bodyStr.contains("xpEarned"))
        assertTrue(!bodyStr.contains("coinsEarned"))

        assertTrue(response.isSuccessful)
        val body = response.body()!!
        assertTrue(body.success)
        assertEquals(1144, body.totalXp)
        assertEquals(55, body.totalCoins)
        assertEquals(1, body.results.size)
        assertEquals(815, body.results[0].score)
        assertEquals(144, body.results[0].xpEarned)
    }

    @Test
    fun getGameRecords_sendsLimitQueryAndDeserializesHistory() = runTest {
        val historyJson = """
            {
              "totalXp": 1500,
              "totalCoins": 72,
              "todayGameXp": 210,
              "dailyXpCap": 600,
              "totalRounds": 3,
              "streakDays": 2,
              "statsByGame": [
                { "gameType": "LOGIC_PUZZLE", "bestScore": 910, "gamesPlayed": 3 }
              ],
              "records": [
                {
                  "sessionId": "round-hist-1",
                  "gameType": "LOGIC_PUZZLE",
                  "difficulty": "HARD",
                  "ageGroup": "TEENS_ADULTS",
                  "score": 910,
                  "maxScore": 1000,
                  "correctCount": 5,
                  "totalCount": 5,
                  "mistakesCount": 0,
                  "accuracyPercent": 100,
                  "xpEarned": 210,
                  "coinsEarned": 8,
                  "durationSeconds": 40,
                  "comboPeak": 5,
                  "playedAt": 1770000100000,
                  "dayKeyUtc": "2026-12-17"
                }
              ]
            }
        """.trimIndent()

        mockWebServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(historyJson)
                .addHeader("Content-Type", "application/json")
        )

        val response = apiService.getGameRecords(GameSyncSession("owner-session"), limit = 30)
        val recordedRequest = mockWebServer.takeRequest()

        assertEquals("GET", recordedRequest.method)
        assertEquals("/api/v1/games/records?limit=30", recordedRequest.path)
        assertTrue(response.isSuccessful)
        val body = response.body()!!
        assertEquals(1500, body.totalXp)
        assertEquals(72, body.totalCoins)
        assertEquals(2, body.streakDays)
        assertEquals(1, body.records.size)
        assertEquals("LOGIC_PUZZLE", body.records[0].gameType)
    }
}
