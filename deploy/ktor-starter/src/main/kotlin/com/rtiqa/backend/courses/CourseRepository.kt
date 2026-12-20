package com.rtiqa.backend.courses

import java.sql.Connection
import java.sql.ResultSet
import java.util.UUID

class CourseRepository(
    private val localized: Boolean = false,
    private val extendedCatalog: Boolean = localized
) {
    private val courseSource = if (localized) "localized_courses" else "courses"
    private val pathSource = if (localized) "localized_learning_paths" else "learning_paths"
    private val skillSource = if (localized) "localized_skills_mastery" else "skills_mastery"
    private val lessonSource = if (localized) "localized_lessons" else "lessons"

    val supportsGlobalCurriculum: Boolean
        get() = extendedCatalog

    fun getCoursesForTenant(
        conn: Connection,
        tenantId: UUID,
        userId: UUID,
        category: String? = null,
        filters: CourseFilterParams = CourseFilterParams(category = category)
    ): List<CourseResponseDto> {
        if (!extendedCatalog) {
            return getLegacyCoursesForTenant(conn, tenantId, userId, filters.category ?: category)
        }

        val where = mutableListOf("c.organization_id = ?")
        val params = mutableListOf<Any>(tenantId)

        if (!filters.includeDrafts) {
            where += "c.content_status = 'PUBLISHED'"
        }
        val effectiveCategory = filters.category ?: category
        if (!effectiveCategory.isNullOrBlank() && effectiveCategory != "الكل" && !effectiveCategory.equals("ALL", true)) {
            where += "c.category = ?"
            params += effectiveCategory.trim()
        }
        if (!filters.programType.isNullOrBlank() && !filters.programType.equals("ALL", true)) {
            where += "c.program_type = ?"
            params += filters.programType.trim().uppercase()
        }
        if (!filters.countryCode.isNullOrBlank()) {
            where += "c.country_code = ?"
            params += filters.countryCode.trim().uppercase()
        }
        if (!filters.educationSystem.isNullOrBlank()) {
            where += "c.education_system = ?"
            params += filters.educationSystem.trim()
        }
        if (!filters.stage.isNullOrBlank()) {
            where += "c.stage = ?"
            params += filters.stage.trim()
        }
        if (!filters.gradeLevel.isNullOrBlank()) {
            where += "c.grade_level = ?"
            params += filters.gradeLevel.trim()
        }
        if (!filters.semester.isNullOrBlank()) {
            where += "c.semester = ?"
            params += filters.semester.trim()
        }
        if (!filters.ageGroup.isNullOrBlank() && !filters.ageGroup.equals("ALL", true)) {
            where += "(c.target_age_group = ? OR c.target_age_group = 'ALL')"
            params += filters.ageGroup.trim().uppercase()
        }
        if (!filters.discipline.isNullOrBlank() && !filters.discipline.equals("ALL", true)) {
            where += "c.discipline = ?"
            params += filters.discipline.trim().uppercase()
        }
        if (!filters.language.isNullOrBlank()) {
            where += "LOWER(c.language_code) = LOWER(?)"
            params += filters.language.trim()
        }
        if (filters.bookmarkedOnly) {
            where += "b.id IS NOT NULL"
        }
        if (!filters.search.isNullOrBlank()) {
            val pattern = "%${filters.search.trim().lowercase()}%"
            where += "(LOWER(c.title) LIKE ? OR LOWER(COALESCE(c.title_en, '')) LIKE ? OR LOWER(COALESCE(c.description, '')) LIKE ?)"
            params += pattern
            params += pattern
            params += pattern
        }

        val sql = """
            SELECT
                c.id, c.title, c.description, c.category, c.level, c.duration_minutes, c.icon_url,
                c.title_en, c.description_en, c.target_age_group, c.discipline, c.content_status,
                c.is_offline_downloadable, c.program_type, c.country_code, c.education_system,
                c.stage, c.grade_level, c.semester, c.language_code, c.license_type,
                c.source_attribution, c.source_url, c.verification_status, c.curriculum_framework_id,
                COUNT(DISTINCT l.id) AS total_lessons,
                COALESCE(e.completed_lessons, 0) AS completed_lessons,
                COALESCE(e.progress_percent, 0.0) AS progress_percent,
                (e.id IS NOT NULL AND e.status NOT IN ('dropped', 'suspended')) AS is_enrolled,
                (b.id IS NOT NULL) AS is_bookmarked
            FROM $courseSource c
            LEFT JOIN lessons l ON l.course_id = c.id
            LEFT JOIN enrollments e ON e.course_id = c.id AND e.user_id = ?
            LEFT JOIN course_bookmarks b ON b.course_id = c.id AND b.user_id = ?
            WHERE ${where.joinToString(" AND ")}
            GROUP BY
                c.id, c.title, c.description, c.category, c.level, c.duration_minutes, c.icon_url,
                c.title_en, c.description_en, c.target_age_group, c.discipline, c.content_status,
                c.is_offline_downloadable, c.program_type, c.country_code, c.education_system,
                c.stage, c.grade_level, c.semester, c.language_code, c.license_type,
                c.source_attribution, c.source_url, c.verification_status, c.curriculum_framework_id,
                c.created_at, e.id, e.status, e.completed_lessons, e.progress_percent, b.id
            ORDER BY c.created_at ASC, c.id ASC
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, userId)
            stmt.setObject(idx++, userId)
            for (p in params) {
                if (p is UUID) stmt.setObject(idx++, p) else stmt.setString(idx++, p.toString())
            }
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<CourseResponseDto>()
                while (rs.next()) {
                    list.add(rs.toExtendedCourseDto())
                }
                return list
            }
        }
    }

    private fun getLegacyCoursesForTenant(
        conn: Connection,
        tenantId: UUID,
        userId: UUID,
        category: String?
    ): List<CourseResponseDto> {
        val hasCategory = !category.isNullOrBlank()
        val sql = if (hasCategory) {
            """
                SELECT c.id, c.title, c.description, c.category, c.level,
                       COUNT(DISTINCT l.id) AS total_lessons,
                       COALESCE(e.completed_lessons, 0) AS completed_lessons,
                       COALESCE(e.progress_percent, 0.0) AS progress_percent
                FROM $courseSource c
                LEFT JOIN lessons l ON l.course_id = c.id
                LEFT JOIN enrollments e ON e.course_id = c.id AND e.user_id = ?
                WHERE c.organization_id = ? AND c.category = ?
                GROUP BY c.id, c.title, c.description, c.category, c.level, c.created_at, e.completed_lessons, e.progress_percent
                ORDER BY c.created_at ASC, c.id ASC
            """.trimIndent()
        } else {
            """
                SELECT c.id, c.title, c.description, c.category, c.level,
                       COUNT(DISTINCT l.id) AS total_lessons,
                       COALESCE(e.completed_lessons, 0) AS completed_lessons,
                       COALESCE(e.progress_percent, 0.0) AS progress_percent
                FROM $courseSource c
                LEFT JOIN lessons l ON l.course_id = c.id
                LEFT JOIN enrollments e ON e.course_id = c.id AND e.user_id = ?
                WHERE c.organization_id = ?
                GROUP BY c.id, c.title, c.description, c.category, c.level, c.created_at, e.completed_lessons, e.progress_percent
                ORDER BY c.created_at ASC, c.id ASC
            """.trimIndent()
        }

        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, userId)
            stmt.setObject(idx++, tenantId)
            if (hasCategory) stmt.setString(idx++, category)
            stmt.executeQuery().use { rs ->
                val courses = mutableListOf<CourseResponseDto>()
                while (rs.next()) {
                    courses.add(
                        CourseResponseDto(
                            id = rs.getString("id"),
                            title = rs.getString("title") ?: "",
                            description = rs.getString("description") ?: "",
                            category = rs.getString("category") ?: "عام",
                            difficulty = rs.getString("level") ?: "مبتدئ",
                            totalModules = rs.getInt("total_lessons"),
                            completedModules = rs.getInt("completed_lessons"),
                            progressPercent = rs.getFloat("progress_percent")
                        )
                    )
                }
                return courses
            }
        }
    }

    fun getCourseById(conn: Connection, courseId: UUID, tenantId: UUID, userId: UUID): CourseResponseDto? {
        if (!extendedCatalog) {
            return getLegacyCourseById(conn, courseId, tenantId, userId)
        }

        val sql = """
            SELECT
                c.id, c.title, c.description, c.category, c.level, c.duration_minutes, c.icon_url,
                c.title_en, c.description_en, c.target_age_group, c.discipline, c.content_status,
                c.is_offline_downloadable, c.program_type, c.country_code, c.education_system,
                c.stage, c.grade_level, c.semester, c.language_code, c.license_type,
                c.source_attribution, c.source_url, c.verification_status, c.curriculum_framework_id,
                COUNT(DISTINCT l.id) AS total_lessons,
                COALESCE(e.completed_lessons, 0) AS completed_lessons,
                COALESCE(e.progress_percent, 0.0) AS progress_percent,
                (e.id IS NOT NULL AND e.status NOT IN ('dropped', 'suspended')) AS is_enrolled,
                (b.id IS NOT NULL) AS is_bookmarked
            FROM $courseSource c
            LEFT JOIN lessons l ON l.course_id = c.id
            LEFT JOIN enrollments e ON e.course_id = c.id AND e.user_id = ?
            LEFT JOIN course_bookmarks b ON b.course_id = c.id AND b.user_id = ?
            WHERE c.id = ? AND c.organization_id = ?
            GROUP BY
                c.id, c.title, c.description, c.category, c.level, c.duration_minutes, c.icon_url,
                c.title_en, c.description_en, c.target_age_group, c.discipline, c.content_status,
                c.is_offline_downloadable, c.program_type, c.country_code, c.education_system,
                c.stage, c.grade_level, c.semester, c.language_code, c.license_type,
                c.source_attribution, c.source_url, c.verification_status, c.curriculum_framework_id,
                c.created_at, e.id, e.status, e.completed_lessons, e.progress_percent, b.id
        """.trimIndent()

        val course = conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, userId)
            stmt.setObject(3, courseId)
            stmt.setObject(4, tenantId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) rs.toExtendedCourseDto() else null
            }
        } ?: return null

        val units = getCourseUnits(conn, courseId, tenantId)
        return course.copy(units = units)
    }

    private fun getLegacyCourseById(conn: Connection, courseId: UUID, tenantId: UUID, userId: UUID): CourseResponseDto? {
        val sql = """
            SELECT c.id, c.title, c.description, c.category, c.level,
                   COUNT(DISTINCT l.id) AS total_lessons,
                   COALESCE(e.completed_lessons, 0) AS completed_lessons,
                   COALESCE(e.progress_percent, 0.0) AS progress_percent
            FROM $courseSource c
            LEFT JOIN lessons l ON l.course_id = c.id
            LEFT JOIN enrollments e ON e.course_id = c.id AND e.user_id = ?
            WHERE c.id = ? AND c.organization_id = ?
            GROUP BY c.id, c.title, c.description, c.category, c.level, c.created_at, e.completed_lessons, e.progress_percent
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, courseId)
            stmt.setObject(3, tenantId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    return CourseResponseDto(
                        id = rs.getString("id"),
                        title = rs.getString("title") ?: "",
                        description = rs.getString("description") ?: "",
                        category = rs.getString("category") ?: "عام",
                        difficulty = rs.getString("level") ?: "مبتدئ",
                        totalModules = rs.getInt("total_lessons"),
                        completedModules = rs.getInt("completed_lessons"),
                        progressPercent = rs.getFloat("progress_percent")
                    )
                }
                return null
            }
        }
    }

    fun courseExistsInTenant(conn: Connection, courseId: UUID, tenantId: UUID): Boolean {
        val sql = "SELECT 1 FROM courses WHERE id = ? AND organization_id = ?"
        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, courseId)
            stmt.setObject(2, tenantId)
            stmt.executeQuery().use { rs -> return rs.next() }
        }
    }

    fun getCurriculumFrameworks(
        conn: Connection,
        programType: String? = null,
        countryCode: String? = null,
        tenantId: UUID? = null
    ): List<CurriculumFrameworkDto> {
        if (!extendedCatalog) return emptyList()
        val where = mutableListOf("1 = 1")
        val params = mutableListOf<String>()
        if (!programType.isNullOrBlank() && !programType.equals("ALL", true)) {
            where += "f.program_type = ?"
            params += programType.trim().uppercase()
        }
        if (!countryCode.isNullOrBlank()) {
            where += "f.country_code = ?"
            params += countryCode.trim().uppercase()
        }

        val countJoin = if (tenantId != null) {
            "LEFT JOIN courses c ON c.curriculum_framework_id = f.id AND c.organization_id = ? AND c.content_status = 'PUBLISHED'"
        } else {
            "LEFT JOIN courses c ON c.curriculum_framework_id = f.id AND c.content_status = 'PUBLISHED'"
        }

        val sql = """
            SELECT
                f.id, f.code, f.country_code, f.education_system, f.program_type, f.stage,
                f.grade_level, f.semester, f.language_code, f.title_ar, f.title_en,
                f.description_ar, f.description_en, f.availability_status, f.license_type,
                f.source_attribution, f.source_url, f.verification_status,
                COUNT(DISTINCT c.id) AS published_courses_count
            FROM curriculum_frameworks f
            $countJoin
            WHERE ${where.joinToString(" AND ")}
            GROUP BY
                f.id, f.code, f.country_code, f.education_system, f.program_type, f.stage,
                f.grade_level, f.semester, f.language_code, f.title_ar, f.title_en,
                f.description_ar, f.description_en, f.availability_status, f.license_type,
                f.source_attribution, f.source_url, f.verification_status, f.sort_order
            ORDER BY f.sort_order ASC, f.title_en ASC
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            if (tenantId != null) stmt.setObject(idx++, tenantId)
            for (p in params) stmt.setString(idx++, p)
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<CurriculumFrameworkDto>()
                while (rs.next()) {
                    val count = rs.getInt("published_courses_count")
                    val dbStatus = rs.getString("availability_status") ?: "COMING_SOON"
                    // Never mark a framework AVAILABLE when zero published courses exist in tenant
                    val honestStatus = if (count > 0 && dbStatus == "AVAILABLE") "AVAILABLE"
                    else if (count > 0) "AVAILABLE"
                    else if (dbStatus == "IN_REVIEW") "IN_REVIEW"
                    else "COMING_SOON"
                    list.add(
                        CurriculumFrameworkDto(
                            id = rs.getObject("id").toString(),
                            code = rs.getString("code") ?: "",
                            countryCode = rs.getString("country_code"),
                            educationSystem = rs.getString("education_system") ?: "",
                            programType = rs.getString("program_type") ?: "SELF_PACED",
                            stage = rs.getString("stage") ?: "ALL",
                            gradeLevel = rs.getString("grade_level"),
                            semester = rs.getString("semester"),
                            languageCode = rs.getString("language_code") ?: "ar",
                            titleAr = rs.getString("title_ar") ?: "",
                            titleEn = rs.getString("title_en") ?: "",
                            descriptionAr = rs.getString("description_ar") ?: "",
                            descriptionEn = rs.getString("description_en") ?: "",
                            availabilityStatus = honestStatus,
                            licenseType = rs.getString("license_type"),
                            sourceAttribution = rs.getString("source_attribution"),
                            sourceUrl = rs.getString("source_url"),
                            verificationStatus = rs.getString("verification_status") ?: "UNVERIFIED",
                            publishedCoursesCount = count
                        )
                    )
                }
                return list
            }
        }
    }

    private fun validateCurriculumFrameworkExists(conn: Connection, rawId: String): UUID {
        val trimmed = rawId.trim()
        if (!com.rtiqa.backend.auth.isUUID(trimmed)) {
            throw InvalidCurriculumFrameworkException("Invalid curriculumFrameworkId UUID format")
        }
        val uuid = UUID.fromString(trimmed)
        val exists = conn.prepareStatement("SELECT 1 FROM curriculum_frameworks WHERE id = ?").use { stmt ->
            stmt.setObject(1, uuid)
            stmt.executeQuery().use { it.next() }
        }
        if (!exists) {
            throw InvalidCurriculumFrameworkException("Referenced curriculum framework does not exist")
        }
        return uuid
    }

    private fun countPublishedCoursesForFramework(conn: Connection, frameworkId: UUID, tenantId: UUID?): Int {
        val sql = if (tenantId != null) {
            "SELECT COUNT(DISTINCT id) FROM courses WHERE curriculum_framework_id = ? AND organization_id = ? AND content_status = 'PUBLISHED'"
        } else {
            "SELECT COUNT(DISTINCT id) FROM courses WHERE curriculum_framework_id = ? AND content_status = 'PUBLISHED'"
        }
        return conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, frameworkId)
            if (tenantId != null) stmt.setObject(2, tenantId)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }
    }

    private fun resolveHonestAvailability(publishedCount: Int, requestedStatus: String): String = when {
        publishedCount > 0 -> "AVAILABLE"
        requestedStatus == "IN_REVIEW" -> "IN_REVIEW"
        else -> "COMING_SOON"
    }

    fun createCurriculumFramework(
        conn: Connection,
        request: CreateCurriculumFrameworkRequestDto,
        tenantId: UUID? = null,
        frameworkId: UUID = UUID.randomUUID()
    ): CreateFrameworkResult {
        if (!extendedCatalog) {
            throw IllegalStateException("Extended catalog schema is required to manage curriculum frameworks")
        }
        val code = request.code.trim().uppercase()
        val duplicate = conn.prepareStatement("SELECT 1 FROM curriculum_frameworks WHERE code = ?").use { stmt ->
            stmt.setString(1, code)
            stmt.executeQuery().use { it.next() }
        }
        if (duplicate) return CreateFrameworkResult.DuplicateCode

        val countryCode = CourseValidation.normalizeCountryCode(request.countryCode)
        val educationSystem = request.educationSystem.trim()
        val programType = request.programType.trim().uppercase()
        val stage = request.stage.trim()
        val gradeLevel = request.gradeLevel?.trim()?.ifBlank { null }
        val semester = request.semester?.trim()?.ifBlank { null }
        val languageCode = request.languageCode.trim().lowercase().ifBlank { "ar" }
        val titleAr = request.titleAr.trim()
        val titleEn = request.titleEn.trim()
        val descriptionAr = request.descriptionAr?.trim() ?: ""
        val descriptionEn = request.descriptionEn?.trim() ?: ""
        val requestedAvailability = request.availabilityStatus.trim().uppercase()
            .takeIf { it in CourseValidation.VALID_AVAILABILITY_STATUSES } ?: "COMING_SOON"
        val honestAvailability = resolveHonestAvailability(0, requestedAvailability)
        val licenseType = request.licenseType?.trim()?.ifBlank { null }
        val sourceAttribution = request.sourceAttribution?.trim()?.ifBlank { null }
        val sourceUrl = request.sourceUrl?.trim()?.ifBlank { null }
        val verificationStatus = request.verificationStatus.trim().uppercase()
            .takeIf { it in CourseValidation.VALID_VERIFICATION_STATUSES } ?: "UNVERIFIED"
        val sortOrder = request.sortOrder.coerceAtLeast(0)

        conn.prepareStatement(
            """
            INSERT INTO curriculum_frameworks (
                id, code, country_code, education_system, program_type, stage, grade_level, semester,
                language_code, title_ar, title_en, description_ar, description_en,
                availability_status, license_type, source_attribution, source_url, verification_status,
                sort_order, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
            """.trimIndent()
        ).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, frameworkId)
            stmt.setString(idx++, code)
            stmt.setString(idx++, countryCode)
            stmt.setString(idx++, educationSystem)
            stmt.setString(idx++, programType)
            stmt.setString(idx++, stage)
            stmt.setString(idx++, gradeLevel)
            stmt.setString(idx++, semester)
            stmt.setString(idx++, languageCode)
            stmt.setString(idx++, titleAr)
            stmt.setString(idx++, titleEn)
            stmt.setString(idx++, descriptionAr)
            stmt.setString(idx++, descriptionEn)
            stmt.setString(idx++, honestAvailability)
            stmt.setString(idx++, licenseType)
            stmt.setString(idx++, sourceAttribution)
            stmt.setString(idx++, sourceUrl)
            stmt.setString(idx++, verificationStatus)
            stmt.setInt(idx++, sortOrder)
            stmt.executeUpdate()
        }

        return CreateFrameworkResult.Success(
            CurriculumFrameworkDto(
                id = frameworkId.toString(),
                code = code,
                countryCode = countryCode,
                educationSystem = educationSystem,
                programType = programType,
                stage = stage,
                gradeLevel = gradeLevel,
                semester = semester,
                languageCode = languageCode,
                titleAr = titleAr,
                titleEn = titleEn,
                descriptionAr = descriptionAr,
                descriptionEn = descriptionEn,
                availabilityStatus = honestAvailability,
                licenseType = licenseType,
                sourceAttribution = sourceAttribution,
                sourceUrl = sourceUrl,
                verificationStatus = verificationStatus,
                publishedCoursesCount = 0
            )
        )
    }

    fun updateCurriculumFramework(
        conn: Connection,
        frameworkId: UUID,
        request: UpdateCurriculumFrameworkRequestDto,
        tenantId: UUID? = null
    ): UpdateFrameworkResult {
        if (!extendedCatalog) {
            throw IllegalStateException("Extended catalog schema is required to manage curriculum frameworks")
        }
        val exists = conn.prepareStatement("SELECT 1 FROM curriculum_frameworks WHERE id = ?").use { stmt ->
            stmt.setObject(1, frameworkId)
            stmt.executeQuery().use { it.next() }
        }
        if (!exists) return UpdateFrameworkResult.NotFound

        val sets = mutableListOf<String>()
        val params = mutableListOf<Any?>()
        fun addStr(col: String, value: String?) {
            if (value != null) {
                sets += "$col = ?"
                params += value.trim().ifBlank { null }
            }
        }
        if (request.countryCode != null) {
            sets += "country_code = ?"
            params += CourseValidation.normalizeCountryCode(request.countryCode)
        }
        if (!request.educationSystem.isNullOrBlank()) {
            sets += "education_system = ?"
            params += request.educationSystem.trim()
        }
        request.programType?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_PROGRAM_TYPES }?.let {
            sets += "program_type = ?"
            params += it
        }
        if (!request.stage.isNullOrBlank()) {
            sets += "stage = ?"
            params += request.stage.trim()
        }
        addStr("grade_level", request.gradeLevel)
        addStr("semester", request.semester)
        request.languageCode?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let {
            sets += "language_code = ?"
            params += it
        }
        if (!request.titleAr.isNullOrBlank()) {
            sets += "title_ar = ?"
            params += request.titleAr.trim()
        }
        if (!request.titleEn.isNullOrBlank()) {
            sets += "title_en = ?"
            params += request.titleEn.trim()
        }
        if (request.descriptionAr != null) {
            sets += "description_ar = ?"
            params += request.descriptionAr.trim()
        }
        if (request.descriptionEn != null) {
            sets += "description_en = ?"
            params += request.descriptionEn.trim()
        }
        request.availabilityStatus?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_AVAILABILITY_STATUSES }?.let {
            sets += "availability_status = ?"
            params += it
        }
        addStr("license_type", request.licenseType)
        addStr("source_attribution", request.sourceAttribution)
        addStr("source_url", request.sourceUrl)
        request.verificationStatus?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_VERIFICATION_STATUSES }?.let {
            sets += "verification_status = ?"
            params += it
        }
        if (request.sortOrder != null && request.sortOrder >= 0) {
            sets += "sort_order = ?"
            params += request.sortOrder
        }

        if (sets.isNotEmpty()) {
            sets += "updated_at = NOW()"
            val sql = "UPDATE curriculum_frameworks SET ${sets.joinToString(", ")} WHERE id = ?"
            conn.prepareStatement(sql).use { stmt ->
                var idx = 1
                for (p in params) {
                    when (p) {
                        is Int -> stmt.setInt(idx++, p)
                        null -> stmt.setObject(idx++, null)
                        else -> stmt.setString(idx++, p.toString())
                    }
                }
                stmt.setObject(idx, frameworkId)
                stmt.executeUpdate()
            }
        }

        val publishedCount = countPublishedCoursesForFramework(conn, frameworkId, tenantId)
        val sql = """
            SELECT id, code, country_code, education_system, program_type, stage, grade_level, semester,
                   language_code, title_ar, title_en, description_ar, description_en,
                   availability_status, license_type, source_attribution, source_url, verification_status
            FROM curriculum_frameworks
            WHERE id = ?
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, frameworkId)
            stmt.executeQuery().use { rs ->
                if (!rs.next()) return UpdateFrameworkResult.NotFound
                val dbStatus = rs.getString("availability_status") ?: "COMING_SOON"
                return UpdateFrameworkResult.Success(
                    CurriculumFrameworkDto(
                        id = rs.getObject("id").toString(),
                        code = rs.getString("code") ?: "",
                        countryCode = rs.getString("country_code"),
                        educationSystem = rs.getString("education_system") ?: "",
                        programType = rs.getString("program_type") ?: "SELF_PACED",
                        stage = rs.getString("stage") ?: "ALL",
                        gradeLevel = rs.getString("grade_level"),
                        semester = rs.getString("semester"),
                        languageCode = rs.getString("language_code") ?: "ar",
                        titleAr = rs.getString("title_ar") ?: "",
                        titleEn = rs.getString("title_en") ?: "",
                        descriptionAr = rs.getString("description_ar") ?: "",
                        descriptionEn = rs.getString("description_en") ?: "",
                        availabilityStatus = resolveHonestAvailability(publishedCount, dbStatus),
                        licenseType = rs.getString("license_type"),
                        sourceAttribution = rs.getString("source_attribution"),
                        sourceUrl = rs.getString("source_url"),
                        verificationStatus = rs.getString("verification_status") ?: "UNVERIFIED",
                        publishedCoursesCount = publishedCount
                    )
                )
            }
        }
    }

    fun getCourseUnits(conn: Connection, courseId: UUID, tenantId: UUID): List<CourseUnitDto> {
        if (!extendedCatalog) return emptyList()
        val sql = """
            SELECT u.id, u.course_id, u.title_ar, u.title_en, u.description_ar, u.description_en,
                   u.unit_order, COUNT(DISTINCT l.id) AS lesson_count
            FROM course_units u
            JOIN courses c ON c.id = u.course_id
            LEFT JOIN lessons l ON l.unit_id = u.id
            WHERE u.course_id = ? AND c.organization_id = ?
            GROUP BY u.id, u.course_id, u.title_ar, u.title_en, u.description_ar, u.description_en, u.unit_order
            ORDER BY u.unit_order ASC
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, courseId)
            stmt.setObject(2, tenantId)
            stmt.executeQuery().use { rs ->
                val units = mutableListOf<CourseUnitDto>()
                while (rs.next()) {
                    units.add(
                        CourseUnitDto(
                            id = rs.getObject("id").toString(),
                            courseId = rs.getObject("course_id").toString(),
                            titleAr = rs.getString("title_ar") ?: "",
                            titleEn = rs.getString("title_en"),
                            descriptionAr = rs.getString("description_ar") ?: "",
                            descriptionEn = rs.getString("description_en"),
                            unitOrder = rs.getInt("unit_order"),
                            lessonCount = rs.getInt("lesson_count")
                        )
                    )
                }
                return units
            }
        }
    }

    fun createCourseUnit(
        conn: Connection,
        courseId: UUID,
        tenantId: UUID,
        request: CreateCourseUnitRequestDto,
        unitId: UUID = UUID.randomUUID()
    ): CreateUnitResult {
        if (!extendedCatalog) {
            throw IllegalStateException("Extended catalog schema is required to manage course units")
        }
        if (!courseExistsInTenant(conn, courseId, tenantId)) {
            return CreateUnitResult.CourseNotFound
        }
        val order = if (request.unitOrder != null && request.unitOrder > 0) {
            request.unitOrder
        } else {
            conn.prepareStatement("SELECT COALESCE(MAX(unit_order), 0) + 1 FROM course_units WHERE course_id = ?").use { stmt ->
                stmt.setObject(1, courseId)
                stmt.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 1 }
            }
        }
        val titleAr = request.titleAr.trim()
        val titleEn = request.titleEn?.trim()?.ifBlank { null }
        val descAr = request.descriptionAr?.trim() ?: ""
        val descEn = request.descriptionEn?.trim()?.ifBlank { null }

        conn.prepareStatement(
            """
            INSERT INTO course_units (id, course_id, title_ar, title_en, description_ar, description_en, unit_order)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { stmt ->
            stmt.setObject(1, unitId)
            stmt.setObject(2, courseId)
            stmt.setString(3, titleAr)
            stmt.setString(4, titleEn)
            stmt.setString(5, descAr)
            stmt.setString(6, descEn)
            stmt.setInt(7, order)
            stmt.executeUpdate()
        }
        return CreateUnitResult.Success(
            CourseUnitDto(
                id = unitId.toString(),
                courseId = courseId.toString(),
                titleAr = titleAr,
                titleEn = titleEn,
                descriptionAr = descAr,
                descriptionEn = descEn,
                unitOrder = order,
                lessonCount = 0
            )
        )
    }

    fun getLessonsForCourse(conn: Connection, courseId: UUID, tenantId: UUID, userId: UUID? = null): List<LessonResponseDto> {
        val selectCols = if (extendedCatalog) {
            """
            l.id, l.course_id, l.title, l.content, l.module_order, l.estimated_minutes,
            l.title_en, l.content_en, l.lesson_type, l.video_url, l.audio_url,
            l.interactive_payload_json, l.skills_gained, l.unit_id, l.topic_tag,
            l.license_type, l.source_attribution, l.source_url,
            """
        } else {
            "l.id, l.course_id, l.title, l.content, l.module_order, l.estimated_minutes,"
        }

        val sql = if (userId != null) {
            """
                SELECT $selectCols COALESCE(pr.completed, false) AS is_completed
                FROM $lessonSource l
                INNER JOIN courses c ON c.id = l.course_id
                LEFT JOIN progress_records pr ON pr.lesson_id = l.id AND pr.user_id = ?
                WHERE l.course_id = ? AND c.organization_id = ?
                ORDER BY l.module_order ASC
            """.trimIndent()
        } else {
            """
                SELECT $selectCols false AS is_completed
                FROM $lessonSource l
                INNER JOIN courses c ON c.id = l.course_id
                WHERE l.course_id = ? AND c.organization_id = ?
                ORDER BY l.module_order ASC
            """.trimIndent()
        }

        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            if (userId != null) stmt.setObject(idx++, userId)
            stmt.setObject(idx++, courseId)
            stmt.setObject(idx++, tenantId)
            stmt.executeQuery().use { rs ->
                val lessons = mutableListOf<LessonResponseDto>()
                while (rs.next()) {
                    lessons.add(if (extendedCatalog) rs.toExtendedLessonDto() else rs.toLegacyLessonDto())
                }
                return lessons
            }
        }
    }

    fun getLesson(
        conn: Connection,
        courseId: UUID,
        lessonId: UUID,
        tenantId: UUID,
        userId: UUID? = null
    ): GetLessonResult {
        if (!courseExistsInTenant(conn, courseId, tenantId)) {
            return GetLessonResult.CourseNotFound
        }

        val selectCols = if (extendedCatalog) {
            """
            l.id, l.course_id, l.title, l.content, l.module_order, l.estimated_minutes,
            l.title_en, l.content_en, l.lesson_type, l.video_url, l.audio_url,
            l.interactive_payload_json, l.skills_gained, l.unit_id, l.topic_tag,
            l.license_type, l.source_attribution, l.source_url,
            """
        } else {
            "l.id, l.course_id, l.title, l.content, l.module_order, l.estimated_minutes,"
        }

        val sql = if (userId != null) {
            """
                SELECT $selectCols COALESCE(pr.completed, false) AS is_completed
                FROM $lessonSource l
                INNER JOIN courses c ON c.id = l.course_id
                LEFT JOIN progress_records pr ON pr.lesson_id = l.id AND pr.user_id = ?
                WHERE l.id = ? AND l.course_id = ? AND c.organization_id = ?
            """.trimIndent()
        } else {
            """
                SELECT $selectCols false AS is_completed
                FROM $lessonSource l
                INNER JOIN courses c ON c.id = l.course_id
                WHERE l.id = ? AND l.course_id = ? AND c.organization_id = ?
            """.trimIndent()
        }

        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            if (userId != null) stmt.setObject(idx++, userId)
            stmt.setObject(idx++, lessonId)
            stmt.setObject(idx++, courseId)
            stmt.setObject(idx++, tenantId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    return GetLessonResult.Success(
                        if (extendedCatalog) rs.toExtendedLessonDto() else rs.toLegacyLessonDto()
                    )
                }
                return GetLessonResult.LessonNotFound
            }
        }
    }

    fun enrollInCourse(
        conn: Connection,
        courseId: UUID,
        tenantId: UUID,
        userId: UUID
    ): EnrollCourseResult {
        val statusSql = "SELECT content_status FROM courses WHERE id = ? AND organization_id = ?"
        val courseStatus = conn.prepareStatement(statusSql).use { stmt ->
            stmt.setObject(1, courseId)
            stmt.setObject(2, tenantId)
            stmt.executeQuery().use { if (it.next()) it.getString(1) else null }
        } ?: return EnrollCourseResult.CourseNotFound

        if (!courseStatus.equals("PUBLISHED", ignoreCase = true)) {
            return EnrollCourseResult.CourseNotPublished
        }

        val existingStatus = conn.prepareStatement(
            "SELECT status FROM enrollments WHERE user_id = ? AND course_id = ?"
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { if (it.next()) it.getString("status") else null }
        }

        if (existingStatus != null && existingStatus != "dropped" && existingStatus != "suspended") {
            return EnrollCourseResult.Success(
                EnrollCourseResponseDto(
                    success = true,
                    courseId = courseId.toString(),
                    status = existingStatus,
                    alreadyEnrolled = true
                )
            )
        }

        if (existingStatus == null) {
            conn.prepareStatement(
                """
                INSERT INTO enrollments (id, organization_id, user_id, course_id, status, progress_percent, completed_lessons, enrolled_at)
                VALUES (?, ?, ?, ?, 'enrolled', 0.0, 0, NOW())
                """.trimIndent()
            ).use { stmt ->
                stmt.setObject(1, UUID.randomUUID())
                stmt.setObject(2, tenantId)
                stmt.setObject(3, userId)
                stmt.setObject(4, courseId)
                stmt.executeUpdate()
            }
        } else {
            conn.prepareStatement(
                "UPDATE enrollments SET status = 'enrolled', last_accessed_at = NOW() WHERE user_id = ? AND course_id = ?"
            ).use { stmt ->
                stmt.setObject(1, userId)
                stmt.setObject(2, courseId)
                stmt.executeUpdate()
            }
        }

        return EnrollCourseResult.Success(
            EnrollCourseResponseDto(
                success = true,
                courseId = courseId.toString(),
                status = "enrolled",
                alreadyEnrolled = false
            )
        )
    }

    fun completeLesson(
        conn: Connection,
        courseId: UUID,
        lessonId: UUID,
        tenantId: UUID,
        userId: UUID,
        score: Int? = null,
        fraction: Double = 1.0
    ): CompleteLessonResult {
        require(fraction in 0.0..1.0)
        val courseExists = courseExistsInTenant(conn, courseId, tenantId)
        if (!courseExists) return CompleteLessonResult.CourseNotFound

        val lessonExists = conn.prepareStatement(
            "SELECT id FROM lessons WHERE id = ? AND course_id = ?"
        ).use { stmt ->
            stmt.setObject(1, lessonId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { it.next() }
        }
        if (!lessonExists) return CompleteLessonResult.LessonNotFound

        val isEnrolled = conn.prepareStatement(
            "SELECT status FROM enrollments WHERE user_id = ? AND course_id = ? FOR UPDATE"
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    val status = rs.getString("status")
                    status != "dropped" && status != "suspended"
                } else {
                    false
                }
            }
        }
        if (!isEnrolled) return CompleteLessonResult.NotEnrolled

        val previous = conn.prepareStatement(
            "SELECT fraction FROM progress_records WHERE user_id=? AND lesson_id=?"
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, lessonId)
            stmt.executeQuery().use { if (it.next()) it.getDouble(1) else null }
        }
        val current = maxOf(previous ?: 0.0, fraction)
        if (previous == null || current > previous) {
            val sql = if (previous == null)
                "INSERT INTO progress_records(fraction,completed,user_id,lesson_id,id,updated_at) VALUES(?,?,?,?,gen_random_uuid(),NOW())"
            else "UPDATE progress_records SET fraction=?,completed=?,updated_at=NOW() WHERE user_id=? AND lesson_id=?"
            conn.prepareStatement(sql).use { stmt ->
                stmt.setDouble(1, current)
                stmt.setBoolean(2, current == 1.0)
                stmt.setObject(3, userId)
                stmt.setObject(4, lessonId)
                check(stmt.executeUpdate() == 1)
            }
        }
        if (score != null) {
            conn.prepareStatement("UPDATE progress_records SET score=GREATEST(score,?) WHERE user_id=? AND lesson_id=?").use {
                it.setInt(1, score)
                it.setObject(2, userId)
                it.setObject(3, lessonId)
                it.executeUpdate()
            }
        }

        val totalLessons = conn.prepareStatement("SELECT COUNT(*) FROM lessons WHERE course_id = ?").use { stmt ->
            stmt.setObject(1, courseId)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

        val completedLessons = conn.prepareStatement(
            """
            SELECT COUNT(DISTINCT pr.lesson_id)
            FROM progress_records pr
            JOIN lessons l ON l.id = pr.lesson_id
            WHERE pr.user_id = ? AND l.course_id = ? AND pr.completed = TRUE
            """.trimIndent()
        ).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 0 }
        }

        val progressPercent = if (totalLessons > 0) {
            (completedLessons.toFloat() / totalLessons.toFloat()) * 100.0f
        } else 0.0f

        val isComplete = completedLessons >= totalLessons && totalLessons > 0
        conn.prepareStatement(
            """
            UPDATE enrollments
            SET completed_lessons = ?,
                progress_percent = ?,
                last_accessed_at = NOW(),
                completed_at = CASE WHEN ? = TRUE THEN COALESCE(completed_at, NOW()) ELSE completed_at END,
                status = CASE WHEN ? = TRUE THEN 'completed' ELSE status END
            WHERE user_id = ? AND course_id = ?
            """.trimIndent()
        ).use { stmt ->
            stmt.setInt(1, completedLessons)
            stmt.setFloat(2, progressPercent)
            stmt.setBoolean(3, isComplete)
            stmt.setBoolean(4, isComplete)
            stmt.setObject(5, userId)
            stmt.setObject(6, courseId)
            stmt.executeUpdate()
        }

        return CompleteLessonResult.Success(
            LessonCompletionResponseDto(
                success = true,
                lessonId = lessonId.toString(),
                courseId = courseId.toString(),
                completed = current == 1.0,
                courseProgressPercent = progressPercent,
                completedLessons = completedLessons,
                totalLessons = totalLessons
            )
        )
    }

    fun createCourse(
        conn: Connection,
        tenantId: UUID,
        request: CreateCourseRequestDto,
        courseId: UUID = UUID.randomUUID()
    ): CourseResponseDto {
        val trimmedTitle = request.title.trim()
        val resolvedDescription = request.description?.trim() ?: ""
        val resolvedCategory = request.category?.trim()?.ifBlank { "عام" } ?: "عام"
        val resolvedLevel = (request.difficulty ?: request.level)?.trim()?.ifBlank { "مبتدئ" } ?: "مبتدئ"
        val durationMinutes = (request.durationMinutes ?: 0).coerceAtLeast(0)
        val iconUrl = (request.iconUrl ?: request.imageUrl)?.trim()?.ifBlank { null }

        if (!extendedCatalog) {
            val sql = """
                INSERT INTO courses (id, organization_id, title, description, category, level, duration_minutes, icon_url, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, NOW())
            """.trimIndent()
            conn.prepareStatement(sql).use { stmt ->
                var idx = 1
                stmt.setObject(idx++, courseId)
                stmt.setObject(idx++, tenantId)
                stmt.setString(idx++, trimmedTitle)
                stmt.setString(idx++, resolvedDescription)
                stmt.setString(idx++, resolvedCategory)
                stmt.setString(idx++, resolvedLevel)
                stmt.setInt(idx++, durationMinutes)
                stmt.setString(idx++, iconUrl)
                stmt.executeUpdate()
            }
            return CourseResponseDto(
                id = courseId.toString(),
                title = trimmedTitle,
                description = resolvedDescription,
                category = resolvedCategory,
                difficulty = resolvedLevel,
                totalModules = 0,
                completedModules = 0,
                progressPercent = 0.0f
            )
        }

        val titleEn = request.titleEn?.trim()?.ifBlank { null }
        val descEn = request.descriptionEn?.trim()?.ifBlank { null }
        val ageGroup = request.targetAgeGroup?.trim()?.uppercase()?.ifBlank { "ALL" } ?: "ALL"
        val discipline = request.discipline?.trim()?.uppercase()?.ifBlank { "MATH" } ?: "MATH"
        val contentStatus = request.contentStatus?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_CONTENT_STATUSES } ?: "PUBLISHED"
        val programType = request.programType?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_PROGRAM_TYPES } ?: "SELF_PACED"
        val countryCode = CourseValidation.normalizeCountryCode(request.countryCode)
        val educationSystem = request.educationSystem?.trim()?.ifBlank { null }
        val stage = request.stage?.trim()?.ifBlank { null }
        val gradeLevel = request.gradeLevel?.trim()?.ifBlank { null }
        val semester = request.semester?.trim()?.ifBlank { null }
        val languageCode = request.languageCode?.trim()?.lowercase()?.ifBlank { "ar" } ?: "ar"
        val licenseType = request.licenseType?.trim()?.ifBlank { null }
        val sourceAttribution = request.sourceAttribution?.trim()?.ifBlank { null }
        val sourceUrl = request.sourceUrl?.trim()?.ifBlank { null }
        val verificationStatus = request.verificationStatus?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_VERIFICATION_STATUSES } ?: "UNVERIFIED"
        val frameworkId = request.curriculumFrameworkId?.takeIf { it.isNotBlank() }?.let {
            validateCurriculumFrameworkExists(conn, it)
        }

        val sql = """
            INSERT INTO courses (
                id, organization_id, title, description, category, level, duration_minutes, icon_url,
                title_en, description_en, target_age_group, discipline, content_status, is_offline_downloadable,
                program_type, country_code, education_system, stage, grade_level, semester, language_code,
                license_type, source_attribution, source_url, verification_status, curriculum_framework_id,
                created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, courseId)
            stmt.setObject(idx++, tenantId)
            stmt.setString(idx++, trimmedTitle)
            stmt.setString(idx++, resolvedDescription)
            stmt.setString(idx++, resolvedCategory)
            stmt.setString(idx++, resolvedLevel)
            stmt.setInt(idx++, durationMinutes)
            stmt.setString(idx++, iconUrl)
            stmt.setString(idx++, titleEn)
            stmt.setString(idx++, descEn)
            stmt.setString(idx++, ageGroup)
            stmt.setString(idx++, discipline)
            stmt.setString(idx++, contentStatus)
            stmt.setBoolean(idx++, request.isOfflineDownloadable)
            stmt.setString(idx++, programType)
            stmt.setString(idx++, countryCode)
            stmt.setString(idx++, educationSystem)
            stmt.setString(idx++, stage)
            stmt.setString(idx++, gradeLevel)
            stmt.setString(idx++, semester)
            stmt.setString(idx++, languageCode)
            stmt.setString(idx++, licenseType)
            stmt.setString(idx++, sourceAttribution)
            stmt.setString(idx++, sourceUrl)
            stmt.setString(idx++, verificationStatus)
            stmt.setObject(idx++, frameworkId)
            stmt.executeUpdate()
        }

        return CourseResponseDto(
            id = courseId.toString(),
            title = trimmedTitle,
            description = resolvedDescription,
            category = resolvedCategory,
            difficulty = resolvedLevel,
            totalModules = 0,
            completedModules = 0,
            progressPercent = 0.0f,
            titleEn = titleEn,
            descriptionEn = descEn,
            durationMinutes = durationMinutes,
            iconUrl = iconUrl,
            targetAgeGroup = ageGroup,
            discipline = discipline,
            contentStatus = contentStatus,
            isOfflineDownloadable = request.isOfflineDownloadable,
            programType = programType,
            countryCode = countryCode,
            educationSystem = educationSystem,
            stage = stage,
            gradeLevel = gradeLevel,
            semester = semester,
            languageCode = languageCode,
            licenseType = licenseType,
            sourceAttribution = sourceAttribution,
            sourceUrl = sourceUrl,
            verificationStatus = verificationStatus,
            curriculumFrameworkId = frameworkId?.toString()
        )
    }

    fun updateCourse(
        conn: Connection,
        courseId: UUID,
        tenantId: UUID,
        userId: UUID,
        request: UpdateCourseRequestDto
    ): CourseResponseDto? {
        if (!courseExistsInTenant(conn, courseId, tenantId)) return null
        val sets = mutableListOf<String>()
        val params = mutableListOf<Any?>()

        fun addStr(col: String, value: String?) {
            if (value != null) {
                sets += "$col = ?"
                params += value.trim().ifBlank { null }
            }
        }
        if (!request.title.isNullOrBlank()) {
            sets += "title = ?"
            params += request.title.trim()
        }
        if (request.description != null) {
            sets += "description = ?"
            params += request.description.trim()
        }
        addStr("category", request.category)
        val levelVal = request.difficulty ?: request.level
        if (!levelVal.isNullOrBlank()) {
            sets += "level = ?"
            params += levelVal.trim()
        }
        if (request.durationMinutes != null && request.durationMinutes >= 0) {
            sets += "duration_minutes = ?"
            params += request.durationMinutes
        }
        addStr("icon_url", request.iconUrl)
        if (extendedCatalog) {
            addStr("title_en", request.titleEn)
            addStr("description_en", request.descriptionEn)
            request.targetAgeGroup?.trim()?.uppercase()?.takeIf { it.isNotBlank() }?.let {
                sets += "target_age_group = ?"
                params += it
            }
            request.discipline?.trim()?.uppercase()?.takeIf { it.isNotBlank() }?.let {
                sets += "discipline = ?"
                params += it
            }
            request.contentStatus?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_CONTENT_STATUSES }?.let {
                sets += "content_status = ?"
                params += it
            }
            request.isOfflineDownloadable?.let {
                sets += "is_offline_downloadable = ?"
                params += it
            }
            request.programType?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_PROGRAM_TYPES }?.let {
                sets += "program_type = ?"
                params += it
            }
            if (request.countryCode != null) {
                sets += "country_code = ?"
                params += CourseValidation.normalizeCountryCode(request.countryCode)
            }
            addStr("education_system", request.educationSystem)
            addStr("stage", request.stage)
            addStr("grade_level", request.gradeLevel)
            addStr("semester", request.semester)
            request.languageCode?.trim()?.lowercase()?.takeIf { it.isNotBlank() }?.let {
                sets += "language_code = ?"
                params += it
            }
            addStr("license_type", request.licenseType)
            addStr("source_attribution", request.sourceAttribution)
            addStr("source_url", request.sourceUrl)
            request.verificationStatus?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_VERIFICATION_STATUSES }?.let {
                sets += "verification_status = ?"
                params += it
            }
            if (request.curriculumFrameworkId != null) {
                sets += "curriculum_framework_id = ?"
                params += if (request.curriculumFrameworkId.isBlank()) {
                    null
                } else {
                    validateCurriculumFrameworkExists(conn, request.curriculumFrameworkId)
                }
            }
        }

        if (sets.isNotEmpty()) {
            if (extendedCatalog) sets += "updated_at = NOW()"
            val sql = "UPDATE courses SET ${sets.joinToString(", ")} WHERE id = ? AND organization_id = ?"
            conn.prepareStatement(sql).use { stmt ->
                var idx = 1
                for (p in params) {
                    when (p) {
                        is Int -> stmt.setInt(idx++, p)
                        is Boolean -> stmt.setBoolean(idx++, p)
                        is UUID -> stmt.setObject(idx++, p)
                        null -> stmt.setObject(idx++, null)
                        else -> stmt.setString(idx++, p.toString())
                    }
                }
                stmt.setObject(idx++, courseId)
                stmt.setObject(idx++, tenantId)
                stmt.executeUpdate()
            }
        }

        return getCourseById(conn, courseId, tenantId, userId)
    }

    fun createLesson(
        conn: Connection,
        courseId: UUID,
        tenantId: UUID,
        request: CreateLessonRequestDto,
        lessonId: UUID = UUID.randomUUID()
    ): CreateLessonResult {
        if (!courseExistsInTenant(conn, courseId, tenantId)) {
            return CreateLessonResult.CourseNotFound
        }

        val unitUuid: UUID? = if (extendedCatalog && !request.unitId.isNullOrBlank()) {
            if (!com.rtiqa.backend.auth.isUUID(request.unitId)) return CreateLessonResult.InvalidUnit
            val candidate = UUID.fromString(request.unitId)
            val valid = conn.prepareStatement(
                "SELECT 1 FROM course_units WHERE id = ? AND course_id = ?"
            ).use { stmt ->
                stmt.setObject(1, candidate)
                stmt.setObject(2, courseId)
                stmt.executeQuery().use { it.next() }
            }
            if (!valid) return CreateLessonResult.InvalidUnit
            candidate
        } else null

        val trimmedTitle = request.title.trim()
        val resolvedContent = request.content?.trim() ?: ""
        val estimatedMinutes = if (request.estimatedMinutes != null && request.estimatedMinutes > 0) {
            request.estimatedMinutes
        } else 15

        val resolvedOrder = if (request.moduleOrder != null && request.moduleOrder > 0) {
            request.moduleOrder
        } else {
            conn.prepareStatement("SELECT COALESCE(MAX(module_order), 0) + 1 FROM lessons WHERE course_id = ?").use { stmt ->
                stmt.setObject(1, courseId)
                stmt.executeQuery().use { rs -> if (rs.next()) rs.getInt(1) else 1 }
            }
        }

        val audioUrl = request.audioUrl?.trim()?.ifBlank { null }
        if (!extendedCatalog) {
            conn.prepareStatement(
                """
                INSERT INTO lessons (id, course_id, title, content, module_order, estimated_minutes, audio_url, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, NOW())
                """.trimIndent()
            ).use { stmt ->
                var idx = 1
                stmt.setObject(idx++, lessonId)
                stmt.setObject(idx++, courseId)
                stmt.setString(idx++, trimmedTitle)
                stmt.setString(idx++, resolvedContent)
                stmt.setInt(idx++, resolvedOrder)
                stmt.setInt(idx++, estimatedMinutes)
                stmt.setString(idx++, audioUrl)
                stmt.executeUpdate()
            }
            return CreateLessonResult.Success(
                LessonResponseDto(
                    id = lessonId.toString(),
                    courseId = courseId.toString(),
                    title = trimmedTitle,
                    content = resolvedContent,
                    moduleOrder = resolvedOrder,
                    estimatedMinutes = estimatedMinutes,
                    isCompleted = false,
                    audioUrl = audioUrl
                )
            )
        }

        val titleEn = request.titleEn?.trim()?.ifBlank { null }
        val contentEn = request.contentEn?.trim()?.ifBlank { null }
        val lessonType = request.lessonType?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_LESSON_TYPES } ?: "INTERACTIVE"
        val videoUrl = request.videoUrl?.trim()?.ifBlank { null }
        val payloadJson = request.interactivePayloadJson?.trim()?.ifBlank { null }
        val skillsGained = request.skillsGained?.trim()?.ifBlank { null }
        val topicTag = request.topicTag?.trim()?.ifBlank { null }
        val licenseType = request.licenseType?.trim()?.ifBlank { null }
        val sourceAttribution = request.sourceAttribution?.trim()?.ifBlank { null }
        val sourceUrl = request.sourceUrl?.trim()?.ifBlank { null }

        conn.prepareStatement(
            """
            INSERT INTO lessons (
                id, course_id, title, content, module_order, estimated_minutes, audio_url,
                title_en, content_en, lesson_type, video_url, interactive_payload_json, skills_gained,
                unit_id, topic_tag, license_type, source_attribution, source_url, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
            """.trimIndent()
        ).use { stmt ->
            var idx = 1
            stmt.setObject(idx++, lessonId)
            stmt.setObject(idx++, courseId)
            stmt.setString(idx++, trimmedTitle)
            stmt.setString(idx++, resolvedContent)
            stmt.setInt(idx++, resolvedOrder)
            stmt.setInt(idx++, estimatedMinutes)
            stmt.setString(idx++, audioUrl)
            stmt.setString(idx++, titleEn)
            stmt.setString(idx++, contentEn)
            stmt.setString(idx++, lessonType)
            stmt.setString(idx++, videoUrl)
            stmt.setString(idx++, payloadJson)
            stmt.setString(idx++, skillsGained)
            stmt.setObject(idx++, unitUuid)
            stmt.setString(idx++, topicTag)
            stmt.setString(idx++, licenseType)
            stmt.setString(idx++, sourceAttribution)
            stmt.setString(idx++, sourceUrl)
            stmt.executeUpdate()
        }

        return CreateLessonResult.Success(
            LessonResponseDto(
                id = lessonId.toString(),
                courseId = courseId.toString(),
                title = trimmedTitle,
                content = resolvedContent,
                moduleOrder = resolvedOrder,
                estimatedMinutes = estimatedMinutes,
                isCompleted = false,
                titleEn = titleEn,
                contentEn = contentEn,
                lessonType = lessonType,
                videoUrl = videoUrl,
                audioUrl = audioUrl,
                interactivePayloadJson = payloadJson,
                skillsGained = skillsGained,
                unitId = unitUuid?.toString(),
                topicTag = topicTag,
                licenseType = licenseType,
                sourceAttribution = sourceAttribution,
                sourceUrl = sourceUrl
            )
        )
    }

    fun updateLesson(
        conn: Connection,
        courseId: UUID,
        lessonId: UUID,
        tenantId: UUID,
        request: UpdateLessonRequestDto
    ): UpdateLessonResult {
        if (!courseExistsInTenant(conn, courseId, tenantId)) return UpdateLessonResult.CourseNotFound
        val lessonExists = conn.prepareStatement("SELECT 1 FROM lessons WHERE id = ? AND course_id = ?").use { stmt ->
            stmt.setObject(1, lessonId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { it.next() }
        }
        if (!lessonExists) return UpdateLessonResult.LessonNotFound

        val sets = mutableListOf<String>()
        val params = mutableListOf<Any?>()
        fun addStr(col: String, value: String?) {
            if (value != null) {
                sets += "$col = ?"
                params += value.trim().ifBlank { null }
            }
        }
        if (!request.title.isNullOrBlank()) {
            sets += "title = ?"
            params += request.title.trim()
        }
        if (request.content != null) {
            sets += "content = ?"
            params += request.content.trim()
        }
        if (request.moduleOrder != null && request.moduleOrder > 0) {
            sets += "module_order = ?"
            params += request.moduleOrder
        }
        if (request.estimatedMinutes != null && request.estimatedMinutes > 0) {
            sets += "estimated_minutes = ?"
            params += request.estimatedMinutes
        }
        addStr("audio_url", request.audioUrl)

        if (extendedCatalog) {
            addStr("title_en", request.titleEn)
            addStr("content_en", request.contentEn)
            request.lessonType?.trim()?.uppercase()?.takeIf { it in CourseValidation.VALID_LESSON_TYPES }?.let {
                sets += "lesson_type = ?"
                params += it
            }
            addStr("video_url", request.videoUrl)
            addStr("interactive_payload_json", request.interactivePayloadJson)
            addStr("skills_gained", request.skillsGained)
            if (request.unitId != null) {
                if (request.unitId.isBlank()) {
                    sets += "unit_id = ?"
                    params += null
                } else {
                    if (!com.rtiqa.backend.auth.isUUID(request.unitId)) return UpdateLessonResult.InvalidUnit
                    val uId = UUID.fromString(request.unitId)
                    val valid = conn.prepareStatement("SELECT 1 FROM course_units WHERE id = ? AND course_id = ?").use { stmt ->
                        stmt.setObject(1, uId)
                        stmt.setObject(2, courseId)
                        stmt.executeQuery().use { it.next() }
                    }
                    if (!valid) return UpdateLessonResult.InvalidUnit
                    sets += "unit_id = ?"
                    params += uId
                }
            }
            addStr("topic_tag", request.topicTag)
            addStr("license_type", request.licenseType)
            addStr("source_attribution", request.sourceAttribution)
            addStr("source_url", request.sourceUrl)
        }

        if (sets.isNotEmpty()) {
            if (extendedCatalog) sets += "updated_at = NOW()"
            val sql = "UPDATE lessons SET ${sets.joinToString(", ")} WHERE id = ? AND course_id = ?"
            conn.prepareStatement(sql).use { stmt ->
                var idx = 1
                for (p in params) {
                    when (p) {
                        is Int -> stmt.setInt(idx++, p)
                        is UUID -> stmt.setObject(idx++, p)
                        null -> stmt.setObject(idx++, null)
                        else -> stmt.setString(idx++, p.toString())
                    }
                }
                stmt.setObject(idx++, lessonId)
                stmt.setObject(idx++, courseId)
                stmt.executeUpdate()
            }
        }

        return when (val fetched = getLesson(conn, courseId, lessonId, tenantId, null)) {
            is GetLessonResult.Success -> UpdateLessonResult.Success(fetched.lesson)
            is GetLessonResult.CourseNotFound -> UpdateLessonResult.CourseNotFound
            is GetLessonResult.LessonNotFound -> UpdateLessonResult.LessonNotFound
        }
    }

    fun getLearningPaths(conn: Connection, tenantId: UUID, discipline: String? = null): List<LearningPathDto> {
        val hasDiscipline = !discipline.isNullOrBlank() && !discipline.equals("ALL", true)
        val sql = if (hasDiscipline) {
            "SELECT id, title_ar, title_en, description_ar, description_en, target_discipline, target_level, target_age_group, total_courses, estimated_total_hours, icon_name, status FROM $pathSource WHERE organization_id = ? AND target_discipline = ? ORDER BY created_at ASC"
        } else {
            "SELECT id, title_ar, title_en, description_ar, description_en, target_discipline, target_level, target_age_group, total_courses, estimated_total_hours, icon_name, status FROM $pathSource WHERE organization_id = ? ORDER BY created_at ASC"
        }

        val paths = mutableListOf<LearningPathDto>()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, tenantId)
            if (hasDiscipline) stmt.setString(2, discipline!!.trim().uppercase())
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val pathUuid = UUID.fromString(rs.getObject("id").toString())
                    val linkedCourses = if (extendedCatalog) getCoursesForLearningPath(conn, pathUuid, tenantId) else emptyList()
                    val dbTotal = rs.getInt("total_courses")
                    paths.add(
                        LearningPathDto(
                            organizationId = tenantId.toString(),
                            id = pathUuid.toString(),
                            titleAr = rs.getString("title_ar") ?: "",
                            titleEn = rs.getString("title_en") ?: "",
                            descriptionAr = rs.getString("description_ar") ?: "",
                            descriptionEn = rs.getString("description_en") ?: "",
                            targetDiscipline = rs.getString("target_discipline") ?: "MATH",
                            targetLevel = rs.getString("target_level") ?: "BEGINNER",
                            targetAgeGroup = rs.getString("target_age_group") ?: "ALL",
                            totalCourses = if (linkedCourses.isNotEmpty()) linkedCourses.size else dbTotal,
                            estimatedTotalHours = rs.getInt("estimated_total_hours"),
                            iconName = rs.getString("icon_name") ?: "school",
                            status = rs.getString("status") ?: "PUBLISHED",
                            courses = linkedCourses
                        )
                    )
                }
            }
        }
        return paths
    }

    private fun getCoursesForLearningPath(conn: Connection, pathId: UUID, tenantId: UUID): List<CourseResponseDto> {
        val sql = """
            SELECT c.id, c.title, c.description, c.category, c.level, c.duration_minutes, c.icon_url,
                   c.title_en, c.description_en, c.target_age_group, c.discipline, c.content_status,
                   c.is_offline_downloadable, c.program_type, c.country_code, c.education_system,
                   c.stage, c.grade_level, c.semester, c.language_code, c.license_type,
                   c.source_attribution, c.source_url, c.verification_status, c.curriculum_framework_id,
                   COUNT(DISTINCT l.id) AS total_lessons,
                   0 AS completed_lessons,
                   0.0 AS progress_percent,
                   false AS is_enrolled,
                   false AS is_bookmarked,
                   lpc.step_order
            FROM learning_path_courses lpc
            JOIN $courseSource c ON c.id = lpc.course_id
            LEFT JOIN lessons l ON l.course_id = c.id
            WHERE lpc.path_id = ? AND c.organization_id = ? AND c.content_status = 'PUBLISHED'
            GROUP BY
                c.id, c.title, c.description, c.category, c.level, c.duration_minutes, c.icon_url,
                c.title_en, c.description_en, c.target_age_group, c.discipline, c.content_status,
                c.is_offline_downloadable, c.program_type, c.country_code, c.education_system,
                c.stage, c.grade_level, c.semester, c.language_code, c.license_type,
                c.source_attribution, c.source_url, c.verification_status, c.curriculum_framework_id,
                lpc.step_order
            ORDER BY lpc.step_order ASC
        """.trimIndent()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, pathId)
            stmt.setObject(2, tenantId)
            stmt.executeQuery().use { rs ->
                val list = mutableListOf<CourseResponseDto>()
                while (rs.next()) list.add(rs.toExtendedCourseDto())
                return list
            }
        }
    }

    fun toggleCourseBookmark(
        conn: Connection,
        courseId: UUID,
        userId: UUID,
        tenantId: UUID? = null
    ): BookmarkActionResponseDto? {
        if (tenantId != null && !courseExistsInTenant(conn, courseId, tenantId)) {
            return null
        }

        val checkSql = "SELECT id FROM course_bookmarks WHERE user_id = ? AND course_id = ?"
        var existingId: UUID? = null
        conn.prepareStatement(checkSql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) existingId = UUID.fromString(rs.getObject("id").toString())
            }
        }

        return if (existingId != null) {
            conn.prepareStatement("DELETE FROM course_bookmarks WHERE id = ? AND user_id = ?").use { stmt ->
                stmt.setObject(1, existingId)
                stmt.setObject(2, userId)
                stmt.executeUpdate()
            }
            BookmarkActionResponseDto(
                success = true,
                courseId = courseId.toString(),
                isBookmarked = false,
                message = "Course removed from bookmarks"
            )
        } else {
            conn.prepareStatement(
                "INSERT INTO course_bookmarks (id, user_id, course_id, bookmarked_at) VALUES (?, ?, ?, NOW())"
            ).use { stmt ->
                stmt.setObject(1, UUID.randomUUID())
                stmt.setObject(2, userId)
                stmt.setObject(3, courseId)
                stmt.executeUpdate()
            }
            BookmarkActionResponseDto(
                success = true,
                courseId = courseId.toString(),
                isBookmarked = true,
                message = "Course added to bookmarks"
            )
        }
    }

    fun saveLearningResume(
        conn: Connection,
        courseId: UUID,
        userId: UUID,
        request: SaveResumeRequestDto,
        tenantId: UUID? = null
    ): Boolean {
        if (!com.rtiqa.backend.auth.isUUID(request.lastLessonId)) return false
        if (request.lastPositionSeconds < 0) return false
        if (tenantId != null && !courseExistsInTenant(conn, courseId, tenantId)) return false

        val lessonId = UUID.fromString(request.lastLessonId)
        val validLesson = conn.prepareStatement("SELECT 1 FROM lessons WHERE id = ? AND course_id = ?").use { stmt ->
            stmt.setObject(1, lessonId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { it.next() }
        }
        if (!validLesson) return false

        val exists = conn.prepareStatement("SELECT id FROM user_learning_resume WHERE user_id = ? AND course_id = ?").use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, courseId)
            stmt.executeQuery().use { it.next() }
        }

        if (exists) {
            conn.prepareStatement(
                "UPDATE user_learning_resume SET last_lesson_id = ?, last_position_seconds = ?, updated_at = NOW() WHERE user_id = ? AND course_id = ?"
            ).use { stmt ->
                stmt.setObject(1, lessonId)
                stmt.setInt(2, request.lastPositionSeconds)
                stmt.setObject(3, userId)
                stmt.setObject(4, courseId)
                stmt.executeUpdate()
            }
        } else {
            conn.prepareStatement(
                "INSERT INTO user_learning_resume (id, user_id, course_id, last_lesson_id, last_position_seconds, updated_at) VALUES (?, ?, ?, ?, ?, NOW())"
            ).use { stmt ->
                stmt.setObject(1, UUID.randomUUID())
                stmt.setObject(2, userId)
                stmt.setObject(3, courseId)
                stmt.setObject(4, lessonId)
                stmt.setInt(5, request.lastPositionSeconds)
                stmt.executeUpdate()
            }
        }
        return true
    }

    fun getLearningResume(conn: Connection, courseId: UUID, userId: UUID, tenantId: UUID? = null): LearningResumeDto? {
        val tenantClause = if (tenantId != null) "AND c.organization_id = ?" else ""
        val sql = """
            SELECT r.course_id, c.title AS course_title, r.last_lesson_id, l.title AS lesson_title,
                   r.last_position_seconds, COALESCE(e.progress_percent, 0.0) AS progress_percent,
                   r.updated_at
            FROM user_learning_resume r
            JOIN courses c ON c.id = r.course_id
            JOIN lessons l ON l.id = r.last_lesson_id
            LEFT JOIN enrollments e ON e.course_id = r.course_id AND e.user_id = r.user_id
            WHERE r.user_id = ? AND r.course_id = ? $tenantClause
        """.trimIndent()

        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.setObject(2, courseId)
            if (tenantId != null) stmt.setObject(3, tenantId)
            stmt.executeQuery().use { rs ->
                if (rs.next()) {
                    val updatedAtTime = rs.getTimestamp("updated_at")?.time ?: System.currentTimeMillis()
                    return LearningResumeDto(
                        courseId = rs.getObject("course_id").toString(),
                        courseTitle = rs.getString("course_title") ?: "",
                        lastLessonId = rs.getObject("last_lesson_id").toString(),
                        lastLessonTitle = rs.getString("lesson_title") ?: "",
                        lastPositionSeconds = rs.getInt("last_position_seconds"),
                        progressPercent = rs.getFloat("progress_percent"),
                        updatedAt = updatedAtTime
                    )
                }
            }
        }
        return null
    }

    fun getSmartRecommendations(conn: Connection, tenantId: UUID, userId: UUID): List<LearningRecommendationDto> {
        val skillsByDiscipline = if (extendedCatalog) {
            getUserSkillsMastery(conn, userId)
                .groupBy { it.discipline.uppercase() }
                .mapValues { (_, list) -> list.map { it.masteryScore }.average() }
        } else emptyMap()

        val sql = if (extendedCatalog) {
            """
            SELECT c.id, c.title, c.title_en, c.category, c.level, c.discipline,
                   COALESCE(e.status, '') AS enrollment_status,
                   COALESCE(e.progress_percent, 0.0) AS progress_percent,
                   (b.id IS NOT NULL) AS is_bookmarked
            FROM $courseSource c
            LEFT JOIN enrollments e ON e.course_id = c.id AND e.user_id = ?
            LEFT JOIN course_bookmarks b ON b.course_id = c.id AND b.user_id = ?
            WHERE c.organization_id = ?
              AND c.content_status = 'PUBLISHED'
              AND COALESCE(e.status, '') <> 'completed'
            ORDER BY c.created_at DESC, c.id
            LIMIT 25
            """.trimIndent()
        } else {
            """
            SELECT c.id, c.title, c.category, c.level
            FROM $courseSource c
            WHERE c.organization_id = ?
            ORDER BY c.created_at DESC, c.id
            LIMIT 5
            """.trimIndent()
        }

        val candidates = mutableListOf<LearningRecommendationDto>()
        conn.prepareStatement(sql).use { stmt ->
            if (extendedCatalog) {
                stmt.setObject(1, userId)
                stmt.setObject(2, userId)
                stmt.setObject(3, tenantId)
            } else {
                stmt.setObject(1, tenantId)
            }
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    val cId = rs.getObject("id").toString()
                    val title = rs.getString("title") ?: ""
                    val cat = rs.getString("category") ?: "عام"
                    val lvl = rs.getString("level") ?: "مبتدئ"
                    if (!extendedCatalog) {
                        candidates.add(
                            LearningRecommendationDto(
                                courseId = cId, titleAr = title, titleEn = title,
                                category = cat, level = lvl,
                                reasonAr = "أحدث المقررات", reasonEn = "Recently added",
                                matchScore = 0
                            )
                        )
                        continue
                    }

                    val titleEn = rs.getString("title_en")?.ifBlank { null } ?: title
                    val discipline = (rs.getString("discipline") ?: "GENERAL").uppercase()
                    val status = rs.getString("enrollment_status") ?: ""
                    val progress = rs.getFloat("progress_percent")
                    val isBookmarked = rs.getBoolean("is_bookmarked")
                    val avgMastery = skillsByDiscipline[discipline]

                    val (score, reasonAr, reasonEn) = when {
                        status == "enrolled" && progress > 0f && progress < 100f -> Triple(
                            92,
                            "استكمل تقدمك الحالي (${progress.toInt()}%)",
                            "Continue your current progress (${progress.toInt()}%)"
                        )
                        isBookmarked -> Triple(
                            88,
                            "من المقررات المحفوظة في قائمتك",
                            "Saved in your bookmarks list"
                        )
                        avgMastery != null && avgMastery < 60.0 -> Triple(
                            85,
                            "مقترح لتقوية مهارتك في مجال $discipline",
                            "Recommended to strengthen your $discipline skills"
                        )
                        avgMastery != null && avgMastery >= 75.0 -> Triple(
                            80,
                            "خطوة متقدمة مناسبة لمستواك في $discipline",
                            "Next step matching your strength in $discipline"
                        )
                        else -> Triple(
                            55,
                            "مقرر متاح حديثاً في المؤسسة",
                            "Recently available in your organization"
                        )
                    }

                    candidates.add(
                        LearningRecommendationDto(
                            courseId = cId,
                            titleAr = title,
                            titleEn = titleEn,
                            category = cat,
                            level = lvl,
                            reasonAr = reasonAr,
                            reasonEn = reasonEn,
                            matchScore = score
                        )
                    )
                }
            }
        }
        return candidates.sortedByDescending { it.matchScore }.take(5)
    }

    fun getUserSkillsMastery(conn: Connection, userId: UUID): List<SkillMasteryDto> {
        val sql = "SELECT skill_code, skill_name_ar, skill_name_en, discipline, mastery_score FROM $skillSource WHERE user_id = ?"
        val list = mutableListOf<SkillMasteryDto>()
        conn.prepareStatement(sql).use { stmt ->
            stmt.setObject(1, userId)
            stmt.executeQuery().use { rs ->
                while (rs.next()) {
                    list.add(
                        SkillMasteryDto(
                            skillCode = rs.getString("skill_code"),
                            skillNameAr = rs.getString("skill_name_ar"),
                            skillNameEn = rs.getString("skill_name_en"),
                            discipline = rs.getString("discipline"),
                            masteryScore = rs.getInt("mastery_score")
                        )
                    )
                }
            }
        }
        return list
    }

    private fun ResultSet.toExtendedCourseDto(): CourseResponseDto = CourseResponseDto(
        id = getString("id"),
        title = getString("title") ?: "",
        description = getString("description") ?: "",
        category = getString("category") ?: "عام",
        difficulty = getString("level") ?: "مبتدئ",
        totalModules = getInt("total_lessons"),
        completedModules = getInt("completed_lessons"),
        progressPercent = getFloat("progress_percent"),
        titleEn = getString("title_en"),
        descriptionEn = getString("description_en"),
        durationMinutes = getInt("duration_minutes"),
        iconUrl = getString("icon_url"),
        targetAgeGroup = getString("target_age_group") ?: "ALL",
        discipline = getString("discipline") ?: "MATH",
        contentStatus = getString("content_status") ?: "PUBLISHED",
        isBookmarked = getBoolean("is_bookmarked"),
        isEnrolled = getBoolean("is_enrolled"),
        isOfflineDownloadable = getBoolean("is_offline_downloadable"),
        programType = getString("program_type") ?: "SELF_PACED",
        countryCode = getString("country_code"),
        educationSystem = getString("education_system"),
        stage = getString("stage"),
        gradeLevel = getString("grade_level"),
        semester = getString("semester"),
        languageCode = getString("language_code") ?: "ar",
        licenseType = getString("license_type"),
        sourceAttribution = getString("source_attribution"),
        sourceUrl = getString("source_url"),
        verificationStatus = getString("verification_status") ?: "UNVERIFIED",
        curriculumFrameworkId = getString("curriculum_framework_id")
    )

    private fun ResultSet.toExtendedLessonDto(): LessonResponseDto = LessonResponseDto(
        id = getString("id"),
        courseId = getString("course_id"),
        title = getString("title") ?: "",
        content = getString("content") ?: "",
        moduleOrder = getInt("module_order"),
        estimatedMinutes = getInt("estimated_minutes"),
        isCompleted = getBoolean("is_completed"),
        titleEn = getString("title_en"),
        contentEn = getString("content_en"),
        lessonType = getString("lesson_type") ?: "INTERACTIVE",
        videoUrl = getString("video_url"),
        audioUrl = getString("audio_url"),
        interactivePayloadJson = getString("interactive_payload_json"),
        skillsGained = getString("skills_gained"),
        unitId = getString("unit_id"),
        topicTag = getString("topic_tag"),
        licenseType = getString("license_type"),
        sourceAttribution = getString("source_attribution"),
        sourceUrl = getString("source_url")
    )

    private fun ResultSet.toLegacyLessonDto(): LessonResponseDto = LessonResponseDto(
        id = getString("id"),
        courseId = getString("course_id"),
        title = getString("title") ?: "",
        content = getString("content") ?: "",
        moduleOrder = getInt("module_order"),
        estimatedMinutes = getInt("estimated_minutes"),
        isCompleted = getBoolean("is_completed")
    )
}
