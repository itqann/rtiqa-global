package com.rtiqa.backend.tutor

import com.rtiqa.backend.database.DatabaseFactory
import com.rtiqa.backend.sync.AiGenerateRequest
import com.rtiqa.backend.sync.AiGenerateResponse
import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import java.sql.Connection
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** One public packet for the whole classroom. No account, answers, level or query in the request. */
internal fun Route.dailyTutorRoute() {
    get("/api/v1/ai/daily") {
        if (call.request.queryParameters.names().isNotEmpty()) return@get call.respond(HttpStatusCode.BadRequest)
        call.response.headers.append(HttpHeaders.CacheControl, "public, max-age=300")
        call.respond(dailyPractice(LocalDate.now(ZoneOffset.UTC)))
    }
}

internal fun dailyPractice(day: LocalDate): Map<String, AiGenerateResponse> = buildMap {
    val seed = day.toEpochDay().toInt()
    fun exercise(level: String, answer: Int, ar: String, en: String, hintAr: String, hintEn: String) {
        put("ar_$level", AiGenerateResponse(ar, "rtiqa-daily-v1", true, answer.toString(), hintAr))
        put("en_$level", AiGenerateResponse(en, "rtiqa-daily-v1", true, answer.toString(), hintEn))
    }
    val a = 2 + Math.floorMod(seed, 4)
    val b = 2 + Math.floorMod(seed / 4, 4)
    exercise("PRIMARY", a + b,
        "على الغصن $a عصافير. انضم إليها $b عصافير. كم عصفورًا على الغصن الآن؟",
        "There are $a birds on a branch. Another $b join them. How many birds are there now?",
        "ارسم نقطة لكل عصفور. عدّ النقاط معًا.", "Draw a dot for each bird. Count all the dots.")
    val rows = a + 3
    val seats = b + 4
    exercise("STANDARD", rows * seats - a,
        "في قاعة $rows صفوف، في كل صف $seats مقاعد. بقيت $a مقاعد فارغة. كم طالبًا جلس؟",
        "A hall has $rows rows of $seats seats. There are $a empty seats. How many students are seated?",
        "اضرب عدد الصفوف في عدد المقاعد في الصف ثم اطرح المقاعد الفارغة.",
        "Multiply the rows by the seats per row, then subtract the empty seats.")
    val fee = 3 * b
    val rate = a + 1
    val trips = b * 2 + a
    val total = rate * trips + fee
    exercise("ADVANCED", trips,
        "يدفع مشترك $fee وحدات ثابتة و$rate لكل رحلة. دفع $total وحدة. كم رحلة قام بها؟",
        "A pass costs $fee credits plus $rate per trip. The total was $total credits. How many trips were made?",
        "اعزل الجزء المتغيّر بطرح الاشتراك الثابت ثم اقسم على تكلفة الرحلة.",
        "Subtract the fixed fee to isolate the variable cost, then divide by the rate.")
}

/** This deployment has no model endpoint, secret or environment switch for an external provider. */
internal fun schoolTutor() = TutorService(SchoolTutor, SchoolAccess)

internal object SchoolAccess : TutorAccess {
    internal fun permitted(db: Connection, session: UUID): Boolean =
        db.prepareStatement("""
            SELECT mobile.live_session(?) AND mobile.tenant() IS NOT NULL AND mobile.member_role() IS NOT NULL
              AND NOT EXISTS (SELECT FROM mobile.privacy_requests WHERE subject_id=mobile.actor()
                  AND action IN ('ERASURE','REVOKE_CONSENT') AND resolved_at IS NULL)
        """.trimIndent()).use { query ->
            query.setObject(1, session)
            query.executeQuery().use { it.next() && it.getBoolean(1) }
        }

    override suspend fun available(owner: TutorOwner) =
        DatabaseFactory.scoped(owner.user, owner.tenant) { permitted(it, owner.session) }

    internal fun reviewedLesson(db: Connection, session: UUID, lesson: UUID): TutorLesson {
        if (!permitted(db, session)) reject(HttpStatusCode.Forbidden)
        val material = PostgresTutorAccess.source(db, lesson) ?: reject(HttpStatusCode.Forbidden)
        if (privateText(material.title + "\n" + material.text)) reject(HttpStatusCode.UnprocessableEntity)
        val allowed = db.createStatement().use { statement ->
            statement.executeQuery("SELECT mobile.allow_learning()").use { it.next() && it.getBoolean(1) }
        }
        if (!allowed) reject(HttpStatusCode.TooManyRequests)
        return material
    }

    override suspend fun reserve(owner: TutorOwner, question: AiGenerateRequest) =
        DatabaseFactory.scoped(owner.user, owner.tenant, if (question.isArabic) "ar" else "en") {
            reviewedLesson(it, owner.session, UUID.fromString(checkNotNull(question.lessonId)))
        }
}

/** Extract a recall exercise from a published lesson. Answers are checked only on the phone. */
internal object SchoolTutor : TutorProvider {
    override fun validate(question: AiGenerateRequest) {
        if (question.prompt != "LESSON_REVIEW_V1" || question.lessonId == null ||
            question.imageJpeg != null || question.history.isNotEmpty()) reject(HttpStatusCode.BadRequest)
    }

    private val word = Regex("""[\p{L}\p{M}]{4,32}""")
    private val stop = setOf("from","that","with","into","which","this","they","على","التي","الذي","وهذا","بهذا","هناك","يمكن","عندما")

    override suspend fun generate(question: AiGenerateRequest, lesson: TutorLesson?): AiGenerateResponse {
        val source = lesson ?: reject(HttpStatusCode.Forbidden)
        val sentences = source.text.replace(Regex("""[#*_]+"""), "")
            .split(Regex("""(?<=[.!?؟؛])\s+|[\n\r]+""")).map(String::trim)
            .filter { it.length in 12..280 }.take(60)
        val terms = sentences.flatMap { line -> word.findAll(line).map { it.value.lowercase() }.toList() }
            .filterNot { it in stop }.groupingBy { it }.eachCount()
        val ranked = sentences.mapNotNull { line ->
            val key = word.findAll(line).map { it.value }.filter { it.lowercase() in terms }
                .maxByOrNull { terms.getValue(it.lowercase()) * 10 + it.length } ?: return@mapNotNull null
            line to key
        }.sortedByDescending { terms.getValue(it.second.lowercase()) }
        val chosen = when (question.level) {
            "PRIMARY" -> ranked.minByOrNull { it.first.length }
            "ADVANCED" -> ranked.maxByOrNull { it.first.length }
            else -> ranked.firstOrNull()
        } ?: reject(HttpStatusCode.UnprocessableEntity)
        val (line, expected) = chosen
        val ar = question.isArabic
        val instruction = when (question.level) {
            "PRIMARY" -> if (ar) "اسمع الجملة واكتب الكلمة الناقصة من درسك." else "Listen and find the missing word in your lesson."
            "ADVANCED" -> if (ar) "أكمل العبارة من الذاكرة ثم اختبر الفكرة بمثال جديد." else "Recall the missing term, then test the idea on a new example."
            else -> if (ar) "أكمل العبارة ثم اشرحها بأسلوبك." else "Fill the gap, then explain it in your own words."
        }
        val gap = line.replace(expected, "____", ignoreCase = true)
        val hint = if (ar) "تبدأ الكلمة بحرف ${expected.first()}. راجع «${source.title.take(100)}»."
            else "The word begins with ${expected.first()}. Look back at ${source.title.take(100)}."
        return AiGenerateResponse("$instruction\n$gap", "rtiqa-lesson-v1", true, expected, hint)
    }
}
