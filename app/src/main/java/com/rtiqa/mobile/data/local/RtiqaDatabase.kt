package com.rtiqa.mobile.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rtiqa.mobile.data.local.dao.CourseDao
import com.rtiqa.mobile.data.local.dao.GameRecordDao
import com.rtiqa.mobile.data.local.dao.MathRoundDraftDao
import com.rtiqa.mobile.data.local.dao.LessonDao
import com.rtiqa.mobile.data.local.dao.SyncQueueDao
import com.rtiqa.mobile.data.local.dao.UserProfileDao
import com.rtiqa.mobile.data.local.entity.CourseEntity
import com.rtiqa.mobile.data.local.entity.GameRecordEntity
import com.rtiqa.mobile.data.local.entity.MathRoundDraftEntity
import com.rtiqa.mobile.data.local.entity.LessonEntity
import com.rtiqa.mobile.data.local.entity.SyncQueueEntity
import com.rtiqa.mobile.data.local.entity.UserProfileEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        CourseEntity::class,
        LessonEntity::class,
        UserProfileEntity::class,
        SyncQueueEntity::class,
        GameRecordEntity::class,
        MathRoundDraftEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class RtiqaDatabase : RoomDatabase() {

    abstract fun courseDao(): CourseDao
    abstract fun lessonDao(): LessonDao
    abstract fun userProfileDao(): UserProfileDao
    abstract fun syncQueueDao(): SyncQueueDao
    abstract fun gameRecordDao(): GameRecordDao
    abstract fun mathRoundDraftDao(): MathRoundDraftDao

    companion object {
        @Volatile
        private var INSTANCE: RtiqaDatabase? = null

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `game_records` (
                        `sessionId` TEXT NOT NULL,
                        `ownerUserId` TEXT NOT NULL,
                        `gameType` TEXT NOT NULL,
                        `difficulty` TEXT NOT NULL,
                        `ageGroup` TEXT NOT NULL,
                        `score` INTEGER NOT NULL,
                        `maxScore` INTEGER NOT NULL,
                        `correctCount` INTEGER NOT NULL,
                        `totalCount` INTEGER NOT NULL,
                        `accuracyPercent` INTEGER NOT NULL,
                        `xpEarned` INTEGER NOT NULL,
                        `coinsEarned` INTEGER NOT NULL,
                        `durationSeconds` INTEGER NOT NULL,
                        `comboPeak` INTEGER NOT NULL,
                        `playedAt` INTEGER NOT NULL,
                        `dayKeyUtc` TEXT NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        `isVerified` INTEGER NOT NULL DEFAULT 0,
                        `recordType` TEXT NOT NULL DEFAULT 'TRAINING',
                        PRIMARY KEY(`sessionId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_game_records_ownerUserId_dayKeyUtc` ON `game_records` (`ownerUserId`, `dayKeyUtc`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_game_records_ownerUserId_playedAt` ON `game_records` (`ownerUserId`, `playedAt`)")
            }
        }

        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Fresh 1 -> 2 upgrades already contain these columns.
                val columns = mutableSetOf<String>()
                db.query("PRAGMA table_info(game_records)").use { cursor ->
                    val nameIndex = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) columns.add(cursor.getString(nameIndex))
                }
                if ("isVerified" !in columns) db.execSQL("ALTER TABLE `game_records` ADD COLUMN `isVerified` INTEGER NOT NULL DEFAULT 0")
                if ("recordType" !in columns) db.execSQL("ALTER TABLE `game_records` ADD COLUMN `recordType` TEXT NOT NULL DEFAULT 'TRAINING'")
            }
        }

        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `game_records` ADD COLUMN `mathSyncPayload` TEXT")
            }
        }

        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS math_round_drafts (
                        ownerUserId TEXT NOT NULL, difficulty TEXT NOT NULL, ageGroup TEXT NOT NULL,
                        sessionId TEXT NOT NULL, revision INTEGER NOT NULL, payloadJson TEXT NOT NULL,
                        PRIMARY KEY(ownerUserId, difficulty, ageGroup)
                    )
                """.trimIndent())
            }
        }

        // The server scopes session IDs to a user. A history refresh from a second
        // account must never replace an offline round that belongs to the first.
        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE game_records_v6 (
                        sessionId TEXT NOT NULL, ownerUserId TEXT NOT NULL,
                        gameType TEXT NOT NULL, difficulty TEXT NOT NULL, ageGroup TEXT NOT NULL,
                        score INTEGER NOT NULL, maxScore INTEGER NOT NULL,
                        correctCount INTEGER NOT NULL, totalCount INTEGER NOT NULL,
                        accuracyPercent INTEGER NOT NULL, xpEarned INTEGER NOT NULL, coinsEarned INTEGER NOT NULL,
                        durationSeconds INTEGER NOT NULL, comboPeak INTEGER NOT NULL,
                        playedAt INTEGER NOT NULL, dayKeyUtc TEXT NOT NULL, syncStatus TEXT NOT NULL,
                        isVerified INTEGER NOT NULL, recordType TEXT NOT NULL, mathSyncPayload TEXT,
                        PRIMARY KEY(ownerUserId, sessionId)
                    )
                """.trimIndent())
                db.execSQL("""
                    INSERT INTO game_records_v6
                    SELECT sessionId, ownerUserId, gameType, difficulty, ageGroup, score, maxScore,
                           correctCount, totalCount, accuracyPercent, xpEarned, coinsEarned,
                           durationSeconds, comboPeak, playedAt, dayKeyUtc, syncStatus,
                           isVerified, recordType, mathSyncPayload FROM game_records
                """.trimIndent())
                db.execSQL("DROP TABLE game_records")
                db.execSQL("ALTER TABLE game_records_v6 RENAME TO game_records")
                db.execSQL("CREATE INDEX index_game_records_ownerUserId_dayKeyUtc ON game_records(ownerUserId, dayKeyUtc)")
                db.execSQL("CREATE INDEX index_game_records_ownerUserId_playedAt ON game_records(ownerUserId, playedAt)")
            }
        }

        // Both games shipped to testers with overlapping Room versions and different columns.
        // Inspect the actual source layout before rebuilding the owner-scoped primary key.
        private fun unifiedGamesMigration(from: Int) = object : androidx.room.migration.Migration(from, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val existing = mutableSetOf<String>()
                db.query("PRAGMA table_info(game_records)").use { cursor ->
                    val name = cursor.getColumnIndexOrThrow("name")
                    while (cursor.moveToNext()) existing.add(cursor.getString(name))
                }
                fun optional(name: String) = if (name in existing) name else "NULL"
                MIGRATION_4_5.migrate(db) // CREATE IF NOT EXISTS preserves existing drafts.
                db.execSQL("""
                    CREATE TABLE game_records_v7 (
                        sessionId TEXT NOT NULL, ownerUserId TEXT NOT NULL, gameType TEXT NOT NULL,
                        difficulty TEXT NOT NULL, ageGroup TEXT NOT NULL, score INTEGER NOT NULL,
                        maxScore INTEGER NOT NULL, correctCount INTEGER NOT NULL, totalCount INTEGER NOT NULL,
                        accuracyPercent INTEGER NOT NULL, xpEarned INTEGER NOT NULL, coinsEarned INTEGER NOT NULL,
                        durationSeconds INTEGER NOT NULL, comboPeak INTEGER NOT NULL, playedAt INTEGER NOT NULL,
                        dayKeyUtc TEXT NOT NULL, syncStatus TEXT NOT NULL, isVerified INTEGER NOT NULL,
                        recordType TEXT NOT NULL, pendingPayloadJson TEXT, mistakesCount INTEGER, mathSyncPayload TEXT,
                        PRIMARY KEY(ownerUserId, sessionId)
                    )
                """.trimIndent())
                // Old rows that have no mistake count remain unknown until server reconciliation.
                val columns = "sessionId, ownerUserId, gameType, difficulty, ageGroup, score, maxScore, " +
                    "correctCount, totalCount, accuracyPercent, xpEarned, coinsEarned, durationSeconds, " +
                    "comboPeak, playedAt, dayKeyUtc, syncStatus, isVerified, recordType"
                db.execSQL("""
                    INSERT INTO game_records_v7 ($columns, pendingPayloadJson, mistakesCount, mathSyncPayload)
                    SELECT $columns, ${optional("pendingPayloadJson")}, ${optional("mistakesCount")},
                           ${optional("mathSyncPayload")} FROM game_records
                """.trimIndent())
                db.execSQL("DROP TABLE game_records")
                db.execSQL("ALTER TABLE game_records_v7 RENAME TO game_records")
                db.execSQL("CREATE INDEX index_game_records_ownerUserId_dayKeyUtc ON game_records(ownerUserId, dayKeyUtc)")
                db.execSQL("CREATE INDEX index_game_records_ownerUserId_playedAt ON game_records(ownerUserId, playedAt)")
            }
        }

        val MIGRATION_4_7: androidx.room.migration.Migration = unifiedGamesMigration(4)
        val MIGRATION_5_7: androidx.room.migration.Migration = unifiedGamesMigration(5)
        val MIGRATION_6_7: androidx.room.migration.Migration = unifiedGamesMigration(6)

        fun getDatabase(context: Context): RtiqaDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    RtiqaDatabase::class.java,
                    "rtiqa_database"
                )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_7, MIGRATION_5_7, MIGRATION_6_7)
                .addCallback(DatabaseCallback(context))
                .build()
                INSTANCE = instance
                instance
            }
        }

        private class DatabaseCallback(private val context: Context) : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                INSTANCE?.let { database ->
                    CoroutineScope(Dispatchers.IO).launch {
                        populateInitialData(database)
                    }
                }
            }

            private suspend fun populateInitialData(database: RtiqaDatabase) {
                // Initial courses population below

                val courses = listOf(
                    CourseEntity(
                        id = "c_ai_101",
                        title = "الذكاء الاصطناعي والشبكات العصبيّة",
                        titleAr = "الذكاء الاصطناعي والشبكات العصبيّة",
                        category = "الذكاء الاصطناعي والبيانات",
                        categoryAr = "الذكاء الاصطناعي والبيانات",
                        description = "تعلم بنى التعلم العميق، ونماذج المحولات، والانتشار العكسي، وبناء نماذج الذكاء الاصطناعي العملية.",
                        descriptionAr = "تعلم بنى التعلم العميق، ونماذج المحولات، والانتشار العكسي، وبناء نماذج الذكاء الاصطناعي العملية.",
                        rating = 4.9f,
                        durationMinutes = 240,
                        totalLessons = 6,
                        enrolledCount = 14200,
                        imageResName = "img_course_ai_1785095326156",
                        level = "متوسط",
                        tagsCsv = "ذكاء اصطناعي,تعلم عميق,شبكات عصبية,محولات",
                        progressPercent = 0.35f,
                        isBookmarked = true,
                        isDownloaded = true
                    ),
                    CourseEntity(
                        id = "c_cs_201",
                        title = "كوتلن الحديثة وهندسة أندرويد النظيفة",
                        titleAr = "كوتلن الحديثة وهندسة أندرويد النظيفة",
                        category = "علوم الحاسوب",
                        categoryAr = "علوم الحاسوب",
                        description = "صمّم تطبيقات أندرويد مؤسسية قابلة للتوسع باستخدام Jetpack Compose والطبقات النظيفة وتدفقات Coroutines.",
                        descriptionAr = "صمّم تطبيقات أندرويد مؤسسية قابلة للتوسع باستخدام Jetpack Compose والطبقات النظيفة وتدفقات Coroutines.",
                        rating = 4.95f,
                        durationMinutes = 310,
                        totalLessons = 8,
                        enrolledCount = 18900,
                        imageResName = "img_hero_banner_1785095314710",
                        level = "متقدم",
                        tagsCsv = "كوتلن,أندرويد,كومبوز,هندسة نظيفة",
                        progressPercent = 0.60f,
                        isBookmarked = true,
                        isDownloaded = false
                    ),
                    CourseEntity(
                        id = "c_math_301",
                        title = "الجبر الخطي للحوسبة الكمومية وتعلم الآلة",
                        titleAr = "الجبر الخطي للحوسبة الكمومية وتعلم الآلة",
                        category = "الرياضيات",
                        categoryAr = "الرياضيات",
                        description = "شرح شامل لتفكيك المصفوفات، والمتجهات الذاتية، وفضاءات المتجهات المطبقة في الحوسبة الحديثة.",
                        descriptionAr = "شرح شامل لتفكيك المصفوفات، والمتجهات الذاتية، وفضاءات المتجهات المطبقة في الحوسبة الحديثة.",
                        rating = 4.85f,
                        durationMinutes = 180,
                        totalLessons = 5,
                        enrolledCount = 8500,
                        imageResName = "img_course_ai_1785095326156",
                        level = "متوسط",
                        tagsCsv = "رياضيات,جبر خطي,متجهات,كمومي",
                        progressPercent = 0.10f,
                        isBookmarked = false,
                        isDownloaded = false
                    ),
                    CourseEntity(
                        id = "c_lang_101",
                        title = "اللغة العربية العلمية واللسانيات التعليمية",
                        titleAr = "اللغة العربية العلمية واللسانيات التعليمية",
                        category = "اللغات والترجمة",
                        categoryAr = "اللغات والترجمة",
                        description = "استكشف صياغة المصطلحات العلمية، والترجمة التقنية، وتطبيقات معالجة اللغة العربية بالنظم الذكية.",
                        descriptionAr = "استكشف صياغة المصطلحات العلمية، والترجمة التقنية، وتطبيقات معالجة اللغة العربية بالنظم الذكية.",
                        rating = 4.9f,
                        durationMinutes = 150,
                        totalLessons = 4,
                        enrolledCount = 6100,
                        imageResName = "img_hero_banner_1785095314710",
                        level = "مبتدئ",
                        tagsCsv = "عربية,لسانيات,معالجة اللغة,ترجمة",
                        progressPercent = 0.0f,
                        isBookmarked = false,
                        isDownloaded = false
                    )
                )
                database.courseDao().insertCourses(courses)

                // Populate Initial Lessons
                val lessons = listOf(
                    LessonEntity(
                        id = "l_ai_1",
                        courseId = "c_ai_101",
                        title = "١. مقدمة إلى الإدراك العالي والخلية العصبية الاصطناعية",
                        titleAr = "١. مقدمة إلى الإدراك العالي والخلية العصبية الاصطناعية",
                        durationMinutes = 25,
                        orderIndex = 1,
                        videoUrl = "https://example.com/stream/lesson1.mp4",
                        audioUrl = "https://example.com/audio/lesson1.mp3",
                        contentMarkdown = "تستقبل الخلية العصبية الاصطناعية عدة إشارات مدخلة، وتطبق عليها أوزاناً تشابكية، ثم تجمعها مع المنحاز وتمرر النتيجة عبر دالة تنشيط مثل ReLU أو Sigmoid.\n\n### النقاط الرئيسية:\n- الأوزان تتحكم في تضخيم الإشارة.\n- المنحاز يغير عتبة التنشيط.\n- دوال التنشيط غير الخطي تتيح تعلم النماذج المعقدة.",
                        contentMarkdownAr = "تستقبل الخلية العصبية الاصطناعية عدة إشارات مدخلة، وتطبق عليها أوزاناً تشابكية، ثم تجمعها مع المنحاز وتمرر النتيجة عبر دالة تنشيط.",
                        isCompleted = true,
                        isDownloaded = true,
                        hasQuiz = true,
                        isQuizPassed = true
                    ),
                    LessonEntity(
                        id = "l_ai_2",
                        courseId = "c_ai_101",
                        title = "٢. الانتشار العكسي وخوارزمية الانحدار التدريجي",
                        titleAr = "٢. الانتشار العكسي وخوارزمية الانحدار التدريجي",
                        durationMinutes = 35,
                        orderIndex = 2,
                        videoUrl = "https://example.com/stream/lesson2.mp4",
                        audioUrl = "https://example.com/audio/lesson2.mp3",
                        contentMarkdown = "تحسب خوارزمية الانتشار العكسي المشتقة الجزئية لدالة الخسارة بالنسبة لكل وزن باستخدام قاعدة السلسلة الرياضية.\n\nتساعد خوارزميات التحسين مثل Adam على تسريع التقارب نحو القيم الدنيا للخسارة.",
                        contentMarkdownAr = "تحسب خوارزمية الانتشار العكسي المشتقة الجزئية لدالة الخسارة بالنسبة لكل وزن باستخدام قاعدة السلسلة الرياضية.",
                        isCompleted = true,
                        isDownloaded = true
                    ),
                    LessonEntity(
                        id = "l_ai_3",
                        courseId = "c_ai_101",
                        title = "٣. آليات الانتباه الذاتي في نماذج المحولات",
                        titleAr = "٣. آليات الانتباه الذاتي في نماذج المحولات",
                        durationMinutes = 40,
                        orderIndex = 3,
                        videoUrl = "https://example.com/stream/lesson3.mp4",
                        audioUrl = "https://example.com/audio/lesson3.mp3",
                        contentMarkdown = "تحسب آلية الانتباه الذاتي مصفوفات الاستعلام والمفتاح والقيمة لتحديد العلاقات السياق بين الكلمات بمرونة عالية في نماذج اللغات الضخمة.",
                        contentMarkdownAr = "تحسب آلية الانتباه الذاتي مصفوفات الاستعلام والمفتاح والقيمة لتحديد العلاقات السياق بين الكلمات بمرونة عالية.",
                        isCompleted = false,
                        isDownloaded = true
                    ),
                    LessonEntity(
                        id = "l_cs_1",
                        courseId = "c_cs_201",
                        title = "١. الهندسة النظيفة وتدفق البيانات أحادي الاتجاه",
                        titleAr = "١. الهندسة النظيفة وتدفق البيانات أحادي الاتجاه",
                        durationMinutes = 30,
                        orderIndex = 1,
                        videoUrl = "https://example.com/stream/clean_arch.mp4",
                        audioUrl = "https://example.com/audio/clean_arch.mp3",
                        contentMarkdown = "افصل المنطق الأساسي عن واجهة المستخدم وإطارات البيانات. استخدم StateFlow لإرسال الحالات غير القابلة للتغيير إلى شاشات Jetpack Compose.",
                        contentMarkdownAr = "افصل المنطق الأساسي عن واجهة المستخدم وإطارات البيانات. استخدم StateFlow لإرسال الحالات غير القابلة للتغيير.",
                        isCompleted = true,
                        isDownloaded = false
                    ),
                    LessonEntity(
                        id = "l_cs_2",
                        courseId = "c_cs_201",
                        title = "٢. البرمجة التزامنية المتوازية وتدفقات البيانات",
                        titleAr = "٢. البرمجة التزامنية المتوازية وتدفقات البيانات",
                        durationMinutes = 40,
                        orderIndex = 2,
                        videoUrl = "https://example.com/stream/coroutines.mp4",
                        audioUrl = "https://example.com/audio/coroutines.mp3",
                        contentMarkdown = "إتقان البرمجة غير التزامنية، والمشغل stateIn وتوزيع المهام بين خيوط المعالجة في كوتلن.",
                        contentMarkdownAr = "إتقان البرمجة غير التزامنية، والمشغل stateIn وتوزيع المهام بين خيوط المعالجة في كوتلن.",
                        isCompleted = false,
                        isDownloaded = false
                    ),
                    LessonEntity(
                        id = "l_math_1",
                        courseId = "c_math_301",
                        title = "١. الفضاءات المتجهية والتحويلات المصفوفية",
                        titleAr = "١. الفضاءات المتجهية والتحويلات المصفوفية",
                        durationMinutes = 35,
                        orderIndex = 1,
                        videoUrl = "https://example.com/stream/math1.mp4",
                        audioUrl = "https://example.com/audio/math1.mp3",
                        contentMarkdown = "استكشف الاستقلال الخطي، والمتجهات الأساسية، ورتبة المصفوفات والتحويلات المحددة للأنظمة الكمومية.",
                        contentMarkdownAr = "استكشف الاستقلال الخطي، والمتجهات الأساسية، ورتبة المصفوفات والتحويلات المحددة للأنظمة الكمومية.",
                        isCompleted = false,
                        isDownloaded = false
                    ),
                    LessonEntity(
                        id = "l_math_2",
                        courseId = "c_math_301",
                        title = "٢. القيم والمتجهات الذاتية وتفكيك القيمة المنفردة",
                        titleAr = "٢. القيم والمتجهات الذاتية وتفكيك القيمة المنفردة",
                        durationMinutes = 45,
                        orderIndex = 2,
                        videoUrl = "https://example.com/stream/math2.mp4",
                        audioUrl = "https://example.com/audio/math2.mp3",
                        contentMarkdown = "فهم قطرية المصفوفات، وتحليل المكونات الرئيسية (PCA)، وتفكيك القيم المنفردة في تعلم الآلة.",
                        contentMarkdownAr = "فهم قطرية المصفوفات، وتحليل المكونات الرئيسية (PCA)، وتفكيك القيم المنفردة في تعلم الآلة.",
                        isCompleted = false,
                        isDownloaded = false
                    ),
                    LessonEntity(
                        id = "l_lang_1",
                        courseId = "c_lang_101",
                        title = "١. المصطلحات التقنية وأنظمة معالجة اللغة العربية",
                        titleAr = "١. المصطلحات التقنية وأنظمة معالجة اللغة العربية",
                        durationMinutes = 30,
                        orderIndex = 1,
                        videoUrl = "https://example.com/stream/lang1.mp4",
                        audioUrl = "https://example.com/audio/lang1.mp3",
                        contentMarkdown = "دراسة الاشتقاق الصرفي، والتشكيل، ومحاذاة التضمينات الدلالية لنماذج الذكاء الاصطناعي باللغة العربية.",
                        contentMarkdownAr = "دراسة الاشتقاق الصرفي، والتشكيل، ومحاذاة التضمينات الدلالية لنماذج الذكاء الاصطناعي باللغة العربية.",
                        isCompleted = false,
                        isDownloaded = false
                    )
                )
                database.lessonDao().insertLessons(lessons)
            }
        }
    }
}
