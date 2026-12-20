package com.rtiqa.backend.database

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class ReleaseSchemaContractTest {

    private val migrationDir = File("src/main/resources/db/migration")

    @Test
    fun `migration directory has no duplicate version numbers`() {
        assertTrue(migrationDir.isDirectory, "Expected migration directory at ${migrationDir.absolutePath}")
        val versionRegex = Regex("^V(\\d+)__[a-z0-9_]+\\.sql$")
        val files = migrationDir.listFiles { f -> f.isFile && f.name.endsWith(".sql") }
            ?.map { it.name }
            ?.sorted()
            ?: emptyList()
        assertTrue(files.isNotEmpty(), "Expected SQL migration files")

        val versions = files.map { file ->
            val match = versionRegex.matchEntire(file)
            assertTrue(match != null, "Migration filename does not follow V<N>__name.sql: $file")
            match!!.groupValues[1].toInt()
        }
        assertEquals(
            versions.size,
            versions.toSet().size,
            "Duplicate migration version numbers detected in $files"
        )
        assertEquals((1..versions.max()).toList(), versions.sorted(), "Migration versions must be contiguous starting at V1")
    }

    @Test
    fun `release manifest includes V1-V19 including the Logic Cup`() {
        val migrations = ReleaseSchema.migrations
        assertEquals(19, migrations.size)
        assertEquals("V19__logic_cup.sql", migrations[18])
        assertTrue(ReleaseSchema.logicCup)
        assertEquals("V15__games_server_sync_and_rls.sql", migrations[14])
        assertEquals("V16__math_round_scoring.sql", migrations[15])
        assertEquals("V17__unified_game_scoring.sql", migrations[16])
        assertEquals("V18__global_curriculum_hierarchy_and_authoring.sql", migrations[17])

        assertTrue(ReleaseSchema.gameSync)
        assertEquals(linkedSetOf("MATH_SPEED", "MEMORY_MATRIX"), ReleaseSchema.supportedGames)
        assertTrue(ReleaseSchema.globalCurriculum)
    }

    @Test
    fun `V18 global curriculum migration preserves V8 V10 V11 contracts`() {
        val v18File = File(migrationDir, "V18__global_curriculum_hierarchy_and_authoring.sql")
        assertTrue(v18File.isFile, "Expected V18 migration candidate to exist")
        val sql = v18File.readText()

        // Must preserve V8 composite tenant FK column on enrollments
        assertTrue(sql.contains("GRANT INSERT(id, organization_id, user_id, course_id, status, progress_percent, completed_lessons, enrolled_at)"))
        assertTrue(sql.contains("organization_id = (SELECT tenant())"))
        assertTrue(sql.contains("CREATE POLICY enroll_self_rejoin ON enrollments FOR UPDATE"))

        // Must restore explicit INSERT grants for extended columns revoked by V11
        assertTrue(sql.contains("GRANT INSERT(\n    title_en, description_en, target_age_group, discipline, content_status, is_offline_downloadable,"))
        assertTrue(sql.contains("GRANT INSERT(\n    title_en, content_en, lesson_type, video_url, interactive_payload_json, skills_gained,"))

        // Must NOT re-create policies already owned by V9
        assertFalse(sql.contains("CREATE POLICY bookmark_write"))
        assertFalse(sql.contains("CREATE POLICY resume_write"))

        // Must preserve security_invoker views and V10 leading column orders
        assertTrue(sql.contains("CREATE OR REPLACE VIEW localized_courses WITH (security_invoker = true)"))
        assertTrue(sql.contains("CREATE OR REPLACE VIEW localized_lessons WITH (security_invoker = true)"))
        val coursesViewIdx = sql.indexOf("CREATE OR REPLACE VIEW localized_courses")
        val coursesViewBlock = sql.substring(coursesViewIdx, sql.indexOf("FROM courses c", coursesViewIdx))
        assertTrue(
            coursesViewBlock.indexOf("c.id,") < coursesViewBlock.indexOf("c.organization_id,") &&
                coursesViewBlock.indexOf("c.organization_id,") < coursesViewBlock.indexOf("AS title,") &&
                coursesViewBlock.indexOf("AS description,") < coursesViewBlock.indexOf("c.category,") &&
                coursesViewBlock.indexOf("c.icon_url,") < coursesViewBlock.indexOf("c.created_at,") &&
                coursesViewBlock.indexOf("c.created_at,") < coursesViewBlock.indexOf("c.discipline,")
        )

        val lessonsViewIdx = sql.indexOf("CREATE OR REPLACE VIEW localized_lessons")
        val lessonsViewBlock = sql.substring(lessonsViewIdx, sql.indexOf("FROM lessons l", lessonsViewIdx))
        assertTrue(
            lessonsViewBlock.indexOf("l.id,") < lessonsViewBlock.indexOf("l.course_id,") &&
                lessonsViewBlock.indexOf("l.course_id,") < lessonsViewBlock.indexOf("AS title,") &&
                lessonsViewBlock.indexOf("AS content,") < lessonsViewBlock.indexOf("l.module_order,") &&
                lessonsViewBlock.indexOf("l.audio_url,") < lessonsViewBlock.indexOf("l.estimated_minutes,") &&
                lessonsViewBlock.indexOf("l.estimated_minutes,") < lessonsViewBlock.indexOf("l.created_at,")
        )
    }

    @Test
    fun `V18 migration satisfies static RLS least-privilege and ops verification checks`() {
        val v18Sql = File(migrationDir, "V18__global_curriculum_hierarchy_and_authoring.sql").readText()
        val createdTables = Regex("CREATE TABLE\\s+([a-z_]+)", RegexOption.IGNORE_CASE)
            .findAll(v18Sql)
            .map { it.groupValues[1].lowercase() }
            .toList()
        assertTrue(createdTables.containsAll(listOf("curriculum_frameworks", "course_units")))
        createdTables.forEach { table ->
            assertTrue(
                v18Sql.contains("ALTER TABLE $table ENABLE ROW LEVEL SECURITY"),
                "Expected RLS enabled on $table in V18"
            )
        }
        assertFalse(v18Sql.contains("SECURITY DEFINER", ignoreCase = true), "V18 must not introduce SECURITY DEFINER")
        assertFalse(Regex("GRANT\\b[^;]*\\bTO\\s+PUBLIC\\b", RegexOption.IGNORE_CASE).containsMatchIn(v18Sql), "V18 must not grant to PUBLIC")
        assertTrue(v18Sql.contains("organization_id = (SELECT tenant())"))
        assertTrue(v18Sql.contains("CONSTRAINT unique_course_unit_id_course UNIQUE (id, course_id)"))
        assertTrue(v18Sql.contains("CONSTRAINT fk_lessons_unit_same_course"))
        assertTrue(v18Sql.contains("FOREIGN KEY (unit_id, course_id)"))
        assertTrue(v18Sql.contains("REFERENCES course_units (id, course_id)"))
        assertTrue(v18Sql.contains("ON DELETE SET NULL (unit_id)"))

        val verifyLocal = File("ops/verify-local.sql").readText()
        assertTrue(verifyLocal.contains("current_setting('app.release')::int >= 18"))
        assertTrue(verifyLocal.contains("curriculum_frameworks"))
        assertTrue(verifyLocal.contains("course_units"))
        assertTrue(verifyLocal.contains("Student enrolled in DRAFT course"))
        assertTrue(verifyLocal.contains("Student enrolled in foreign-tenant course"))
        assertTrue(verifyLocal.contains("Lesson linked to unit of a different course"))
        assertTrue(verifyLocal.contains("Deleting course unit did not preserve lesson with null unit_id"))
    }
}
