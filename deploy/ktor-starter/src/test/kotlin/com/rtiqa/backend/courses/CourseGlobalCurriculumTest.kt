package com.rtiqa.backend.courses

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.sql.Connection
import java.sql.DriverManager
import java.util.UUID

class CourseGlobalCurriculumTest {

    private lateinit var connection: Connection
    private val repository = CourseRepository(localized = false, extendedCatalog = true)

    private val tenantA = UUID.randomUUID()
    private val tenantB = UUID.randomUUID()
    private val userA = UUID.randomUUID()
    private val userB = UUID.randomUUID()
    private val frameworkSa = UUID.randomUUID()
    private val frameworkGlobal = UUID.randomUUID()
    private val coursePublished = UUID.randomUUID()
    private val courseDraft = UUID.randomUUID()
    private val courseCompleted = UUID.randomUUID()
    private val courseTenantB = UUID.randomUUID()
    private val lesson1 = UUID.randomUUID()
    private val lessonTenantB = UUID.randomUUID()
    private val pathId = UUID.randomUUID()

    @BeforeEach
    fun setUp() {
        connection = DriverManager.getConnection(
            "jdbc:h2:mem:global_curr_${UUID.randomUUID()};MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE"
        )
        connection.createStatement().use { stmt ->
            listOf(
                """
                CREATE TABLE organizations (
                    id UUID PRIMARY KEY,
                    name VARCHAR(255) NOT NULL,
                    domain VARCHAR(255) NOT NULL,
                    status VARCHAR(50) NOT NULL,
                    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """.trimIndent(),
                """
                CREATE TABLE profiles (
                    id UUID PRIMARY KEY,
                    email VARCHAR(255) NOT NULL,
                    full_name VARCHAR(255),
                    status VARCHAR(50) NOT NULL,
                    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """.trimIndent(),
                """
                CREATE TABLE curriculum_frameworks (
                    id UUID PRIMARY KEY,
                    code VARCHAR(100) UNIQUE NOT NULL,
                    country_code VARCHAR(8),
                    education_system VARCHAR(100) NOT NULL,
                    program_type VARCHAR(40) NOT NULL DEFAULT 'SELF_PACED',
                    stage VARCHAR(60) NOT NULL DEFAULT 'ALL',
                    grade_level VARCHAR(60),
                    semester VARCHAR(40),
                    language_code VARCHAR(16) NOT NULL DEFAULT 'ar',
                    title_ar VARCHAR(255) NOT NULL,
                    title_en VARCHAR(255) NOT NULL,
                    description_ar TEXT NOT NULL DEFAULT '',
                    description_en TEXT NOT NULL DEFAULT '',
                    availability_status VARCHAR(30) NOT NULL DEFAULT 'COMING_SOON',
                    license_type VARCHAR(80),
                    source_attribution TEXT,
                    source_url TEXT,
                    verification_status VARCHAR(30) NOT NULL DEFAULT 'UNVERIFIED',
                    sort_order INT NOT NULL DEFAULT 0,
                    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """.trimIndent(),
                """
                CREATE TABLE courses (
                    id UUID PRIMARY KEY,
                    organization_id UUID NOT NULL REFERENCES organizations(id),
                    title VARCHAR(255) NOT NULL,
                    description TEXT,
                    category VARCHAR(100),
                    level VARCHAR(50) DEFAULT 'مبتدئ',
                    difficulty VARCHAR(50),
                    total_modules INT DEFAULT 0,
                    duration_minutes INT DEFAULT 0,
                    icon_url TEXT,
                    status VARCHAR(50) DEFAULT 'published',
                    title_en VARCHAR(255),
                    description_en TEXT,
                    target_age_group VARCHAR(40) DEFAULT 'ALL',
                    discipline VARCHAR(60) DEFAULT 'MATH',
                    content_status VARCHAR(40) DEFAULT 'PUBLISHED',
                    is_offline_downloadable BOOLEAN DEFAULT TRUE,
                    program_type VARCHAR(40) DEFAULT 'SELF_PACED',
                    country_code VARCHAR(8),
                    education_system VARCHAR(100),
                    stage VARCHAR(60),
                    grade_level VARCHAR(60),
                    semester VARCHAR(40),
                    language_code VARCHAR(16) DEFAULT 'ar',
                    license_type VARCHAR(80),
                    source_attribution TEXT,
                    source_url TEXT,
                    verification_status VARCHAR(30) DEFAULT 'UNVERIFIED',
                    curriculum_framework_id UUID REFERENCES curriculum_frameworks(id),
                    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """.trimIndent(),
                """
                CREATE TABLE course_units (
                    id UUID PRIMARY KEY,
                    course_id UUID NOT NULL REFERENCES courses(id),
                    title_ar VARCHAR(255) NOT NULL,
                    title_en VARCHAR(255),
                    description_ar TEXT DEFAULT '',
                    description_en TEXT,
                    unit_order INT NOT NULL,
                    UNIQUE (course_id, unit_order)
                )
                """.trimIndent(),
                """
                CREATE TABLE lessons (
                    id UUID PRIMARY KEY,
                    course_id UUID NOT NULL REFERENCES courses(id),
                    title VARCHAR(255) NOT NULL,
                    content TEXT,
                    module_order INT NOT NULL,
                    estimated_minutes INT DEFAULT 10,
                    audio_url TEXT,
                    title_en VARCHAR(255),
                    content_en TEXT,
                    lesson_type VARCHAR(40) DEFAULT 'INTERACTIVE',
                    video_url TEXT,
                    interactive_payload_json TEXT,
                    skills_gained TEXT,
                    unit_id UUID REFERENCES course_units(id),
                    topic_tag VARCHAR(120),
                    license_type VARCHAR(80),
                    source_attribution TEXT,
                    source_url TEXT,
                    created_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """.trimIndent(),
                """
                CREATE TABLE enrollments (
                    id UUID PRIMARY KEY,
                    organization_id UUID NOT NULL,
                    user_id UUID NOT NULL,
                    course_id UUID NOT NULL,
                    status VARCHAR(40) NOT NULL DEFAULT 'enrolled',
                    progress_percent FLOAT NOT NULL DEFAULT 0.0,
                    completed_lessons INT NOT NULL DEFAULT 0,
                    enrolled_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    last_accessed_at TIMESTAMP,
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    UNIQUE (user_id, course_id)
                )
                """.trimIndent(),
                """
                CREATE TABLE progress_records (
                    id UUID PRIMARY KEY,
                    user_id UUID NOT NULL,
                    lesson_id UUID NOT NULL,
                    completed BOOLEAN NOT NULL DEFAULT FALSE,
                    UNIQUE (user_id, lesson_id)
                )
                """.trimIndent(),
                """
                CREATE TABLE course_bookmarks (
                    id UUID PRIMARY KEY,
                    user_id UUID NOT NULL,
                    course_id UUID NOT NULL,
                    bookmarked_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    UNIQUE (user_id, course_id)
                )
                """.trimIndent(),
                """
                CREATE TABLE user_learning_resume (
                    id UUID PRIMARY KEY,
                    user_id UUID NOT NULL,
                    course_id UUID NOT NULL,
                    last_lesson_id UUID NOT NULL,
                    last_position_seconds INT NOT NULL DEFAULT 0,
                    updated_at TIMESTAMP NOT NULL DEFAULT NOW(),
                    UNIQUE (user_id, course_id)
                )
                """.trimIndent(),
                """
                CREATE TABLE learning_paths (
                    id UUID PRIMARY KEY,
                    organization_id UUID NOT NULL,
                    title_ar VARCHAR(255) NOT NULL,
                    title_en VARCHAR(255) NOT NULL,
                    description_ar TEXT NOT NULL,
                    description_en TEXT NOT NULL,
                    target_discipline VARCHAR(60) NOT NULL,
                    target_level VARCHAR(60) NOT NULL,
                    target_age_group VARCHAR(40) NOT NULL,
                    total_courses INT NOT NULL DEFAULT 0,
                    estimated_total_hours INT NOT NULL DEFAULT 0,
                    icon_name VARCHAR(60) NOT NULL DEFAULT 'school',
                    status VARCHAR(40) NOT NULL DEFAULT 'PUBLISHED',
                    created_at TIMESTAMP NOT NULL DEFAULT NOW()
                )
                """.trimIndent(),
                """
                CREATE TABLE learning_path_courses (
                    path_id UUID NOT NULL REFERENCES learning_paths(id),
                    course_id UUID NOT NULL REFERENCES courses(id),
                    step_order INT NOT NULL DEFAULT 1,
                    PRIMARY KEY (path_id, course_id)
                )
                """.trimIndent(),
                """
                CREATE TABLE skills_mastery (
                    id UUID PRIMARY KEY,
                    user_id UUID NOT NULL,
                    skill_code VARCHAR(80) NOT NULL,
                    skill_name_ar VARCHAR(120) NOT NULL,
                    skill_name_en VARCHAR(120) NOT NULL,
                    discipline VARCHAR(60) NOT NULL,
                    mastery_score INT NOT NULL DEFAULT 0
                )
                """.trimIndent()
            ).forEach(stmt::execute)
        }

        // Seed organizations & profiles
        connection.prepareStatement("INSERT INTO organizations (id, name, domain, status) VALUES (?, ?, ?, 'active')").use { stmt ->
            stmt.setObject(1, tenantA); stmt.setString(2, "Org A"); stmt.setString(3, "a.edu"); stmt.executeUpdate()
            stmt.setObject(1, tenantB); stmt.setString(2, "Org B"); stmt.setString(3, "b.edu"); stmt.executeUpdate()
        }
        connection.prepareStatement("INSERT INTO profiles (id, email, full_name, status) VALUES (?, ?, ?, 'active')").use { stmt ->
            stmt.setObject(1, userA); stmt.setString(2, "a@a.edu"); stmt.setString(3, "User A"); stmt.executeUpdate()
            stmt.setObject(1, userB); stmt.setString(2, "b@b.edu"); stmt.setString(3, "User B"); stmt.executeUpdate()
        }

        // Seed frameworks: one linked to a published course, one with zero courses (must remain COMING_SOON)
        connection.prepareStatement(
            """
            INSERT INTO curriculum_frameworks (id, code, country_code, education_system, program_type, stage, grade_level, semester, language_code, title_ar, title_en, availability_status, sort_order)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { stmt ->
            stmt.setObject(1, frameworkSa); stmt.setString(2, "SA_MOE"); stmt.setString(3, "SA")
            stmt.setString(4, "SA_MOE"); stmt.setString(5, "SCHOOL"); stmt.setString(6, "HIGH")
            stmt.setString(7, "G10"); stmt.setString(8, "SEM1"); stmt.setString(9, "ar")
            stmt.setString(10, "المنهج السعودي"); stmt.setString(11, "Saudi Curriculum")
            stmt.setString(12, "COMING_SOON"); stmt.setInt(13, 1); stmt.executeUpdate()

            stmt.setObject(1, frameworkGlobal); stmt.setString(2, "INTL_UNI"); stmt.setString(3, null)
            stmt.setString(4, "GLOBAL_UNI"); stmt.setString(5, "UNIVERSITY"); stmt.setString(6, "UNDERGRAD")
            stmt.setString(7, null); stmt.setString(8, null); stmt.setString(9, "en")
            stmt.setString(10, "مسار جامعي عالمي"); stmt.setString(11, "Global University Track")
            stmt.setString(12, "AVAILABLE"); stmt.setInt(13, 2); stmt.executeUpdate()
        }

        // Seed courses
        connection.prepareStatement(
            """
            INSERT INTO courses (id, organization_id, title, description, title_en, category, discipline, target_age_group, content_status, program_type, country_code, education_system, stage, grade_level, semester, language_code, license_type, source_attribution, source_url, verification_status, curriculum_framework_id)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent()
        ).use { stmt ->
            // Published SCHOOL course in tenantA linked to frameworkSa
            stmt.setObject(1, coursePublished); stmt.setObject(2, tenantA)
            stmt.setString(3, "الجبر المتقدم"); stmt.setString(4, "دورة جبر"); stmt.setString(5, "Advanced Algebra")
            stmt.setString(6, "Math"); stmt.setString(7, "MATH"); stmt.setString(8, "TEENS")
            stmt.setString(9, "PUBLISHED"); stmt.setString(10, "SCHOOL"); stmt.setString(11, "SA")
            stmt.setString(12, "SA_MOE"); stmt.setString(13, "HIGH"); stmt.setString(14, "G10")
            stmt.setString(15, "SEM1"); stmt.setString(16, "ar"); stmt.setString(17, "CC-BY-4.0")
            stmt.setString(18, "Open Educational Resource"); stmt.setString(19, "https://example.org/algebra")
            stmt.setString(20, "VERIFIED"); stmt.setObject(21, frameworkSa); stmt.executeUpdate()

            // Draft course in tenantA
            stmt.setObject(1, courseDraft); stmt.setObject(2, tenantA)
            stmt.setString(3, "مسودة فيزياء"); stmt.setString(4, "قيد الإعداد"); stmt.setString(5, "Draft Physics")
            stmt.setString(6, "Science"); stmt.setString(7, "SCIENCE"); stmt.setString(8, "ALL")
            stmt.setString(9, "DRAFT"); stmt.setString(10, "SELF_PACED"); stmt.setString(11, null)
            stmt.setString(12, null); stmt.setString(13, null); stmt.setString(14, null)
            stmt.setString(15, null); stmt.setString(16, "ar"); stmt.setString(17, null)
            stmt.setString(18, null); stmt.setString(19, null)
            stmt.setString(20, "UNVERIFIED"); stmt.setObject(21, null); stmt.executeUpdate()

            // Completed published course in tenantA (should be excluded from recommendations)
            stmt.setObject(1, courseCompleted); stmt.setObject(2, tenantA)
            stmt.setString(3, "أساسيات الحساب"); stmt.setString(4, "مكتمل"); stmt.setString(5, "Arithmetic Basics")
            stmt.setString(6, "Math"); stmt.setString(7, "MATH"); stmt.setString(8, "ALL")
            stmt.setString(9, "PUBLISHED"); stmt.setString(10, "SELF_PACED"); stmt.setString(11, null)
            stmt.setString(12, null); stmt.setString(13, null); stmt.setString(14, null)
            stmt.setString(15, null); stmt.setString(16, "ar"); stmt.setString(17, null)
            stmt.setString(18, null); stmt.setString(19, null)
            stmt.setString(20, "VERIFIED"); stmt.setObject(21, null); stmt.executeUpdate()

            // Tenant B course (must never leak into tenantA)
            stmt.setObject(1, courseTenantB); stmt.setObject(2, tenantB)
            stmt.setString(3, "مقرر مدرسة أخرى"); stmt.setString(4, "سري"); stmt.setString(5, "Other Tenant Course")
            stmt.setString(6, "Math"); stmt.setString(7, "MATH"); stmt.setString(8, "ALL")
            stmt.setString(9, "PUBLISHED"); stmt.setString(10, "SCHOOL"); stmt.setString(11, "SA")
            stmt.setString(12, "SA_MOE"); stmt.setString(13, "HIGH"); stmt.setString(14, "G10")
            stmt.setString(15, "SEM1"); stmt.setString(16, "ar"); stmt.setString(17, null)
            stmt.setString(18, null); stmt.setString(19, null)
            stmt.setString(20, "UNVERIFIED"); stmt.setObject(21, null); stmt.executeUpdate()
        }

        // Seed lessons
        connection.prepareStatement(
            "INSERT INTO lessons (id, course_id, title, content, module_order, lesson_type, topic_tag) VALUES (?, ?, ?, ?, ?, ?, ?)"
        ).use { stmt ->
            stmt.setObject(1, lesson1); stmt.setObject(2, coursePublished)
            stmt.setString(3, "المعادلات الخطية"); stmt.setString(4, "شرح المعادلات"); stmt.setInt(5, 1)
            stmt.setString(6, "SIMULATION"); stmt.setString(7, "Linear Equations"); stmt.executeUpdate()

            stmt.setObject(1, lessonTenantB); stmt.setObject(2, courseTenantB)
            stmt.setString(3, "درس خارجي"); stmt.setString(4, "خارجي"); stmt.setInt(5, 1)
            stmt.setString(6, "TEXT"); stmt.setString(7, "External"); stmt.executeUpdate()
        }

        // Mark courseCompleted as 100% completed for userA
        connection.prepareStatement(
            "INSERT INTO enrollments (id, organization_id, user_id, course_id, status, progress_percent, completed_lessons) VALUES (?, ?, ?, ?, 'completed', 100.0, 1)"
        ).use { stmt ->
            stmt.setObject(1, UUID.randomUUID()); stmt.setObject(2, tenantA); stmt.setObject(3, userA); stmt.setObject(4, courseCompleted); stmt.executeUpdate()
        }

        // Seed low MATH skill mastery for userA so Advanced Algebra is recommended
        connection.prepareStatement(
            "INSERT INTO skills_mastery (id, user_id, skill_code, skill_name_ar, skill_name_en, discipline, mastery_score) VALUES (?, ?, 'alg', 'الجبر', 'Algebra', 'MATH', 35)"
        ).use { stmt ->
            stmt.setObject(1, UUID.randomUUID()); stmt.setObject(2, userA); stmt.executeUpdate()
        }

        // Seed learning path + course join
        connection.prepareStatement(
            "INSERT INTO learning_paths (id, organization_id, title_ar, title_en, description_ar, description_en, target_discipline, target_level, target_age_group, total_courses, estimated_total_hours) VALUES (?, ?, 'مسار الرياضيات', 'Math Path', 'وصف', 'Desc', 'MATH', 'HIGH', 'TEENS', 1, 10)"
        ).use { stmt ->
            stmt.setObject(1, pathId); stmt.setObject(2, tenantA); stmt.executeUpdate()
        }
        connection.prepareStatement(
            "INSERT INTO learning_path_courses (path_id, course_id, step_order) VALUES (?, ?, 1)"
        ).use { stmt ->
            stmt.setObject(1, pathId); stmt.setObject(2, coursePublished); stmt.executeUpdate()
        }
    }

    @AfterEach
    fun tearDown() {
        connection.close()
    }

    @Test
    fun `url and country code validation rejects unsafe schemes and malformed codes`() {
        assertTrue(CourseValidation.isSafeHttpUrl("https://example.org/resource"))
        assertTrue(CourseValidation.isSafeHttpUrl("http://oer.example.org/lesson"))
        assertFalse(CourseValidation.isSafeHttpUrl("javascript:alert(1)"))
        assertFalse(CourseValidation.isSafeHttpUrl("data:text/html,<script>alert(1)</script>"))
        assertFalse(CourseValidation.isSafeHttpUrl("file:///etc/passwd"))
        assertFalse(CourseValidation.isSafeHttpUrl("https://"))
        // Blank URLs are allowed for optional unset fields
        assertTrue(CourseValidation.isSafeHttpUrl(""))

        assertTrue(CourseValidation.isValidCountryCode("SA"))
        assertTrue(CourseValidation.isValidCountryCode("eg"))
        assertFalse(CourseValidation.isValidCountryCode("SAU"))
        assertFalse(CourseValidation.isValidCountryCode("1A"))
        assertEquals("SA", CourseValidation.normalizeCountryCode(" sa "))
    }

    @Test
    fun `multi-dimensional filtering excludes drafts and other tenants`() {
        val filtered = repository.getCoursesForTenant(
            connection,
            tenantA,
            userA,
            filters = CourseFilterParams(
                programType = "SCHOOL",
                countryCode = "SA",
                educationSystem = "SA_MOE",
                stage = "HIGH",
                gradeLevel = "G10",
                semester = "SEM1",
                language = "ar"
            )
        )
        assertEquals(1, filtered.size)
        assertEquals(coursePublished.toString(), filtered.first().id)
        assertEquals("CC-BY-4.0", filtered.first().licenseType)
        assertEquals("VERIFIED", filtered.first().verificationStatus)

        val withDrafts = repository.getCoursesForTenant(
            connection,
            tenantA,
            userA,
            filters = CourseFilterParams(includeDrafts = true)
        )
        assertTrue(withDrafts.any { it.id == courseDraft.toString() })
        assertFalse(withDrafts.any { it.id == courseTenantB.toString() })
    }

    @Test
    fun `curriculum frameworks report honest availability derived from published courses`() {
        val frameworks = repository.getCurriculumFrameworks(connection, tenantId = tenantA)
        val sa = frameworks.first { it.code == "SA_MOE" }
        val intl = frameworks.first { it.code == "INTL_UNI" }

        // Even though DB row had COMING_SOON, it has 1 real published course in tenantA
        assertEquals("AVAILABLE", sa.availabilityStatus)
        assertEquals(1, sa.publishedCoursesCount)

        // Even though DB row had AVAILABLE, it has 0 published courses -> must stay COMING_SOON honestly
        assertEquals("COMING_SOON", intl.availabilityStatus)
        assertEquals(0, intl.publishedCoursesCount)
    }

    @Test
    fun `course units creation and cross-tenant isolation work correctly`() {
        val created = repository.createCourseUnit(
            connection,
            coursePublished,
            tenantA,
            CreateCourseUnitRequestDto(titleAr = "الوحدة الأولى", titleEn = "Unit 1", unitOrder = 1)
        )
        assertTrue(created is CreateUnitResult.Success)
        val unit = (created as CreateUnitResult.Success).unit
        assertEquals("الوحدة الأولى", unit.titleAr)

        val crossTenant = repository.createCourseUnit(
            connection,
            courseTenantB,
            tenantA,
            CreateCourseUnitRequestDto(titleAr = "اختراق")
        )
        assertTrue(crossTenant is CreateUnitResult.CourseNotFound)

        val units = repository.getCourseUnits(connection, coursePublished, tenantA)
        assertEquals(1, units.size)
        assertEquals(unit.id, units.first().id)
    }

    @Test
    fun `enrollment is idempotent on published course and rejects drafts and other tenants`() {
        val first = repository.enrollInCourse(connection, coursePublished, tenantA, userA)
        assertTrue(first is EnrollCourseResult.Success)
        assertFalse((first as EnrollCourseResult.Success).enrollment.alreadyEnrolled)

        connection.prepareStatement(
            "SELECT organization_id FROM enrollments WHERE user_id = ? AND course_id = ?"
        ).use { stmt ->
            stmt.setObject(1, userA)
            stmt.setObject(2, coursePublished)
            stmt.executeQuery().use { rs ->
                assertTrue(rs.next())
                assertEquals(tenantA, rs.getObject("organization_id", UUID::class.java))
            }
        }

        val second = repository.enrollInCourse(connection, coursePublished, tenantA, userA)
        assertTrue(second is EnrollCourseResult.Success)
        assertTrue((second as EnrollCourseResult.Success).enrollment.alreadyEnrolled)

        val draftEnroll = repository.enrollInCourse(connection, courseDraft, tenantA, userA)
        assertTrue(draftEnroll is EnrollCourseResult.CourseNotPublished)

        val crossTenant = repository.enrollInCourse(connection, courseTenantB, tenantA, userA)
        assertTrue(crossTenant is EnrollCourseResult.CourseNotFound)
    }

    @Test
    fun `bookmarks and learning resume strictly reject cross-tenant courses and mismatched lessons`() {
        val badBookmark = repository.toggleCourseBookmark(connection, courseTenantB, userA, tenantA)
        assertNull(badBookmark)

        val badResumeCourse = repository.saveLearningResume(
            connection,
            courseTenantB,
            userA,
            SaveResumeRequestDto(lastLessonId = lessonTenantB.toString(), lastPositionSeconds = 42),
            tenantA
        )
        assertFalse(badResumeCourse)

        val badResumeLessonMismatch = repository.saveLearningResume(
            connection,
            coursePublished,
            userA,
            SaveResumeRequestDto(lastLessonId = lessonTenantB.toString(), lastPositionSeconds = 42),
            tenantA
        )
        assertFalse(badResumeLessonMismatch)

        val goodResume = repository.saveLearningResume(
            connection,
            coursePublished,
            userA,
            SaveResumeRequestDto(lastLessonId = lesson1.toString(), lastPositionSeconds = 75),
            tenantA
        )
        assertTrue(goodResume)

        val loaded = repository.getLearningResume(connection, coursePublished, userA, tenantA)
        assertNotNull(loaded)
        assertEquals(75, loaded!!.lastPositionSeconds)
        assertEquals(lesson1.toString(), loaded.lastLessonId)
    }

    @Test
    fun `learning paths join linked courses and recommendations exclude completed courses`() {
        val paths = repository.getLearningPaths(connection, tenantA)
        assertEquals(1, paths.size)
        assertEquals(1, paths.first().courses.size)
        assertEquals(coursePublished.toString(), paths.first().courses.first().id)

        val recs = repository.getSmartRecommendations(connection, tenantA, userA)
        assertTrue(recs.any { it.courseId == coursePublished.toString() })
        assertFalse(recs.any { it.courseId == courseCompleted.toString() })
        assertFalse(recs.any { it.courseId == courseDraft.toString() })
        assertFalse(recs.any { it.courseId == courseTenantB.toString() })
    }

    @Test
    fun `curriculum framework creation and update enforce duplicate check and honest availability`() {
        val dup = repository.createCurriculumFramework(
            connection,
            CreateCurriculumFrameworkRequestDto(
                code = "sa_moe",
                countryCode = "SA",
                educationSystem = "SA_MOE",
                programType = "SCHOOL",
                stage = "PRIMARY",
                titleAr = "مكرر",
                titleEn = "Duplicate"
            )
        )
        assertTrue(dup is CreateFrameworkResult.DuplicateCode)

        val created = repository.createCurriculumFramework(
            connection,
            CreateCurriculumFrameworkRequestDto(
                code = "EG-MOE-PREP",
                countryCode = "eg",
                educationSystem = "NATIONAL_K12",
                programType = "SCHOOL",
                stage = "PREPARATORY",
                titleAr = "المنهج المصري - الإعدادي",
                titleEn = "Egyptian Curriculum - Prep",
                availabilityStatus = "AVAILABLE",
                licenseType = "CC-BY-4.0",
                sourceUrl = "https://example.org/eg",
                verificationStatus = "REVIEW_PENDING"
            ),
            tenantId = tenantA
        )
        assertTrue(created is CreateFrameworkResult.Success)
        val fw = (created as CreateFrameworkResult.Success).framework
        assertEquals("EG", fw.countryCode)
        // Zero published courses -> must stay COMING_SOON even if caller requested AVAILABLE
        assertEquals("COMING_SOON", fw.availabilityStatus)
        assertEquals(0, fw.publishedCoursesCount)

        // Update metadata on existing frameworkSa which has 1 real published course -> AVAILABLE
        val updated = repository.updateCurriculumFramework(
            connection,
            frameworkSa,
            UpdateCurriculumFrameworkRequestDto(
                verificationStatus = "VERIFIED",
                sourceAttribution = "Official Licensed Curriculum"
            ),
            tenantId = tenantA
        )
        assertTrue(updated is UpdateFrameworkResult.Success)
        val updatedFw = (updated as UpdateFrameworkResult.Success).framework
        assertEquals("AVAILABLE", updatedFw.availabilityStatus)
        assertEquals("VERIFIED", updatedFw.verificationStatus)
        assertEquals(1, updatedFw.publishedCoursesCount)

        val missing = repository.updateCurriculumFramework(
            connection,
            UUID.randomUUID(),
            UpdateCurriculumFrameworkRequestDto(titleEn = "Nope")
        )
        assertTrue(missing is UpdateFrameworkResult.NotFound)
    }

    @Test
    fun `course create and update validate curriculumFrameworkId and allow unlinking`() {
        var threwMalformed = false
        try {
            repository.createCourse(
                connection,
                tenantA,
                CreateCourseRequestDto(
                    title = "Bad FW Course",
                    curriculumFrameworkId = "not-a-uuid"
                )
            )
        } catch (_: InvalidCurriculumFrameworkException) {
            threwMalformed = true
        }
        assertTrue(threwMalformed)

        var threwMissing = false
        try {
            repository.createCourse(
                connection,
                tenantA,
                CreateCourseRequestDto(
                    title = "Missing FW Course",
                    curriculumFrameworkId = UUID.randomUUID().toString()
                )
            )
        } catch (_: InvalidCurriculumFrameworkException) {
            threwMissing = true
        }
        assertTrue(threwMissing)

        val linked = repository.createCourse(
            connection,
            tenantA,
            CreateCourseRequestDto(
                title = "Linked Course",
                programType = "SCHOOL",
                countryCode = "SA",
                curriculumFrameworkId = frameworkSa.toString()
            )
        )
        assertEquals(frameworkSa.toString(), linked.curriculumFrameworkId)

        val unlinked = repository.updateCourse(
            connection,
            UUID.fromString(linked.id),
            tenantA,
            userA,
            UpdateCourseRequestDto(curriculumFrameworkId = "")
        )
        assertNotNull(unlinked)
        assertNull(unlinked!!.curriculumFrameworkId)
    }
}
