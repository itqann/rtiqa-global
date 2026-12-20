package com.rtiqa.backend.courses

import com.auth0.jwt.interfaces.Payload
import com.rtiqa.backend.auth.EnterpriseRole
import com.rtiqa.backend.auth.TenantContext
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.lang.reflect.Proxy
import java.sql.Connection
import java.util.UUID

class CourseGovernanceRoutesTest {

    private fun fakeConnection(): Connection = Proxy.newProxyInstance(
        Connection::class.java.classLoader,
        arrayOf(Connection::class.java)
    ) { _, method, _ ->
        when (method.name) {
            "close" -> Unit
            else -> throw UnsupportedOperationException("Unexpected Connection call: ${method.name}")
        }
    } as Connection

    private fun Application.installGovernanceTestModule(
        role: EnterpriseRole,
        repository: CourseRepository = CourseRepository(extendedCatalog = true),
        transactionRunner: (suspend (TenantContext, suspend (Connection) -> Any?) -> Any?) = { _, block ->
            block(fakeConnection())
        }
    ) {
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true })
        }
        install(Authentication) {
            provider("auth-jwt") {
                authenticate { context ->
                    val payload = Proxy.newProxyInstance(
                        Payload::class.java.classLoader,
                        arrayOf(Payload::class.java)
                    ) { _, method, _ ->
                        if (method.name == "getSubject") UUID.randomUUID().toString() else null
                    } as Payload
                    context.principal(JWTPrincipal(payload))
                }
            }
        }
        routing {
            courseRoutes(
                courseRepository = repository,
                authProvider = "auth-jwt",
                checkMembership = { _, _ -> role },
                transactionRunner = transactionRunner
            )
        }
    }

    @Test
    fun `TEACHER cannot self-verify a course on POST or PUT`() = testApplication {
        application {
            installGovernanceTestModule(role = EnterpriseRole.TEACHER)
        }
        val tenantId = UUID.randomUUID().toString()
        val courseId = UUID.randomUUID().toString()

        val postResp = client.post("/api/v1/courses") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"title":"Math 101","verificationStatus":"VERIFIED"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, postResp.status)

        val putResp = client.put("/api/v1/courses/$courseId") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"verificationStatus":"VERIFIED"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, putResp.status)
    }

    @Test
    fun `PUT course rejects invalid programType contentStatus and frameworkId`() = testApplication {
        application {
            installGovernanceTestModule(role = EnterpriseRole.ORG_ADMIN)
        }
        val tenantId = UUID.randomUUID().toString()
        val courseId = UUID.randomUUID().toString()

        val badProgram = client.put("/api/v1/courses/$courseId") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"programType":"INVALID_TYPE"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badProgram.status)

        val badStatus = client.put("/api/v1/courses/$courseId") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"contentStatus":"FAKE_STATUS"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badStatus.status)

        val badFramework = client.put("/api/v1/courses/$courseId") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"curriculumFrameworkId":"not-a-uuid"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badFramework.status)
    }

    @Test
    fun `POST and PUT lesson reject invalid lessonType with 400`() = testApplication {
        application {
            installGovernanceTestModule(role = EnterpriseRole.TEACHER)
        }
        val tenantId = UUID.randomUUID().toString()
        val courseId = UUID.randomUUID().toString()
        val lessonId = UUID.randomUUID().toString()

        val postResp = client.post("/api/v1/courses/$courseId/lessons") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"title":"Intro","lessonType":"HOLOGRAM"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, postResp.status)

        val putResp = client.put("/api/v1/courses/$courseId/lessons/$lessonId") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"lessonType":"HOLOGRAM"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, putResp.status)
    }

    @Test
    fun `POST curricula enforces admin role and strict metadata validation`() = testApplication {
        val sample = CurriculumFrameworkDto(
            id = UUID.randomUUID().toString(),
            code = "JO-MOE-G1",
            countryCode = "JO",
            educationSystem = "NATIONAL_K12",
            programType = "SCHOOL",
            stage = "PRIMARY",
            languageCode = "ar",
            titleAr = "المنهج الأردني",
            titleEn = "Jordanian Curriculum",
            availabilityStatus = "COMING_SOON",
            verificationStatus = "UNVERIFIED",
            publishedCoursesCount = 0
        )
        application {
            installGovernanceTestModule(
                role = EnterpriseRole.ORG_ADMIN,
                transactionRunner = { _, _ -> CreateFrameworkResult.Success(sample) }
            )
        }
        val tenantId = UUID.randomUUID().toString()

        val badCode = client.post("/api/v1/courses/curricula") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"code":"!bad","educationSystem":"NATIONAL_K12","stage":"PRIMARY","titleAr":"أ","titleEn":"A"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badCode.status)

        val badUrl = client.post("/api/v1/courses/curricula") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"code":"JO-MOE-G1","educationSystem":"NATIONAL_K12","stage":"PRIMARY","titleAr":"أ","titleEn":"A","sourceUrl":"javascript:alert(1)"}""")
        }
        assertEquals(HttpStatusCode.BadRequest, badUrl.status)

        val ok = client.post("/api/v1/courses/curricula") {
            header("X-Tenant-ID", tenantId)
            contentType(ContentType.Application.Json)
            setBody("""{"code":"JO-MOE-G1","countryCode":"JO","educationSystem":"NATIONAL_K12","programType":"SCHOOL","stage":"PRIMARY","titleAr":"المنهج الأردني","titleEn":"Jordanian Curriculum"}""")
        }
        assertEquals(HttpStatusCode.Created, ok.status)
    }

    @Test
    fun `TEACHER cannot register global curriculum frameworks`() = testApplication {
        application {
            installGovernanceTestModule(role = EnterpriseRole.TEACHER)
        }
        val response = client.post("/api/v1/courses/curricula") {
            header("X-Tenant-ID", UUID.randomUUID().toString())
            contentType(ContentType.Application.Json)
            setBody("""{"code":"JO-MOE-G1","educationSystem":"NATIONAL_K12","stage":"PRIMARY","titleAr":"أ","titleEn":"A"}""")
        }
        assertEquals(HttpStatusCode.Forbidden, response.status)
    }

    @Test
    fun `V17 legacy schema mode returns 503 for V18-only authoring and enrollment routes`() = testApplication {
        application {
            installGovernanceTestModule(
                role = EnterpriseRole.ORG_ADMIN,
                repository = CourseRepository(extendedCatalog = false)
            )
        }
        val tenantId = UUID.randomUUID().toString()
        val courseId = UUID.randomUUID().toString()
        val lessonId = UUID.randomUUID().toString()
        val frameworkId = UUID.randomUUID().toString()

        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.post("/api/v1/courses/curricula") {
                header("X-Tenant-ID", tenantId)
                contentType(ContentType.Application.Json)
                setBody("""{"code":"JO-MOE-G1","educationSystem":"NATIONAL_K12","stage":"PRIMARY","titleAr":"أ","titleEn":"A"}""")
            }.status
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.put("/api/v1/courses/curricula/$frameworkId") {
                header("X-Tenant-ID", tenantId)
                contentType(ContentType.Application.Json)
                setBody("""{"titleEn":"Updated"}""")
            }.status
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.post("/api/v1/courses/$courseId/units") {
                header("X-Tenant-ID", tenantId)
                contentType(ContentType.Application.Json)
                setBody("""{"titleAr":"الوحدة الأولى"}""")
            }.status
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.put("/api/v1/courses/$courseId") {
                header("X-Tenant-ID", tenantId)
                contentType(ContentType.Application.Json)
                setBody("""{"title":"Updated"}""")
            }.status
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.put("/api/v1/courses/$courseId/lessons/$lessonId") {
                header("X-Tenant-ID", tenantId)
                contentType(ContentType.Application.Json)
                setBody("""{"title":"Updated"}""")
            }.status
        )
        assertEquals(
            HttpStatusCode.ServiceUnavailable,
            client.post("/api/v1/courses/$courseId/enroll") {
                header("X-Tenant-ID", tenantId)
            }.status
        )
    }
}
