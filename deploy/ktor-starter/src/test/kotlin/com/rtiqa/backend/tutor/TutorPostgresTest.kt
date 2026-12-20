package com.rtiqa.backend.tutor

import com.rtiqa.backend.database.applyReleaseSchema
import com.rtiqa.backend.database.openReleaseFixture
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.UUID

@Tag("postgres-integration")
class TutorPostgresTest {
    @Test fun guardianReviewedStudentCanOnlyStudyReviewedMaterialWithCurrentPermission() {
        openReleaseFixture().use { db ->
            db.autoCommit = false
            try {
                applyReleaseSchema(db)
                fun exec(sql: String) { db.createStatement().use { it.execute(sql) } }
                val child = UUID.randomUUID()
                val guardian = UUID.randomUUID()
                val org = UUID.randomUUID()
                val course = UUID.randomUUID()
                val lesson = UUID.randomUUID()
                val sid = UUID.randomUUID()
                exec("""
                    INSERT INTO mobile.organizations(id,name,slug) VALUES ('$org','School','school');
                    INSERT INTO auth.users(id) VALUES ('$child'),('$guardian');
                    INSERT INTO auth.sessions(id,user_id) VALUES ('$sid','$child');
                    INSERT INTO mobile.profiles(id,name,email) VALUES ('$child','A','a@example.org'),('$guardian','B','b@example.org');
                    INSERT INTO mobile.user_child_safety(user_id) VALUES ('$child') ON CONFLICT DO NOTHING;
                    INSERT INTO mobile.organization_members(organization_id,user_id,role) VALUES ('$org','$child','STUDENT');
                    INSERT INTO mobile.courses(id,organization_id,title,child_reviewed_at) VALUES ('$course','$org','Reading',now());
                    INSERT INTO mobile.lessons(id,course_id,title,content,module_order)
                      VALUES ('$lesson','$course','Light','Sunlight shines on the leaves.',1);
                    SET LOCAL ROLE rtiqa_runtime;
                    SELECT set_config('app.current_user_id','$child',true), set_config('app.current_tenant_id','$org',true);
                """.trimIndent())
                assertFalse(SchoolAccess.permitted(db, sid))
                exec("""
                    RESET ROLE;
                    INSERT INTO mobile.safety_reviews(subject_id,kind,guardian_id,evidence_ref,policy_version,expires_at)
                    VALUES ('$guardian','ADULT',NULL,gen_random_uuid(),'v1',now()+interval '1 day'),
                           ('$child','GUARDIAN','$guardian',gen_random_uuid(),'v1',now()+interval '1 day');
                    SET LOCAL ROLE rtiqa_runtime;
                """.trimIndent())
                assertTrue(SchoolAccess.permitted(db, sid))
                assertFalse(SchoolAccess.permitted(db, UUID.randomUUID()))
                assertThrows(TutorFailure::class.java) { SchoolAccess.reviewedLesson(db, sid, lesson) }
                exec("RESET ROLE; UPDATE mobile.lessons SET child_reviewed_at=now() WHERE id='$lesson'; SET LOCAL ROLE rtiqa_runtime")
                assertEquals("Light", SchoolAccess.reviewedLesson(db, sid, lesson).title)
                exec("INSERT INTO mobile.privacy_requests(subject_id,action) VALUES ('$child','REVOKE_CONSENT')")
                assertFalse(SchoolAccess.permitted(db, sid))
                assertThrows(TutorFailure::class.java) { SchoolAccess.reviewedLesson(db, sid, lesson) }
            } finally { db.rollback() }
        }
    }

    @Test fun limitsAreDurableAndSourcesFollowMembershipAndSafety() {
        openReleaseFixture().use { db ->
            db.autoCommit = false
            try {
                applyReleaseSchema(db)
                fun exec(sql: String) { db.createStatement().use { it.execute(sql) } }
                fun flag(sql: String): Boolean = db.createStatement().use { stmt ->
                    stmt.executeQuery("SELECT $sql").use { it.next() && it.getBoolean(1) }
                }
                exec(checkNotNull(javaClass.getResourceAsStream("/db/tutor/V1__tutor_budget.sql"))
                    .bufferedReader().use { it.readText() })
                val a = UUID.randomUUID()
                val b = UUID.randomUUID()
                val org = UUID.randomUUID()
                val other = UUID.randomUUID()
                val course = UUID.randomUUID()
                val lesson = UUID.randomUUID()
                fun scope(id: UUID, tenant: UUID) {
                    exec("SET LOCAL ROLE rtiqa_runtime")
                    exec("SELECT set_config('app.current_user_id','$id',true), set_config('app.current_tenant_id','$tenant',true)")
                }
                exec("""
                    INSERT INTO mobile.organizations(id,name,slug) VALUES ('$org','A','school-a'),('$other','B','school-b');
                    INSERT INTO auth.users(id) VALUES ('$a'),('$b');
                    INSERT INTO mobile.profiles(id,name,email) VALUES ('$a','A','a@example.org'),('$b','B','b@example.org');
                    INSERT INTO mobile.organization_members(organization_id,user_id,role)
                     VALUES ('$org','$a','STUDENT'),('$other','$b','STUDENT');
                    INSERT INTO mobile.courses(id,organization_id,title) VALUES ('$course','$org','Math');
                    INSERT INTO mobile.lessons(id,course_id,title,content,module_order)
                     VALUES ('$lesson','$course','Fractions','One of two equal parts',1);
                """.trimIndent())
                scope(a, org)
                assertFalse(flag("rtiqa_tutor.allowed()"))
                assertFalse(flag("has_table_privilege(current_user,'rtiqa_tutor.budget','UPDATE')"))
                assertFalse(flag("has_table_privilege(current_user,'rtiqa_tutor.usage','SELECT')"))
                exec("RESET ROLE")
                exec("INSERT INTO rtiqa_tutor.budget(enabled,daily_limit,learner_limit) VALUES (true,2,1)")
                scope(a, org)
                assertFalse(flag("rtiqa_tutor.reserve()"))
                exec("RESET ROLE")
                exec("""
                    INSERT INTO mobile.safety_reviews(subject_id,kind,evidence_ref,policy_version,expires_at)
                    VALUES ('$a','ADULT',gen_random_uuid(),'v1',now()+interval '1 day'),
                           ('$b','ADULT',gen_random_uuid(),'v1',now()+interval '1 day')
                """.trimIndent())
                scope(a, other)
                assertFalse(flag("rtiqa_tutor.allowed()"))
                scope(a, org)
                assertEquals("Fractions", PostgresTutorAccess.source(db, lesson)?.title)
                assertTrue(flag("rtiqa_tutor.reserve()"))
                assertFalse(flag("rtiqa_tutor.reserve()"))
                exec("RESET ROLE")
                exec("UPDATE rtiqa_tutor.usage SET last_attempt=now()-interval '1 minute'")
                scope(a, org)
                assertFalse(flag("rtiqa_tutor.reserve()"))
                scope(b, other)
                assertNull(PostgresTutorAccess.source(db, lesson))
                assertTrue(flag("rtiqa_tutor.reserve()"))
                exec("RESET ROLE")
                assertTrue(flag("attempts=2 FROM rtiqa_tutor.budget"))
                exec("UPDATE rtiqa_tutor.usage SET last_attempt=now()-interval '1 day', day_utc=day_utc-1")
                scope(a, org)
                assertFalse(flag("rtiqa_tutor.reserve()"))
                exec("RESET ROLE")
                exec("UPDATE rtiqa_tutor.budget SET day_utc=day_utc-1")
                scope(a, org)
                assertTrue(flag("rtiqa_tutor.reserve()"))
                exec("INSERT INTO mobile.privacy_requests(subject_id,action) VALUES ('$a','REVOKE_CONSENT')")
                assertFalse(flag("rtiqa_tutor.allowed()"))
            } finally { db.rollback() }
        }
    }
}
