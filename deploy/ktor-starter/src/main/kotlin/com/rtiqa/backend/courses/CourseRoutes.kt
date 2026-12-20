package com.rtiqa.backend.courses

import com.rtiqa.backend.auth.EnterpriseRole
import com.rtiqa.backend.auth.TenantContext
import com.rtiqa.backend.auth.TenantContextKey
import com.rtiqa.backend.auth.isUUID
import com.rtiqa.backend.auth.requireRole
import com.rtiqa.backend.auth.tenantAuthorization
import com.rtiqa.backend.database.DatabaseFactory
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.request.receiveNullable
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.put
import io.ktor.server.routing.route
import org.slf4j.LoggerFactory
import java.sql.Connection
import java.util.UUID

private val logger = LoggerFactory.getLogger("CourseRoutes")

private val EDUCATOR_ROLES = setOf(
    EnterpriseRole.TEACHER,
    EnterpriseRole.ORG_ADMIN,
    EnterpriseRole.PRINCIPAL,
    EnterpriseRole.SUPER_ADMIN
)

private val CURRICULUM_ADMIN_ROLES = setOf(
    EnterpriseRole.ORG_ADMIN,
    EnterpriseRole.PRINCIPAL,
    EnterpriseRole.SUPER_ADMIN
)

fun Route.courseRoutes(
    courseRepository: CourseRepository = CourseRepository(),
    authProvider: String = "auth-jwt",
    checkMembership: (suspend (UUID, UUID) -> EnterpriseRole?)? = null,
    transactionRunner: (suspend (TenantContext, suspend (Connection) -> Any?) -> Any?)? = null
) {
    val runTransaction: suspend (TenantContext, suspend (Connection) -> Any?) -> Any? =
        transactionRunner ?: { ctx, block -> DatabaseFactory.transactionWithTenant(ctx, block) }

    authenticate(authProvider) {
        route("/api/v1/courses") {
            if (checkMembership != null) {
                tenantAuthorization(checkMembership)
            } else {
                tenantAuthorization { userId, orgId ->
                    com.rtiqa.backend.auth.TenantAuthConfig().checkMembership(userId, orgId)
                }
            }

            // GET /api/v1/courses
            get {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }

                val q = call.request.queryParameters
                val countryCode = q["countryCode"]
                if (!CourseValidation.isValidCountryCode(countryCode)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid ISO-2 countryCode"))
                    return@get
                }
                val programType = q["programType"]?.trim()?.uppercase()?.takeIf { it.isNotBlank() && it != "ALL" }
                if (programType != null && programType !in CourseValidation.VALID_PROGRAM_TYPES) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid programType"))
                    return@get
                }

                val includeDrafts = (q["includeDrafts"]?.toBoolean() == true) && tenantContext.role in EDUCATOR_ROLES
                val filters = CourseFilterParams(
                    category = q["category"],
                    programType = programType,
                    countryCode = countryCode,
                    educationSystem = q["educationSystem"],
                    stage = q["stage"],
                    gradeLevel = q["gradeLevel"],
                    semester = q["semester"],
                    ageGroup = q["ageGroup"],
                    discipline = q["discipline"],
                    language = q["language"],
                    bookmarkedOnly = q["bookmarkedOnly"]?.toBoolean() == true,
                    includeDrafts = includeDrafts,
                    search = q["search"]
                )

                try {
                    @Suppress("UNCHECKED_CAST")
                    val courses = runTransaction(tenantContext) { conn ->
                        courseRepository.getCoursesForTenant(
                            conn = conn,
                            tenantId = tenantContext.orgId,
                            userId = tenantContext.userId,
                            category = filters.category,
                            filters = filters
                        )
                    } as List<CourseResponseDto>
                    call.respond(HttpStatusCode.OK, courses)
                } catch (e: Exception) {
                    logger.error("Failed to fetch courses: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching courses"))
                }
            }

            // GET /api/v1/courses/curricula - Global curriculum framework directory with honest availability
            get("/curricula") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }
                val q = call.request.queryParameters
                val countryCode = q["countryCode"]
                if (!CourseValidation.isValidCountryCode(countryCode)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid ISO-2 countryCode"))
                    return@get
                }
                val programType = q["programType"]?.trim()?.uppercase()?.takeIf { it.isNotBlank() && it != "ALL" }
                if (programType != null && programType !in CourseValidation.VALID_PROGRAM_TYPES) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid programType"))
                    return@get
                }
                try {
                    @Suppress("UNCHECKED_CAST")
                    val frameworks = runTransaction(tenantContext) { conn ->
                        courseRepository.getCurriculumFrameworks(
                            conn = conn,
                            programType = programType,
                            countryCode = countryCode,
                            tenantId = tenantContext.orgId
                        )
                    } as List<CurriculumFrameworkDto>
                    call.respond(HttpStatusCode.OK, frameworks)
                } catch (e: Exception) {
                    logger.error("Failed to fetch curriculum frameworks: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching curricula"))
                }
            }

            // POST /api/v1/courses/curricula - Admin registration of a real/licensed global curriculum framework
            requireRole(EnterpriseRole.ORG_ADMIN, EnterpriseRole.PRINCIPAL, EnterpriseRole.SUPER_ADMIN) {
                post("/curricula") {
                    val tenantContext = call.attributes.getOrNull(TenantContextKey)
                    if (tenantContext == null) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                        return@post
                    }
                    if (!courseRepository.supportsGlobalCurriculum) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponseDto(503, "Global curriculum authoring requires schema V18"))
                        return@post
                    }
                    val request = try {
                        call.receiveNullable<CreateCurriculumFrameworkRequestDto>()
                    } catch (_: Exception) {
                        null
                    }
                    if (request == null ||
                        !CourseValidation.isValidFrameworkCode(request.code) ||
                        request.educationSystem.isBlank() ||
                        request.stage.isBlank() ||
                        request.titleAr.isBlank() ||
                        request.titleEn.isBlank()
                    ) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Valid code, educationSystem, stage, titleAr, and titleEn are required"))
                        return@post
                    }
                    if (!CourseValidation.isValidCountryCode(request.countryCode)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid ISO-2 countryCode"))
                        return@post
                    }
                    if (request.programType.trim().uppercase() !in CourseValidation.VALID_PROGRAM_TYPES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid programType"))
                        return@post
                    }
                    if (request.availabilityStatus.trim().uppercase() !in CourseValidation.VALID_AVAILABILITY_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid availabilityStatus"))
                        return@post
                    }
                    if (request.verificationStatus.trim().uppercase() !in CourseValidation.VALID_VERIFICATION_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid verificationStatus"))
                        return@post
                    }
                    if (!CourseValidation.isSafeHttpUrl(request.sourceUrl)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid URL scheme; only http/https allowed"))
                        return@post
                    }
                    try {
                        val result = runTransaction(tenantContext) { conn ->
                            courseRepository.createCurriculumFramework(conn, request, tenantContext.orgId)
                        } as? CreateFrameworkResult
                        when (result) {
                            is CreateFrameworkResult.Success -> call.respond(HttpStatusCode.Created, result.framework)
                            is CreateFrameworkResult.DuplicateCode -> call.respond(HttpStatusCode.Conflict, ErrorResponseDto(409, "Curriculum framework code already exists"))
                            null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Failed to create curriculum framework"))
                        }
                    } catch (e: Exception) {
                        logger.error("Failed to create curriculum framework: ${e.javaClass.simpleName}")
                        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error creating curriculum framework"))
                    }
                }

                // PUT /api/v1/courses/curricula/{frameworkId} - Admin update / verification of framework metadata
                put("/curricula/{frameworkId}") {
                    val tenantContext = call.attributes.getOrNull(TenantContextKey)
                    if (tenantContext == null) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                        return@put
                    }
                    if (!courseRepository.supportsGlobalCurriculum) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponseDto(503, "Global curriculum authoring requires schema V18"))
                        return@put
                    }
                    val frameworkIdParam = call.parameters["frameworkId"]
                    if (!isUUID(frameworkIdParam)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid frameworkId format"))
                        return@put
                    }
                    val request = try {
                        call.receiveNullable<UpdateCurriculumFrameworkRequestDto>()
                    } catch (_: Exception) {
                        null
                    }
                    if (request == null) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid request body"))
                        return@put
                    }
                    if (!CourseValidation.isValidCountryCode(request.countryCode)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid ISO-2 countryCode"))
                        return@put
                    }
                    val reqProgramType = request.programType?.trim()?.uppercase()
                    if (reqProgramType != null && reqProgramType !in CourseValidation.VALID_PROGRAM_TYPES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid programType"))
                        return@put
                    }
                    val reqAvailability = request.availabilityStatus?.trim()?.uppercase()
                    if (reqAvailability != null && reqAvailability !in CourseValidation.VALID_AVAILABILITY_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid availabilityStatus"))
                        return@put
                    }
                    val reqVerification = request.verificationStatus?.trim()?.uppercase()
                    if (reqVerification != null && reqVerification !in CourseValidation.VALID_VERIFICATION_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid verificationStatus"))
                        return@put
                    }
                    if (!CourseValidation.isSafeHttpUrl(request.sourceUrl)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid URL scheme; only http/https allowed"))
                        return@put
                    }
                    val frameworkId = UUID.fromString(frameworkIdParam)
                    try {
                        val result = runTransaction(tenantContext) { conn ->
                            courseRepository.updateCurriculumFramework(conn, frameworkId, request, tenantContext.orgId)
                        } as? UpdateFrameworkResult
                        when (result) {
                            is UpdateFrameworkResult.Success -> call.respond(HttpStatusCode.OK, result.framework)
                            is UpdateFrameworkResult.NotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Curriculum framework not found"))
                            null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Failed to update curriculum framework"))
                        }
                    } catch (e: Exception) {
                        logger.error("Failed to update curriculum framework: ${e.javaClass.simpleName}")
                        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error updating curriculum framework"))
                    }
                }
            }

            // GET /api/v1/courses/learning-paths
            get("/learning-paths") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }

                val discipline = call.request.queryParameters["discipline"]
                try {
                    @Suppress("UNCHECKED_CAST")
                    val paths = runTransaction(tenantContext) { conn ->
                        courseRepository.getLearningPaths(conn, tenantContext.orgId, discipline)
                    } as List<LearningPathDto>
                    call.respond(HttpStatusCode.OK, paths)
                } catch (e: Exception) {
                    logger.error("Failed to fetch learning paths: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching learning paths"))
                }
            }

            // GET /api/v1/courses/recommendations
            get("/recommendations") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }

                try {
                    @Suppress("UNCHECKED_CAST")
                    val recommendations = runTransaction(tenantContext) { conn ->
                        courseRepository.getSmartRecommendations(conn, tenantContext.orgId, tenantContext.userId)
                    } as List<LearningRecommendationDto>
                    call.respond(HttpStatusCode.OK, recommendations)
                } catch (e: Exception) {
                    logger.error("Failed to fetch recommendations: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching recommendations"))
                }
            }

            // GET /api/v1/courses/skills-mastery
            get("/skills-mastery") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }

                try {
                    @Suppress("UNCHECKED_CAST")
                    val skills = runTransaction(tenantContext) { conn ->
                        courseRepository.getUserSkillsMastery(conn, tenantContext.userId)
                    } as List<SkillMasteryDto>
                    call.respond(HttpStatusCode.OK, skills)
                } catch (e: Exception) {
                    logger.error("Failed to fetch skills mastery: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching skills"))
                }
            }

            // POST /api/v1/courses
            requireRole(EnterpriseRole.TEACHER, EnterpriseRole.ORG_ADMIN, EnterpriseRole.PRINCIPAL, EnterpriseRole.SUPER_ADMIN) {
                post {
                    val tenantContext = call.attributes.getOrNull(TenantContextKey)
                    if (tenantContext == null) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                        return@post
                    }

                    val request = try {
                        call.receiveNullable<CreateCourseRequestDto>()
                    } catch (_: Exception) {
                        null
                    }

                    if (request == null || request.title.isBlank()) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Course title is required and cannot be blank"))
                        return@post
                    }
                    if (!CourseValidation.isSafeHttpUrl(request.iconUrl) ||
                        !CourseValidation.isSafeHttpUrl(request.imageUrl) ||
                        !CourseValidation.isSafeHttpUrl(request.sourceUrl)
                    ) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid URL scheme; only http/https allowed"))
                        return@post
                    }
                    if (!CourseValidation.isValidCountryCode(request.countryCode)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid ISO-2 countryCode"))
                        return@post
                    }
                    val reqProgramType = request.programType?.trim()?.uppercase()
                    if (reqProgramType != null && reqProgramType !in CourseValidation.VALID_PROGRAM_TYPES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid programType"))
                        return@post
                    }
                    val reqStatus = request.contentStatus?.trim()?.uppercase()
                    if (reqStatus != null && reqStatus !in CourseValidation.VALID_CONTENT_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid contentStatus"))
                        return@post
                    }
                    val reqVerification = request.verificationStatus?.trim()?.uppercase()
                    if (reqVerification != null && reqVerification !in CourseValidation.VALID_VERIFICATION_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid verificationStatus"))
                        return@post
                    }
                    if (reqVerification == "VERIFIED" && tenantContext.role !in CURRICULUM_ADMIN_ROLES) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Only administrators or principals may mark a course as VERIFIED"))
                        return@post
                    }
                    if (!request.curriculumFrameworkId.isNullOrBlank() && !isUUID(request.curriculumFrameworkId)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid curriculumFrameworkId UUID format"))
                        return@post
                    }

                    try {
                        val createdCourse = runTransaction(tenantContext) { conn ->
                            courseRepository.createCourse(
                                conn = conn,
                                tenantId = tenantContext.orgId,
                                request = request
                            )
                        } as? CourseResponseDto

                        if (createdCourse != null) {
                            call.respond(HttpStatusCode.Created, createdCourse)
                        } else {
                            call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Failed to create course"))
                        }
                    } catch (e: InvalidCurriculumFrameworkException) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, e.message ?: "Invalid curriculumFrameworkId"))
                    } catch (e: Exception) {
                        logger.error("Failed to create course: ${e.javaClass.simpleName}")
                        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error creating course"))
                    }
                }
            }

            // GET /api/v1/courses/{courseId}
            get("/{courseId}") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }

                val courseIdParam = call.parameters["courseId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@get
                }
                val courseId = UUID.fromString(courseIdParam)

                try {
                    val course = runTransaction(tenantContext) { conn ->
                        courseRepository.getCourseById(conn, courseId, tenantContext.orgId, tenantContext.userId)
                    } as? CourseResponseDto

                    if (course != null) {
                        call.respond(HttpStatusCode.OK, course)
                    } else {
                        call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch course: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching course"))
                }
            }

            // PUT /api/v1/courses/{courseId} - Educator update
            requireRole(EnterpriseRole.TEACHER, EnterpriseRole.ORG_ADMIN, EnterpriseRole.PRINCIPAL, EnterpriseRole.SUPER_ADMIN) {
                put("/{courseId}") {
                    val tenantContext = call.attributes.getOrNull(TenantContextKey)
                    if (tenantContext == null) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                        return@put
                    }
                    if (!courseRepository.supportsGlobalCurriculum) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponseDto(503, "Course updates require schema V18"))
                        return@put
                    }
                    val courseIdParam = call.parameters["courseId"]
                    if (!isUUID(courseIdParam)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                        return@put
                    }
                    val request = try {
                        call.receiveNullable<UpdateCourseRequestDto>()
                    } catch (_: Exception) {
                        null
                    }
                    if (request == null) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid request body"))
                        return@put
                    }
                    if (!CourseValidation.isSafeHttpUrl(request.iconUrl) || !CourseValidation.isSafeHttpUrl(request.sourceUrl)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid URL scheme; only http/https allowed"))
                        return@put
                    }
                    if (!CourseValidation.isValidCountryCode(request.countryCode)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid ISO-2 countryCode"))
                        return@put
                    }
                    val reqProgramType = request.programType?.trim()?.uppercase()
                    if (reqProgramType != null && reqProgramType !in CourseValidation.VALID_PROGRAM_TYPES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid programType"))
                        return@put
                    }
                    val reqStatus = request.contentStatus?.trim()?.uppercase()
                    if (reqStatus != null && reqStatus !in CourseValidation.VALID_CONTENT_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid contentStatus"))
                        return@put
                    }
                    val reqVerification = request.verificationStatus?.trim()?.uppercase()
                    if (reqVerification != null && reqVerification !in CourseValidation.VALID_VERIFICATION_STATUSES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid verificationStatus"))
                        return@put
                    }
                    if (reqVerification == "VERIFIED" && tenantContext.role !in CURRICULUM_ADMIN_ROLES) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Only administrators or principals may mark a course as VERIFIED"))
                        return@put
                    }
                    if (!request.curriculumFrameworkId.isNullOrBlank() && !isUUID(request.curriculumFrameworkId)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid curriculumFrameworkId UUID format"))
                        return@put
                    }
                    val courseId = UUID.fromString(courseIdParam)
                    try {
                        val updated = runTransaction(tenantContext) { conn ->
                            courseRepository.updateCourse(conn, courseId, tenantContext.orgId, tenantContext.userId, request)
                        } as? CourseResponseDto
                        if (updated != null) {
                            call.respond(HttpStatusCode.OK, updated)
                        } else {
                            call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                        }
                    } catch (e: InvalidCurriculumFrameworkException) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, e.message ?: "Invalid curriculumFrameworkId"))
                    } catch (e: Exception) {
                        logger.error("Failed to update course: ${e.javaClass.simpleName}")
                        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error updating course"))
                    }
                }
            }

            // POST /api/v1/courses/{courseId}/enroll - Self-enroll in published tenant course
            post("/{courseId}/enroll") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@post
                }
                if (!courseRepository.supportsGlobalCurriculum) {
                    call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponseDto(503, "Self-enrollment requires schema V18"))
                    return@post
                }
                val courseIdParam = call.parameters["courseId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@post
                }
                val courseId = UUID.fromString(courseIdParam)
                try {
                    val result = runTransaction(tenantContext) { conn ->
                        courseRepository.enrollInCourse(conn, courseId, tenantContext.orgId, tenantContext.userId)
                    } as? EnrollCourseResult
                    when (result) {
                        is EnrollCourseResult.Success -> call.respond(HttpStatusCode.OK, result.enrollment)
                        is EnrollCourseResult.CourseNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                        is EnrollCourseResult.CourseNotPublished -> call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Course is not published for enrollment"))
                        null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Enrollment failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to enroll in course: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error enrolling in course"))
                }
            }

            // GET /api/v1/courses/{courseId}/units
            get("/{courseId}/units") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }
                val courseIdParam = call.parameters["courseId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@get
                }
                val courseId = UUID.fromString(courseIdParam)
                try {
                    @Suppress("UNCHECKED_CAST")
                    val result = runTransaction(tenantContext) { conn ->
                        if (!courseRepository.courseExistsInTenant(conn, courseId, tenantContext.orgId)) null
                        else courseRepository.getCourseUnits(conn, courseId, tenantContext.orgId)
                    } as? List<CourseUnitDto>
                    if (result == null) {
                        call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                    } else {
                        call.respond(HttpStatusCode.OK, result)
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch course units: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching units"))
                }
            }

            // POST /api/v1/courses/{courseId}/units
            requireRole(EnterpriseRole.TEACHER, EnterpriseRole.ORG_ADMIN, EnterpriseRole.PRINCIPAL, EnterpriseRole.SUPER_ADMIN) {
                post("/{courseId}/units") {
                    val tenantContext = call.attributes.getOrNull(TenantContextKey)
                    if (tenantContext == null) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                        return@post
                    }
                    if (!courseRepository.supportsGlobalCurriculum) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponseDto(503, "Global curriculum units require schema V18"))
                        return@post
                    }
                    val courseIdParam = call.parameters["courseId"]
                    if (!isUUID(courseIdParam)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                        return@post
                    }
                    val request = try {
                        call.receiveNullable<CreateCourseUnitRequestDto>()
                    } catch (_: Exception) {
                        null
                    }
                    if (request == null || request.titleAr.isBlank()) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Unit titleAr is required"))
                        return@post
                    }
                    val courseId = UUID.fromString(courseIdParam)
                    try {
                        val result = runTransaction(tenantContext) { conn ->
                            courseRepository.createCourseUnit(conn, courseId, tenantContext.orgId, request)
                        } as? CreateUnitResult
                        when (result) {
                            is CreateUnitResult.Success -> call.respond(HttpStatusCode.Created, result.unit)
                            is CreateUnitResult.CourseNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                            null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Failed to create unit"))
                        }
                    } catch (e: Exception) {
                        logger.error("Failed to create unit: ${e.javaClass.simpleName}")
                        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error creating unit"))
                    }
                }
            }

            // POST /api/v1/courses/{courseId}/bookmark - Tenant-safe toggle bookmark
            post("/{courseId}/bookmark") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@post
                }
                val courseIdParam = call.parameters["courseId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@post
                }
                val courseId = UUID.fromString(courseIdParam)

                try {
                    val result = runTransaction(tenantContext) { conn ->
                        courseRepository.toggleCourseBookmark(conn, courseId, tenantContext.userId, tenantContext.orgId)
                    } as? BookmarkActionResponseDto

                    if (result != null) {
                        call.respond(HttpStatusCode.OK, result)
                    } else {
                        call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to bookmark course: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error"))
                }
            }

            // POST /api/v1/courses/{courseId}/resume - Tenant-safe save learning position
            post("/{courseId}/resume") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@post
                }
                val courseIdParam = call.parameters["courseId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@post
                }
                val courseId = UUID.fromString(courseIdParam)
                val req = try {
                    call.receiveNullable<SaveResumeRequestDto>()
                } catch (_: Exception) {
                    null
                }

                if (req == null || req.lastLessonId.isBlank() || req.lastPositionSeconds < 0) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Valid lastLessonId and non-negative lastPositionSeconds required"))
                    return@post
                }

                try {
                    val saved = runTransaction(tenantContext) { conn ->
                        courseRepository.saveLearningResume(conn, courseId, tenantContext.userId, req, tenantContext.orgId)
                    } as? Boolean ?: false

                    if (saved) {
                        call.respond(HttpStatusCode.OK, mapOf("success" to true))
                    } else {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course or lesson reference"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to save resume: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error"))
                }
            }

            // GET /api/v1/courses/{courseId}/resume
            get("/{courseId}/resume") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }
                val courseIdParam = call.parameters["courseId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@get
                }
                val courseId = UUID.fromString(courseIdParam)

                try {
                    val resume = runTransaction(tenantContext) { conn ->
                        courseRepository.getLearningResume(conn, courseId, tenantContext.userId, tenantContext.orgId)
                    } as? LearningResumeDto

                    if (resume != null) {
                        call.respond(HttpStatusCode.OK, resume)
                    } else {
                        call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "No resume position found for this course"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch resume: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error"))
                }
            }

            // GET /api/v1/courses/{courseId}/lessons
            get("/{courseId}/lessons") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }
                val courseIdParam = call.parameters["courseId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@get
                }
                val courseId = UUID.fromString(courseIdParam)

                try {
                    @Suppress("UNCHECKED_CAST")
                    val result = runTransaction(tenantContext) { conn ->
                        if (!courseRepository.courseExistsInTenant(conn, courseId, tenantContext.orgId)) null
                        else courseRepository.getLessonsForCourse(conn, courseId, tenantContext.orgId, tenantContext.userId)
                    } as? List<LessonResponseDto>

                    if (result == null) {
                        call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                    } else {
                        call.respond(HttpStatusCode.OK, result)
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch lessons: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching lessons"))
                }
            }

            // GET /api/v1/courses/{courseId}/lessons/{lessonId}
            get("/{courseId}/lessons/{lessonId}") {
                val tenantContext = call.attributes.getOrNull(TenantContextKey)
                if (tenantContext == null) {
                    call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                    return@get
                }
                val courseIdParam = call.parameters["courseId"]
                val lessonIdParam = call.parameters["lessonId"]
                if (!isUUID(courseIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                    return@get
                }
                if (!isUUID(lessonIdParam)) {
                    call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid lesson ID format"))
                    return@get
                }

                val courseId = UUID.fromString(courseIdParam)
                val lessonId = UUID.fromString(lessonIdParam)

                try {
                    val result = runTransaction(tenantContext) { conn ->
                        courseRepository.getLesson(conn, courseId, lessonId, tenantContext.orgId, tenantContext.userId)
                    } as? GetLessonResult

                    when (result) {
                        is GetLessonResult.Success -> call.respond(HttpStatusCode.OK, result.lesson)
                        is GetLessonResult.CourseNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                        is GetLessonResult.LessonNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Lesson not found"))
                        null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Transaction execution failed"))
                    }
                } catch (e: Exception) {
                    logger.error("Failed to fetch lesson: ${e.javaClass.simpleName}")
                    call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error fetching lesson"))
                }
            }

            // POST /api/v1/courses/{courseId}/lessons
            requireRole(EnterpriseRole.TEACHER, EnterpriseRole.ORG_ADMIN, EnterpriseRole.PRINCIPAL, EnterpriseRole.SUPER_ADMIN) {
                post("/{courseId}/lessons") {
                    val tenantContext = call.attributes.getOrNull(TenantContextKey)
                    if (tenantContext == null) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                        return@post
                    }
                    val courseIdParam = call.parameters["courseId"]
                    if (!isUUID(courseIdParam)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid course ID format"))
                        return@post
                    }
                    val courseId = UUID.fromString(courseIdParam)
                    val request = try {
                        call.receiveNullable<CreateLessonRequestDto>()
                    } catch (_: Exception) {
                        null
                    }
                    if (request == null || request.title.isBlank()) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Lesson title is required and cannot be blank"))
                        return@post
                    }
                    if (!CourseValidation.isSafeHttpUrl(request.audioUrl) ||
                        !CourseValidation.isSafeHttpUrl(request.videoUrl) ||
                        !CourseValidation.isSafeHttpUrl(request.sourceUrl)
                    ) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid URL scheme; only http/https allowed"))
                        return@post
                    }
                    val reqLessonType = request.lessonType?.trim()?.uppercase()
                    if (reqLessonType != null && reqLessonType !in CourseValidation.VALID_LESSON_TYPES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid lessonType"))
                        return@post
                    }

                    try {
                        val result = runTransaction(tenantContext) { conn ->
                            courseRepository.createLesson(conn, courseId, tenantContext.orgId, request)
                        } as? CreateLessonResult

                        when (result) {
                            is CreateLessonResult.Success -> call.respond(HttpStatusCode.Created, result.lesson)
                            is CreateLessonResult.CourseNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                            is CreateLessonResult.InvalidUnit -> call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid unitId for this course"))
                            null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Failed to create lesson"))
                        }
                    } catch (e: Exception) {
                        logger.error("Failed to create lesson: ${e.javaClass.simpleName}")
                        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error creating lesson"))
                    }
                }

                // PUT /api/v1/courses/{courseId}/lessons/{lessonId}
                put("/{courseId}/lessons/{lessonId}") {
                    val tenantContext = call.attributes.getOrNull(TenantContextKey)
                    if (tenantContext == null) {
                        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
                        return@put
                    }
                    if (!courseRepository.supportsGlobalCurriculum) {
                        call.respond(HttpStatusCode.ServiceUnavailable, ErrorResponseDto(503, "Lesson updates require schema V18"))
                        return@put
                    }
                    val courseIdParam = call.parameters["courseId"]
                    val lessonIdParam = call.parameters["lessonId"]
                    if (!isUUID(courseIdParam) || !isUUID(lessonIdParam)) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid courseId or lessonId format"))
                        return@put
                    }
                    val request = try {
                        call.receiveNullable<UpdateLessonRequestDto>()
                    } catch (_: Exception) {
                        null
                    }
                    if (request == null) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid request body"))
                        return@put
                    }
                    if (!CourseValidation.isSafeHttpUrl(request.audioUrl) ||
                        !CourseValidation.isSafeHttpUrl(request.videoUrl) ||
                        !CourseValidation.isSafeHttpUrl(request.sourceUrl)
                    ) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid URL scheme; only http/https allowed"))
                        return@put
                    }
                    val reqLessonType = request.lessonType?.trim()?.uppercase()
                    if (reqLessonType != null && reqLessonType !in CourseValidation.VALID_LESSON_TYPES) {
                        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid lessonType"))
                        return@put
                    }

                    val courseId = UUID.fromString(courseIdParam)
                    val lessonId = UUID.fromString(lessonIdParam)
                    try {
                        val result = runTransaction(tenantContext) { conn ->
                            courseRepository.updateLesson(conn, courseId, lessonId, tenantContext.orgId, request)
                        } as? UpdateLessonResult
                        when (result) {
                            is UpdateLessonResult.Success -> call.respond(HttpStatusCode.OK, result.lesson)
                            is UpdateLessonResult.CourseNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
                            is UpdateLessonResult.LessonNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Lesson not found"))
                            is UpdateLessonResult.InvalidUnit -> call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid unitId for this course"))
                            null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Failed to update lesson"))
                        }
                    } catch (e: Exception) {
                        logger.error("Failed to update lesson: ${e.javaClass.simpleName}")
                        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error updating lesson"))
                    }
                }
            }

            // POST /api/v1/courses/{courseId}/lessons/{lessonId}/complete
            // POST /api/v1/courses/{courseId}/lessons/{lessonId}/progress
            requireRole(EnterpriseRole.STUDENT) {
                post("/{courseId}/lessons/{lessonId}/complete") {
                    handleLessonCompletion(call, runTransaction, courseRepository)
                }
                post("/{courseId}/lessons/{lessonId}/progress") {
                    handleLessonCompletion(call, runTransaction, courseRepository)
                }
            }
        }
    }
}

private suspend fun handleLessonCompletion(
    call: ApplicationCall,
    runTransaction: suspend (TenantContext, suspend (Connection) -> Any?) -> Any?,
    courseRepository: CourseRepository
) {
    val tenantContext = call.attributes.getOrNull(TenantContextKey)
    if (tenantContext == null) {
        call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "Tenant context missing"))
        return
    }

    val courseIdParam = call.parameters["courseId"]
    val lessonIdParam = call.parameters["lessonId"]
    if (!isUUID(courseIdParam) || !isUUID(lessonIdParam)) {
        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Invalid UUID format for courseId or lessonId"))
        return
    }

    val courseId = UUID.fromString(courseIdParam)
    val lessonId = UUID.fromString(lessonIdParam)

    val completionEndpoint = call.request.local.uri.substringBefore('?').endsWith("/complete")
    val reqDto = if (completionEndpoint &&
        (call.request.headers[io.ktor.http.HttpHeaders.ContentLength] == "0" ||
            call.request.headers[io.ktor.http.HttpHeaders.ContentType] == null)) null
    else try {
        call.receive<CompleteLessonRequestDto>()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        call.respond(HttpStatusCode.BadRequest)
        return
    }

    if (reqDto?.score != null && reqDto.score < 0) {
        call.respond(HttpStatusCode.BadRequest, ErrorResponseDto(400, "Score cannot be negative"))
        return
    }

    val completed = reqDto?.completed ?: completionEndpoint
    val fraction = reqDto?.fraction ?: if (completed) 1.0 else 0.0
    if ((!completionEndpoint && reqDto?.completed == null) ||
        fraction !in 0.0..1.0 || completed != (fraction == 1.0)) {
        call.respond(HttpStatusCode.BadRequest)
        return
    }

    try {
        val result = runTransaction(tenantContext) { conn ->
            courseRepository.completeLesson(
                conn = conn,
                courseId = courseId,
                lessonId = lessonId,
                tenantId = tenantContext.orgId,
                userId = tenantContext.userId,
                fraction = fraction
            )
        } as? CompleteLessonResult

        when (result) {
            is CompleteLessonResult.Success -> call.respond(HttpStatusCode.OK, result.completion)
            is CompleteLessonResult.CourseNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Course not found"))
            is CompleteLessonResult.LessonNotFound -> call.respond(HttpStatusCode.NotFound, ErrorResponseDto(404, "Lesson not found"))
            is CompleteLessonResult.NotEnrolled -> call.respond(HttpStatusCode.Forbidden, ErrorResponseDto(403, "User is not enrolled in this course"))
            null -> call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Transaction execution failed"))
        }
    } catch (e: Exception) {
        logger.error("Failed to complete lesson: ${e.javaClass.simpleName}")
        call.respond(HttpStatusCode.InternalServerError, ErrorResponseDto(500, "Internal server error completing lesson"))
    }
}
