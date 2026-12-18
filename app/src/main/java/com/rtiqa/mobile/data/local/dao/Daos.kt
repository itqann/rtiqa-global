package com.rtiqa.mobile.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.rtiqa.mobile.data.local.entity.CourseEntity
import com.rtiqa.mobile.data.local.entity.LessonEntity
import com.rtiqa.mobile.data.local.entity.SyncQueueEntity
import com.rtiqa.mobile.data.local.entity.UserProfileEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface CourseDao {
    @Query("SELECT * FROM courses ORDER BY title ASC")
    fun getAllCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE id = :courseId")
    suspend fun getCourseById(courseId: String): CourseEntity?

    @Query("SELECT * FROM courses WHERE isBookmarked = 1")
    fun getBookmarkedCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE isEnrolled = 1")
    fun getEnrolledCourses(): Flow<List<CourseEntity>>

    @Query("SELECT * FROM courses WHERE isDownloaded = 1")
    fun getDownloadedCourses(): Flow<List<CourseEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCourses(courses: List<CourseEntity>)

    @Query("UPDATE courses SET isBookmarked = :isBookmarked WHERE id = :courseId")
    suspend fun updateBookmarkStatus(courseId: String, isBookmarked: Boolean)

    @Query("UPDATE courses SET isEnrolled = :isEnrolled WHERE id = :courseId")
    suspend fun updateEnrollmentStatus(courseId: String, isEnrolled: Boolean)

    @Query("UPDATE courses SET isDownloaded = :isDownloaded WHERE id = :courseId")
    suspend fun updateDownloadStatus(courseId: String, isDownloaded: Boolean)

    @Query("UPDATE courses SET progressPercent = :progress WHERE id = :courseId")
    suspend fun updateCourseProgress(courseId: String, progress: Float)
}

@Dao
interface LessonDao {
    @Query("SELECT * FROM lessons WHERE courseId = :courseId ORDER BY orderIndex ASC")
    fun getLessonsForCourse(courseId: String): Flow<List<LessonEntity>>

    @Query("SELECT * FROM lessons ORDER BY orderIndex ASC")
    fun getAllLessons(): Flow<List<LessonEntity>>

    @Query("SELECT * FROM lessons WHERE id = :lessonId")
    suspend fun getLessonById(lessonId: String): LessonEntity?

    @Query("SELECT * FROM lessons WHERE isDownloaded = 1")
    fun getDownloadedLessons(): Flow<List<LessonEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLessons(lessons: List<LessonEntity>)

    @Query("UPDATE lessons SET isCompleted = :isCompleted WHERE id = :lessonId")
    suspend fun updateCompletion(lessonId: String, isCompleted: Boolean)

    @Query("UPDATE lessons SET isQuizPassed = :isPassed WHERE id = :lessonId")
    suspend fun updateQuizPassed(lessonId: String, isPassed: Boolean)

    @Query("UPDATE lessons SET isDownloaded = :isDownloaded WHERE id = :lessonId")
    suspend fun updateLessonDownload(lessonId: String, isDownloaded: Boolean)

    @Query("SELECT COUNT(*) FROM lessons WHERE courseId = :courseId AND isCompleted = 1")
    suspend fun getCompletedLessonsCount(courseId: String): Int

    @Query("SELECT COUNT(*) FROM lessons WHERE courseId = :courseId")
    suspend fun getTotalLessonsCount(courseId: String): Int

    @Query("SELECT COUNT(*) FROM lessons WHERE isCompleted = 1")
    fun getCompletedLessonsCountAll(): Flow<Int>

    @Query("SELECT COUNT(*) FROM lessons WHERE isQuizPassed = 1")
    fun getPassedQuizzesCountAll(): Flow<Int>
}

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile LIMIT 1")
    fun getUserProfile(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = :id LIMIT 1")
    fun getUserProfileById(id: String): Flow<UserProfileEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveUserProfile(profile: UserProfileEntity)

    @Query("UPDATE user_profile SET xp = xp + :xpGained, coins = coins + :coinsGained WHERE id = :id OR :id = ''")
    suspend fun addRewards(id: String, xpGained: Int, coinsGained: Int)

    @Query("UPDATE user_profile SET language = :lang WHERE id = :id OR :id = ''")
    suspend fun updateLanguage(id: String, lang: String)

    @Query("UPDATE user_profile SET isDarkMode = :isDark WHERE id = :id OR :id = ''")
    suspend fun updateTheme(id: String, isDark: Boolean)

    @Query("UPDATE user_profile SET isOfflineAutoSyncEnabled = :enabled WHERE id = :id OR :id = ''")
    suspend fun updateOfflineAutoSync(id: String, enabled: Boolean)

    @Query("UPDATE user_profile SET xp = :totalXp, coins = :totalCoins, level = CASE WHEN (:totalXp / 100) < 1 THEN 1 ELSE (:totalXp / 100) END WHERE id = :id")
    suspend fun setAuthoritativeRewards(id: String, totalXp: Int, totalCoins: Int): Int

    @Query("DELETE FROM user_profile WHERE id != :keepId")
    suspend fun deleteOtherProfiles(keepId: String)

    @Query("DELETE FROM user_profile")
    suspend fun clearProfiles()
}

@Dao
interface SyncQueueDao {
    @Query("SELECT * FROM sync_queue WHERE status = 'PENDING' ORDER BY timestamp ASC")
    fun getPendingSyncItems(): Flow<List<SyncQueueEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun enqueueItem(item: SyncQueueEntity)

    @Query("UPDATE sync_queue SET status = 'SYNCED' WHERE id = :id")
    suspend fun markSynced(id: String)

    @Query("DELETE FROM sync_queue WHERE status = 'SYNCED'")
    suspend fun clearSyncedItems()
}

data class GameBestScoreRow(
    val gameType: String,
    val bestScore: Int,
    val gamesCount: Int
)

@androidx.room.Dao
interface GameRecordDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRecordIfAbsent(record: com.rtiqa.mobile.data.local.entity.GameRecordEntity): Long

    @Query("SELECT * FROM game_records WHERE ownerUserId = :ownerUserId ORDER BY playedAt DESC LIMIT :limit")
    fun observeRecentRecords(ownerUserId: String, limit: Int = 25): Flow<List<com.rtiqa.mobile.data.local.entity.GameRecordEntity>>

    @Query("SELECT COALESCE(SUM(xpEarned), 0) FROM game_records WHERE ownerUserId = :ownerUserId AND dayKeyUtc = :dayKeyUtc")
    fun observeTodayXp(ownerUserId: String, dayKeyUtc: String): Flow<Int>

    @Query("SELECT COALESCE(SUM(xpEarned), 0) FROM game_records WHERE ownerUserId = :ownerUserId AND dayKeyUtc = :dayKeyUtc")
    suspend fun getTodayXp(ownerUserId: String, dayKeyUtc: String): Int

    @Query("SELECT COUNT(*) FROM game_records WHERE ownerUserId = :ownerUserId AND gameType = :gameType AND dayKeyUtc = :dayKeyUtc")
    suspend fun getTodayGameCount(ownerUserId: String, gameType: String, dayKeyUtc: String): Int

    @Query("SELECT COUNT(*) FROM game_records WHERE ownerUserId = :ownerUserId")
    fun observeTotalCompletedCount(ownerUserId: String): Flow<Int>

    @Query("SELECT gameType, COALESCE(MAX(score), 0) AS bestScore, COUNT(*) AS gamesCount FROM game_records WHERE ownerUserId = :ownerUserId GROUP BY gameType")
    fun observeStatsByGame(ownerUserId: String): Flow<List<GameBestScoreRow>>

    @Query("SELECT DISTINCT dayKeyUtc FROM game_records WHERE ownerUserId = :ownerUserId ORDER BY dayKeyUtc DESC LIMIT 30")
    fun observeActiveDaysDesc(ownerUserId: String): Flow<List<String>>

    @Query("UPDATE game_records SET syncStatus = :status WHERE sessionId = :sessionId AND ownerUserId = :ownerUserId")
    suspend fun updateSyncStatus(sessionId: String, ownerUserId: String, status: String)

    @Query("SELECT COUNT(*) FROM game_records WHERE ownerUserId = :ownerUserId AND syncStatus IN ('QUEUED_FOR_SYNC', 'QUEUED_PENDING_INSERT')")
    fun observePendingSyncCount(ownerUserId: String): Flow<Int>

    @Query("SELECT sessionId FROM game_records WHERE ownerUserId = :ownerUserId AND syncStatus IN ('QUEUED_FOR_SYNC', 'QUEUED_PENDING_INSERT')")
    suspend fun getQueuedSessionIds(ownerUserId: String): List<String>

    @Query("SELECT * FROM game_records WHERE ownerUserId = :ownerUserId AND syncStatus = 'QUEUED_PENDING_INSERT'")
    suspend fun getPendingInsertRecords(ownerUserId: String): List<com.rtiqa.mobile.data.local.entity.GameRecordEntity>

    @Query(
        """
        UPDATE game_records
        SET score = :score,
            maxScore = :maxScore,
            accuracyPercent = :accuracyPercent,
            xpEarned = :xpEarned,
            coinsEarned = :coinsEarned,
            playedAt = :playedAt,
            dayKeyUtc = :dayKeyUtc,
            isVerified = :isVerified,
            recordType = :recordType,
            syncStatus = 'SYNCED'
        WHERE sessionId = :sessionId AND ownerUserId = :ownerUserId
        """
    )
    suspend fun applyServerVerifiedResult(
        sessionId: String,
        ownerUserId: String,
        score: Int,
        maxScore: Int,
        accuracyPercent: Int,
        xpEarned: Int,
        coinsEarned: Int,
        playedAt: Long,
        dayKeyUtc: String,
        isVerified: Boolean = true,
        recordType: String = "VERIFIED_ACHIEVEMENT"
    )

    @Query("SELECT * FROM game_records WHERE sessionId = :sessionId AND ownerUserId = :ownerUserId LIMIT 1")
    suspend fun findOwnedRecord(sessionId: String, ownerUserId: String): com.rtiqa.mobile.data.local.entity.GameRecordEntity?

    @Query("SELECT * FROM game_records WHERE ownerUserId = :ownerUserId AND gameType = 'MATH_SPEED' AND mathSyncPayload IS NOT NULL AND syncStatus IN ('QUEUED_PENDING_INSERT', 'QUEUED_FOR_SYNC') ORDER BY playedAt ASC")
    suspend fun getRecoverableMathRecords(ownerUserId: String): List<com.rtiqa.mobile.data.local.entity.GameRecordEntity>

    @Query("UPDATE game_records SET syncStatus = 'QUEUED_FOR_SYNC' WHERE sessionId = :sessionId AND ownerUserId = :ownerUserId AND gameType = 'MATH_SPEED' AND syncStatus = 'QUEUED_PENDING_INSERT'")
    suspend fun markMathQueued(sessionId: String, ownerUserId: String)

    // Acknowledgement atomically installs the server result and retires the durable payload.
    @Query("""
        UPDATE game_records SET score = :score, maxScore = :maxScore,
            correctCount = :correctCount, totalCount = :totalCount,
            accuracyPercent = :accuracyPercent, xpEarned = :xpEarned,
            coinsEarned = :coinsEarned, durationSeconds = :durationSeconds,
            comboPeak = :comboPeak, playedAt = :playedAt, dayKeyUtc = :dayKeyUtc,
            isVerified = :isVerified, recordType = :recordType,
            syncStatus = 'SYNCED', mathSyncPayload = NULL
        WHERE sessionId = :sessionId AND ownerUserId = :ownerUserId AND gameType = 'MATH_SPEED'
    """)
    suspend fun acknowledgeMathRecord(
        sessionId: String, ownerUserId: String, score: Int, maxScore: Int,
        correctCount: Int, totalCount: Int, accuracyPercent: Int, xpEarned: Int,
        coinsEarned: Int, durationSeconds: Int, comboPeak: Int, playedAt: Long,
        dayKeyUtc: String, isVerified: Boolean, recordType: String
    )

    // Check pending status inside the same transaction as the write. Another
    // coroutine may have saved a new offline round since the history request.
    @androidx.room.Transaction
    suspend fun mergeHistoryRecord(record: com.rtiqa.mobile.data.local.entity.GameRecordEntity) {
        val local = findOwnedRecord(record.sessionId, record.ownerUserId)
        if (local == null || local.syncStatus == "SYNCED") upsertRecord(record)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecord(record: com.rtiqa.mobile.data.local.entity.GameRecordEntity)

    @Query("DELETE FROM game_records WHERE ownerUserId = :ownerUserId")
    suspend fun clearRecordsForUser(ownerUserId: String)
}

