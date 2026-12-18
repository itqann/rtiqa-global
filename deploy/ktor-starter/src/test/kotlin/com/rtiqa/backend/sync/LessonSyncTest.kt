package com.rtiqa.backend.sync

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import java.util.UUID

class LessonSyncTest {
    private val user = UUID.randomUUID()
    private val org = UUID.randomUUID()
    private val json = """{"orgId":"$org","courseId":"${UUID.randomUUID()}","lessonId":"${UUID.randomUUID()}","progress":0.4}"""
    private val item = mapOf("type" to "LESSON_PROGRESS_UPDATE", "id" to UUID.randomUUID().toString(), "payload" to json)
    private fun batch(vararg events: Map<String,String>) = SyncPayloadDto(user.toString(), events.toList())

    @Test fun acceptsBoundedProgressForCurrentIdentity() {
        assertEquals(0.4,batch(item).validatedLessons(user, org).single().progress)
    }

    @Test fun rejectsForeignScopeAndUntrustedScores() {
        assertThrows(IllegalArgumentException::class.java) { batch(item).validatedLessons(UUID.randomUUID(),org) }
        assertThrows(IllegalArgumentException::class.java) { batch(item).validatedLessons(user,UUID.randomUUID()) }
        for (invalid in listOf(item + ("type" to "SUBMIT_QUIZ_RESULT"), item + ("xp" to "100"),
                item + ("payload" to json.replace("0.4","1.1")),
                item + ("payload" to json.replace("0.4","0.4,\"score\":10")))) {
            assertThrows(IllegalArgumentException::class.java) { batch(invalid).validatedLessons(user,org) }
        }
        assertThrows(IllegalArgumentException::class.java) { batch(item,item).validatedLessons(user,org) }
    }
}
