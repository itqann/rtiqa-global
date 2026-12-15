package com.rtiqa.mobile.ui.tournaments

enum class TournamentScope {
    LOCAL, NATIONAL, GLOBAL;

    fun getLabel(isArabic: Boolean): String = when (this) {
        LOCAL -> if (isArabic) "محلية 📍" else "Local 📍"
        NATIONAL -> if (isArabic) "وطنية 🇸🇦" else "National 🇸🇦"
        GLOBAL -> if (isArabic) "دولية 🌍" else "Global 🌍"
    }
}

enum class TournamentCategory {
    MATH, SCIENCE_LOGIC, AI_CODING, LANGUAGE;

    fun getLabel(isArabic: Boolean): String = when (this) {
        MATH -> if (isArabic) "الرياضيات الذهنية 🧮" else "Mental Math 🧮"
        SCIENCE_LOGIC -> if (isArabic) "العلوم والمنطق 🔬" else "Science & Logic 🔬"
        AI_CODING -> if (isArabic) "البرمجة والذكاء الاصطناعي 💻" else "AI & Coding 💻"
        LANGUAGE -> if (isArabic) "اللغات والقراءة 📖" else "Languages 📖"
    }
}

enum class TournamentStatus {
    DRAFT, UPCOMING, ACTIVE, EVALUATION, COMPLETED;

    fun getLabel(isArabic: Boolean): String = when (this) {
        DRAFT -> if (isArabic) "مسودة" else "Draft"
        UPCOMING -> if (isArabic) "قادمة ⏳" else "Upcoming ⏳"
        ACTIVE -> if (isArabic) "نشطة الآن 🟢" else "Live Now 🟢"
        EVALUATION -> if (isArabic) "التحكيم ⚖️" else "Evaluation ⚖️"
        COMPLETED -> if (isArabic) "مكتملة 🏆" else "Completed 🏆"
    }
}

data class TournamentItem(
    val id: String,
    val slug: String,
    val titleAr: String,
    val titleEn: String,
    val descriptionAr: String,
    val descriptionEn: String,
    val scope: TournamentScope = TournamentScope.GLOBAL,
    val category: TournamentCategory = TournamentCategory.MATH,
    val status: TournamentStatus = TournamentStatus.ACTIVE,
    val durationMinutes: Int = 15,
    val totalQuestions: Int = 5,
    val rewardXp: Int = 500,
    val rewardCoins: Int = 50,
    val badgeId: String? = null,
    val isRegistered: Boolean = false,
    val userStatus: String? = null,
    val userScore: Int? = null,
    val userRank: Int? = null
) {
    fun title(isArabic: Boolean): String = if (isArabic) titleAr else titleEn
    fun description(isArabic: Boolean): String = if (isArabic) descriptionAr else descriptionEn
}

data class TournamentQuestion(
    val id: String,
    val tournamentId: String,
    val questionIndex: Int,
    val promptAr: String,
    val promptEn: String,
    val optionsAr: List<String>,
    val optionsEn: List<String>,
    val points: Int
) {
    fun prompt(isArabic: Boolean): String = if (isArabic) promptAr else promptEn
    fun options(isArabic: Boolean): List<String> = if (isArabic) optionsAr else optionsEn
}

data class LeaderboardItem(
    val rank: Int,
    val displayName: String,
    val isChildMasked: Boolean,
    val score: Int,
    val timeTakenSeconds: Int,
    val badgeId: String?,
    val isCurrentUser: Boolean
)

data class TournamentStageItem(
    val id: String,
    val tournamentId: String,
    val stageName: String,
    val stageIndex: Int,
    val startTime: Long,
    val endTime: Long,
    val passingScore: Int,
    val maxQualifiers: Int,
    val isCurrent: Boolean
) {
    fun label(isArabic: Boolean): String = when (stageName.uppercase()) {
        "QUALIFIER" -> if (isArabic) "مرحلة التأهيل 🏁" else "Qualifier 🏁"
        "QUARTER_FINALS" -> if (isArabic) "ربع النهائي ⚡" else "Quarter-Finals ⚡"
        "SEMI_FINALS" -> if (isArabic) "نصف النهائي 🔥" else "Semi-Finals 🔥"
        "FINALS" -> if (isArabic) "النهائي الكبرى 🏆" else "Grand Finals 🏆"
        else -> stageName
    }
}

