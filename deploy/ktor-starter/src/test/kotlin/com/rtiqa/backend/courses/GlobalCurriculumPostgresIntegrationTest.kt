package com.rtiqa.backend.courses

import com.rtiqa.backend.database.ReleaseSchema
import com.rtiqa.backend.database.applyReleaseSchema
import com.rtiqa.backend.database.openReleaseFixture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.sql.SQLException
import java.util.UUID

@Tag("postgres-integration")
class GlobalCurriculumPostgresIntegrationTest {

    @Test
    fun `course repository honors V18 RLS, composite unit FK, dropped rejoin, suspended block, and localization on PostgreSQL 17`() {
        assertTrue(ReleaseSchema.globalCurriculum, "Expected V18 global curriculum release")
        val repo = CourseRepository(localized = true, extendedCatalog = true)

        openReleaseFixture().use { conn ->
            conn.autoCommit = false
            try {
                applyReleaseSchema(conn)

                val tenantA = UUID.randomUUID()
                val tenantB = UUID.randomUUID()
                val adminId = UUID.randomUUID()
                val teacherId = UUID.randomUUID()
                val studentId = UUID.randomUUID()
                val coursePublished = UUID.randomUUID()
                val courseDraft = UUID.randomUUID()
                val courseOtherTenant = UUID.randomUUID()
                val lessonPublished = UUID.randomUUID()
                val lessonDraft = UUID.randomUUID()
                val unitDraft = UUID.randomUUID()

                // Seed auth users, sessions, profiles, child-safety clearances, orgs, and memberships as fixture owner
                for (uid in listOf(adminId, teacherId, studentId)) {
                    conn.prepareStatement("INSERT INTO auth.users(id) VALUES (?)").use {
                        it.setObject(1, uid); it.executeUpdate()
                    }
                    conn.prepareStatement("INSERT INTO auth.sessions(id, user_id) VALUES (?, ?)").use {
                        it.setObject(1, uid); it.setObject(2, uid); it.executeUpdate()
                    }
                    conn.prepareStatement("INSERT INTO mobile.profiles(id, email, name) VALUES (?, ?, ?)").use {
                        it.setObject(1, uid); it.setString(2, "$uid@example.invalid"); it.setString(3, "Fixture"); it.executeUpdate()
                    }
                    conn.prepareStatement("INSERT INTO mobile.user_child_safety(user_id) VALUES (?)").use {
                        it.setObject(1, uid); it.executeUpdate()
                    }
                    conn.prepareStatement(
                        "INSERT INTO mobile.safety_reviews(subject_id, kind, evidence_ref, policy_version, expires_at) VALUES (?, 'ADULT', gen_random_uuid(), 'v1', now() + interval '1 day')"
                    ).use {
                        it.setObject(1, uid); it.executeUpdate()
                    }
                }
                conn.prepareStatement("INSERT INTO mobile.organizations(id, name, slug) VALUES (?, ?, ?)").use { stmt ->
                    stmt.setObject(1, tenantA); stmt.setString(2, "School A"); stmt.setString(3, "school-a"); stmt.executeUpdate()
                    stmt.setObject(1, tenantB); stmt.setString(2, "School B"); stmt.setString(3, "school-b"); stmt.executeUpdate()
                }
                conn.prepareStatement("INSERT INTO mobile.organization_members(organization_id, user_id, role) VALUES (?, ?, ?)").use { stmt ->
                    stmt.setObject(1, tenantA); stmt.setObject(2, adminId); stmt.setString(3, "ORG_ADMIN"); stmt.executeUpdate()
                    stmt.setObject(1, tenantA); stmt.setObject(2, teacherId); stmt.setString(3, "TEACHER"); stmt.executeUpdate()
                    stmt.setObject(1, tenantA); stmt.setObject(2, studentId); stmt.setString(3, "STUDENT"); stmt.executeUpdate()
                }
                conn.prepareStatement(
                    """
                    INSERT INTO mobile.courses(id, organization_id, title, content_status, program_type, country_code, education_system, stage, grade_level, semester, child_reviewed_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                    """.trimIndent()
                ).use { stmt ->
                    stmt.setObject(1, coursePublished); stmt.setObject(2, tenantA); stmt.setString(3, "الرياضيات العالمية")
                    stmt.setString(4, "PUBLISHED"); stmt.setString(5, "SCHOOL"); stmt.setString(6, "SA")
                    stmt.setString(7, "NATIONAL_K12"); stmt.setString(8, "PRIMARY"); stmt.setString(9, "G4"); stmt.setString(10, "SEM1")
                    stmt.executeUpdate()

                    stmt.setObject(1, courseDraft); stmt.setObject(2, tenantA); stmt.setString(3, "مسودة علوم")
                    stmt.setString(4, "DRAFT"); stmt.setString(5, "SCHOOL"); stmt.setString(6, "SA")
                    stmt.setString(7, "NATIONAL_K12"); stmt.setString(8, "PRIMARY"); stmt.setString(9, "G4"); stmt.setString(10, "SEM1")
                    stmt.executeUpdate()

                    stmt.setObject(1, courseOtherTenant); stmt.setObject(2, tenantB); stmt.setString(3, "Foreign Course")
                    stmt.setString(4, "PUBLISHED"); stmt.setString(5, "SELF_PACED"); stmt.setString(6, null)
                    stmt.setString(7, null); stmt.setString(8, null); stmt.setString(9, null); stmt.setString(10, null)
                    stmt.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO mobile.course_translations(course_id, locale, title, description) VALUES (?, 'fr', 'Maths Mondiales', 'Description FR')"
                ).use {
                    it.setObject(1, coursePublished); it.executeUpdate()
                }
                conn.prepareStatement(
                    "INSERT INTO mobile.lessons(id, course_id, title, content, module_order, child_reviewed_at) VALUES (?, ?, ?, ?, 1, now())"
                ).use {
                    it.setObject(1, lessonPublished); it.setObject(2, coursePublished)
                    it.setString(3, "الدرس الأول"); it.setString(4, "محتوى الدرس"); it.executeUpdate()
                }

                fun setContext(user: UUID, org: UUID, locale: String = "ar") {
                    conn.prepareStatement("SELECT set_config('app.current_user_id', ?, true), set_config('app.current_tenant_id', ?, true), set_config('app.locale', ?, true)").use {
                        it.setString(1, user.toString())
                        it.setString(2, org.toString())
                        it.setString(3, locale)
                        it.execute()
                    }
                }

                // 1. Switch to least-privilege runtime role as ORG_ADMIN
                conn.createStatement().use { it.execute("SET LOCAL ROLE rtiqa_runtime") }
                setContext(adminId, tenantA)
                val seededFrameworks = repo.getCurriculumFrameworks(conn, tenantId = tenantA)
                assertTrue(seededFrameworks.size >= 6)
                assertTrue(seededFrameworks.all { it.availabilityStatus == "COMING_SOON" && it.publishedCoursesCount == 0 })

                val createdFw = repo.createCurriculumFramework(
                    conn,
                    CreateCurriculumFrameworkRequestDto(
                        code = "PG17-TEST-FW",
                        countryCode = "SA",
                        educationSystem = "NATIONAL_K12",
                        programType = "SCHOOL",
                        stage = "PRIMARY",
                        titleAr = "إطار اختباري",
                        titleEn = "Test Framework",
                        availabilityStatus = "AVAILABLE"
                    ),
                    tenantId = tenantA
                )
                assertTrue(createdFw is CreateFrameworkResult.Success)
                assertEquals("COMING_SOON", (createdFw as CreateFrameworkResult.Success).framework.availabilityStatus)

                // 2. Switch to TEACHER: framework mutation denied, unit + lesson authoring allowed, cross-course unit FK rejected
                setContext(teacherId, tenantA)
                val spTeacherFw = conn.setSavepoint()
                val teacherFwDenied = try {
                    repo.createCurriculumFramework(
                        conn,
                        CreateCurriculumFrameworkRequestDto(
                            code = "TEACHER-BLOCKED",
                            educationSystem = "TEST",
                            programType = "SELF_PACED",
                            stage = "ALL",
                            titleAr = "مرفوض",
                            titleEn = "Denied"
                        )
                    )
                    false
                } catch (e: SQLException) {
                    e.sqlState == "42501"
                } finally {
                    conn.rollback(spTeacherFw)
                }
                assertTrue(teacherFwDenied, "Teacher must be denied framework INSERT by RLS/GRANTs")

                val unitRes = repo.createCourseUnit(
                    conn, courseDraft, tenantA,
                    CreateCourseUnitRequestDto(titleAr = "الوحدة الأولى", titleEn = "Unit 1", unitOrder = 1),
                    unitId = unitDraft
                )
                assertTrue(unitRes is CreateUnitResult.Success)

                val lessonRes = repo.createLesson(
                    conn, courseDraft, tenantA,
                    CreateLessonRequestDto(title = "درس ضمن وحدة", content = "شرح", unitId = unitDraft.toString(), lessonType = "SIMULATION"),
                    lessonId = lessonDraft
                )
                assertTrue(lessonRes is CreateLessonResult.Success)

                // Attempt raw SQL cross-course unit link to prove DB composite FK rejects it even bypassing repository check
                val spCrossFk = conn.setSavepoint()
                val crossFkRejected = try {
                    conn.prepareStatement(
                        "INSERT INTO lessons(id, course_id, unit_id, title, content, module_order, estimated_minutes) VALUES (?, ?, ?, 'X', 'Y', 2, 10)"
                    ).use {
                        it.setObject(1, UUID.randomUUID())
                        it.setObject(2, coursePublished)
                        it.setObject(3, unitDraft)
                        it.executeUpdate()
                    }
                    false
                } catch (e: SQLException) {
                    e.sqlState == "23503"
                } finally {
                    conn.rollback(spCrossFk)
                }
                assertTrue(crossFkRejected, "PostgreSQL composite FK fk_lessons_unit_same_course must reject cross-course unit_id")

                // 3. Switch to STUDENT: enroll in PUBLISHED, blocked from DRAFT/foreign tenant, localized view works
                setContext(studentId, tenantA, locale = "fr")
                val visibleCourses = repo.getCoursesForTenant(conn, tenantA, studentId)
                assertEquals(1, visibleCourses.size)
                assertEquals("Maths Mondiales", visibleCourses.first().title)

                val enrollPub = repo.enrollInCourse(conn, coursePublished, tenantA, studentId)
                assertTrue(enrollPub is EnrollCourseResult.Success)
                assertFalse((enrollPub as EnrollCourseResult.Success).enrollment.alreadyEnrolled)

                val enrollDraft = repo.enrollInCourse(conn, courseDraft, tenantA, studentId)
                assertTrue(enrollDraft is EnrollCourseResult.CourseNotFound || enrollDraft is EnrollCourseResult.CourseNotPublished)

                val enrollForeign = repo.enrollInCourse(conn, courseOtherTenant, tenantA, studentId)
                assertTrue(enrollForeign is EnrollCourseResult.CourseNotFound)

                // Complete lesson works while actively enrolled
                val completeActive = repo.completeLesson(conn, coursePublished, lessonPublished, tenantA, studentId, score = null, fraction = 1.0)
                assertTrue(completeActive is CompleteLessonResult.Success)

                // 4. Dropped learner cannot write progress, CAN rejoin
                conn.createStatement().use { it.execute("RESET ROLE") }
                conn.prepareStatement("UPDATE mobile.enrollments SET status = 'dropped' WHERE user_id = ? AND course_id = ?").use {
                    it.setObject(1, studentId); it.setObject(2, coursePublished); it.executeUpdate()
                }
                conn.createStatement().use { it.execute("SET LOCAL ROLE rtiqa_runtime") }
                setContext(studentId, tenantA)
                val completeDropped = repo.completeLesson(conn, coursePublished, lessonPublished, tenantA, studentId, score = null, fraction = 1.0)
                assertTrue(completeDropped is CompleteLessonResult.NotEnrolled)

                val rejoin = repo.enrollInCourse(conn, coursePublished, tenantA, studentId)
                assertTrue(rejoin is EnrollCourseResult.Success)
                assertEquals("enrolled", (rejoin as EnrollCourseResult.Success).enrollment.status)

                // 5. Suspended learner CANNOT self-reinstate
                conn.createStatement().use { it.execute("RESET ROLE") }
                conn.prepareStatement("UPDATE mobile.enrollments SET status = 'suspended' WHERE user_id = ? AND course_id = ?").use {
                    it.setObject(1, studentId); it.setObject(2, coursePublished); it.executeUpdate()
                }
                conn.createStatement().use { it.execute("SET LOCAL ROLE rtiqa_runtime") }
                setContext(studentId, tenantA)
                conn.prepareStatement("UPDATE enrollments SET status = 'enrolled' WHERE user_id = ? AND course_id = ?").use {
                    it.setObject(1, studentId); it.setObject(2, coursePublished)
                    assertEquals(0, it.executeUpdate(), "Suspended student must not self-reinstate")
                }

                // 6. Deleting a course unit preserves the lesson with unit_id = NULL
                conn.createStatement().use { it.execute("RESET ROLE") }
                conn.prepareStatement("DELETE FROM mobile.course_units WHERE id = ?").use {
                    it.setObject(1, unitDraft); it.executeUpdate()
                }
                conn.prepareStatement("SELECT course_id, unit_id FROM mobile.lessons WHERE id = ?").use { stmt ->
                    stmt.setObject(1, lessonDraft)
                    stmt.executeQuery().use { rs ->
                        assertTrue(rs.next())
                        assertEquals(courseDraft, rs.getObject("course_id", UUID::class.java))
                        assertNull(rs.getObject("unit_id"))
                    }
                }

                // Verify teacher view sees courseDraft and lesson without unit_id
                conn.createStatement().use { it.execute("SET LOCAL ROLE rtiqa_runtime") }
                setContext(teacherId, tenantA)
                val loadedDraft = repo.getCourseById(conn, courseDraft, tenantA, teacherId)
                assertNotNull(loadedDraft)
                assertTrue(loadedDraft!!.units.isEmpty())
            } finally {
                conn.rollback()
            }
        }
    }
}
