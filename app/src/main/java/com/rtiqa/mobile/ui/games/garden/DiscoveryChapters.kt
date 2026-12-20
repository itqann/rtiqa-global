package com.rtiqa.mobile.ui.games.garden

/**
 * Everyday comprehension and visual reasoning. Content IDs depend on learning language,
 * never on the display language. All tasks work locally without accounts or downloads.
 */
internal fun discoveryChapters(learnArabic: Boolean, ar: Boolean): List<Chapter> {
    val lang = if (learnArabic) "ar" else "en"
    data class Place(val icon: String, val arabic: String, val english: String,
        val situationAr: String, val situationEn: String)
    val places = listOf(
        Place("📚", "مكتبة", "Library", "تريد أن تستعير كتابًا. اختر اللافتة.", "You want to borrow a book. Choose the sign."),
        Place("🏫", "مدرسة", "School", "تريد أن تدخل للتعلّم. اختر اللافتة.", "You want to go to class. Choose the sign."),
        Place("🏥", "مستشفى", "Hospital", "شخص مريض يحتاج إلى طبيب. اختر اللافتة.", "Someone is ill and needs a doctor. Choose the sign."),
        Place("🚌", "حافلة", "Bus", "تريد أن تسافر بالحافلة. اختر اللافتة.", "You want to travel by bus. Choose the sign."),
        Place("🚪", "مخرج", "Exit", "تريد مغادرة المبنى. اختر اللافتة.", "You want to leave the building. Choose the sign."),
        Place("💧", "ماء", "Water", "أنت عطشان. اختر اللافتة المناسبة.", "You are thirsty. Choose the right sign."),
        Place("🛒", "سوق", "Market", "تريد شراء الخضار. اختر اللافتة.", "You want to buy vegetables. Choose the sign."),
        Place("🌳", "حديقة", "Park", "تريد التنزه بين الأشجار. اختر اللافتة.", "You want to walk among trees. Choose the sign."),
        Place("🍞", "مخبز", "Bakery", "تريد شراء الخبز. اختر اللافتة.", "You want to buy bread. Choose the sign."),
        Place("📮", "بريد", "Post office", "تريد إرسال رسالة ورقية. اختر اللافتة.", "You want to send a letter. Choose the sign."),
        Place("🚻", "دورة مياه", "Restroom", "تبحث عن دورة المياه. اختر اللافتة.", "You need the restroom. Choose the sign."),
        Place("ℹ️", "معلومات", "Information", "تحتاج إلى مساعدة لمعرفة الطريق. اختر اللافتة.", "You need help finding your way. Choose the sign.")
    )
    fun Place.word() = if (learnArabic) arabic else english
    val signs = places.mapIndexed { i, place ->
        Mission("journey.2.$lang.city.$i", Challenge.SIGN, place.icon, place.word(),
            listOf(place.word()), places.map { it.word() },
            directions = if (ar) place.situationAr else place.situationEn)
    }
    data class Sound(val icon: String, val arabic: String, val english: String)
    val sounds = listOf(
        Sound("🐱", "قِطَّة", "Cat"), Sound("🐦", "عُصْفُور", "Bird"),
        Sound("🐟", "سَمَكَة", "Fish"), Sound("🚗", "سَيَّارَة", "Car"),
        Sound("🍎", "تُفَّاحَة", "Apple"), Sound("🍌", "مَوْزَة", "Banana"),
        Sound("☀️", "شَمْس", "Sun"), Sound("🌙", "قَمَر", "Moon"),
        Sound("🌧️", "مَطَر", "Rain"), Sound("🌻", "زَهْرَة", "Flower"),
        Sound("👟", "حِذَاء", "Shoe"), Sound("✏️", "قَلَم", "Pencil"),
        Sound("🧺", "سَلَّة", "Basket"), Sound("🔑", "مِفْتَاح", "Key"),
        Sound("🕰️", "سَاعَة", "Clock"), Sound("🎒", "حَقِيبَة", "Bag")
    )
    val listening = sounds.mapIndexed { i, item ->
        Mission("journey.2.$lang.sound.$i", Challenge.LISTEN, "🎧",
            if (learnArabic) item.arabic else item.english, listOf(item.icon), sounds.map { it.icon })
    }
    val tiles = listOf("🔵", "🔺", "🟨", "⭐", "◆")
    // Show two repetitions, then ask the learner to reconstruct the next repetition.
    // Distinct shapes ensure colour is never the only cue.
    val units = listOf(
        listOf(0, 1), listOf(2, 3), listOf(4, 0), listOf(1, 3),
        listOf(0, 0, 1), listOf(2, 3, 3), listOf(4, 1, 0), listOf(1, 2, 3),
        listOf(3, 0, 3, 4), listOf(2, 1, 0, 4), listOf(4, 4, 0, 1), listOf(1, 3, 2, 3)
    )
    val patterns = units.mapIndexed { i, unit ->
        val pieces = unit.map(tiles::get)
        Mission("journey.2.$lang.workshop.$i", Challenge.PATTERN, "🛠️",
            if (ar) "أكمل النمط بنفس ترتيب الأشكال" else "Continue the pattern in the same order",
            pieces, tiles, patternPrefix = pieces + pieces)
    }
    return listOf(
        Chapter("sounds", "🎧", if (ar) "جزيرة الأصوات" else "Sound island", listening),
        Chapter("city", "🏙️", if (ar) "مدينة الحياة اليومية" else "Everyday city", signs),
        Chapter("workshop", "🛠️", if (ar) "ورشة الأنماط" else "Pattern workshop", patterns)
    )
}
