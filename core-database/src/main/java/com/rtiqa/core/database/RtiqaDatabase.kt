package com.rtiqa.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.rtiqa.core.database.dao.AcademicDao
import com.rtiqa.core.database.dao.AiInsightDao
import com.rtiqa.core.database.dao.CourseDao
import com.rtiqa.core.database.dao.EnterpriseDao
import com.rtiqa.core.database.dao.LessonDao
import com.rtiqa.core.database.dao.SyncDao
import com.rtiqa.core.database.dao.UserProfileDao
import com.rtiqa.core.database.entity.AcademicLessonEntity
import com.rtiqa.core.database.entity.AcademicYearEntity
import com.rtiqa.core.database.entity.AchievementBadgeEntity
import com.rtiqa.core.database.entity.AiInsightEntity
import com.rtiqa.core.database.entity.AssessmentAttemptEntity
import com.rtiqa.core.database.entity.AssessmentEntity
import com.rtiqa.core.database.entity.AssignmentEntity
import com.rtiqa.core.database.entity.AssignmentSubmissionEntity
import com.rtiqa.core.database.entity.BranchEntity
import com.rtiqa.core.database.entity.CourseEntity
import com.rtiqa.core.database.entity.CurriculumModuleEntity
import com.rtiqa.core.database.entity.DepartmentEntity
import com.rtiqa.core.database.entity.EnterpriseMemberEntity
import com.rtiqa.core.database.entity.GradebookRecordEntity
import com.rtiqa.core.database.entity.LearningPathEntity
import com.rtiqa.core.database.entity.LessonEntity
import com.rtiqa.core.database.entity.MajorEntity
import com.rtiqa.core.database.entity.OfflineContentDownloadEntity
import com.rtiqa.core.database.entity.OrganizationEntity
import com.rtiqa.core.database.entity.PrerequisiteEntity
import com.rtiqa.core.database.entity.QuestionBankEntity
import com.rtiqa.core.database.entity.SchoolEntity
import com.rtiqa.core.database.entity.SectionEntity
import com.rtiqa.core.database.entity.SemesterEntity
import com.rtiqa.core.database.entity.SmartRecommendationEntity
import com.rtiqa.core.database.entity.StudentProgressEntity
import com.rtiqa.core.database.entity.StudyPlanEntity
import com.rtiqa.core.database.entity.SubjectEntity
import com.rtiqa.core.database.entity.SyncQueueEntity
import com.rtiqa.core.database.dao.SchoolClassDao
import com.rtiqa.core.database.dao.SchoolManagementCoreDao
import com.rtiqa.core.database.entity.GradeLevelEntity
import com.rtiqa.core.database.entity.SchoolClassEntity
import com.rtiqa.core.database.entity.StudentEnrollmentEntity
import com.rtiqa.core.database.entity.TeacherAssignmentEntity
import com.rtiqa.core.database.entity.UserProfileEntity

@Database(
    entities = [
        SchoolEntity::class,
        SchoolClassEntity::class,
        CourseEntity::class,
        LessonEntity::class,
        UserProfileEntity::class,
        AiInsightEntity::class,
        SyncQueueEntity::class,
        OrganizationEntity::class,
        BranchEntity::class,
        AcademicYearEntity::class,
        SemesterEntity::class,
        DepartmentEntity::class,
        MajorEntity::class,
        SectionEntity::class,
        SubjectEntity::class,
        StudyPlanEntity::class,
        EnterpriseMemberEntity::class,
        CurriculumModuleEntity::class,
        AcademicLessonEntity::class,
        AssignmentEntity::class,
        AssignmentSubmissionEntity::class,
        QuestionBankEntity::class,
        AssessmentEntity::class,
        AssessmentAttemptEntity::class,
        GradebookRecordEntity::class,
        StudentProgressEntity::class,
        AchievementBadgeEntity::class,
        LearningPathEntity::class,
        PrerequisiteEntity::class,
        SmartRecommendationEntity::class,
        OfflineContentDownloadEntity::class,
        GradeLevelEntity::class,
        TeacherAssignmentEntity::class,
        StudentEnrollmentEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class RtiqaDatabase : RoomDatabase() {
    abstract fun courseDao(): CourseDao
    abstract fun lessonDao(): LessonDao
    abstract fun userProfileDao(): UserProfileDao
    abstract fun aiInsightDao(): AiInsightDao
    abstract fun syncDao(): SyncDao
    abstract fun enterpriseDao(): EnterpriseDao
    abstract fun academicDao(): AcademicDao
    abstract fun schoolClassDao(): SchoolClassDao
    abstract fun schoolManagementCoreDao(): SchoolManagementCoreDao

    // All Room tables belong to the current session, including downloads and insights.
    open fun clearSensitiveData() = clearAllTables()

    companion object {
        @Volatile
        private var INSTANCE: RtiqaDatabase? = null

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Extend courses table non-destructively
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `level` TEXT NOT NULL DEFAULT 'مبتدئ'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `titleEn` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `descriptionEn` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `targetAgeGroup` TEXT NOT NULL DEFAULT 'ALL'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `discipline` TEXT NOT NULL DEFAULT 'MATH'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `isOfflineDownloadable` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `contentStatus` TEXT NOT NULL DEFAULT 'PUBLISHED'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `programType` TEXT NOT NULL DEFAULT 'SELF_PACED'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `countryCode` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `educationSystem` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `stage` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `gradeLevel` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `semester` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `languageCode` TEXT NOT NULL DEFAULT 'ar'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `licenseType` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `sourceAttribution` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `sourceUrl` TEXT")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `verificationStatus` TEXT NOT NULL DEFAULT 'UNVERIFIED'")
                db.execSQL("ALTER TABLE `courses` ADD COLUMN `curriculumFrameworkId` TEXT")

                // Extend lessons table non-destructively
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `titleEn` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `contentEn` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `lessonType` TEXT NOT NULL DEFAULT 'INTERACTIVE'")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `videoUrl` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `interactivePayloadJson` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `skillsGained` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `estimatedMinutes` INTEGER NOT NULL DEFAULT 15")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `unitId` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `topicTag` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `licenseType` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `sourceAttribution` TEXT")
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `sourceUrl` TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `schools` ADD COLUMN `orgId` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `sync_queue` ADD COLUMN `ownerUserId` TEXT NOT NULL DEFAULT 'legacy_user'")
                db.execSQL("ALTER TABLE `sync_queue` ADD COLUMN `ownerSessionId` TEXT NOT NULL DEFAULT 'legacy_session'")
            }
        }
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `sync_queue` (
                        `id` TEXT NOT NULL,
                        `actionType` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `retryCount` INTEGER NOT NULL DEFAULT 0,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun getInstance(context: Context): RtiqaDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    RtiqaDatabase::class.java,
                    "rtiqa_database.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
