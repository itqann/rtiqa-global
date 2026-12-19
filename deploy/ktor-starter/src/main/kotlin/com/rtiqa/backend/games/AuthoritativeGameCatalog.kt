package com.rtiqa.backend.games

object AuthoritativeGameCatalog {

    val MEMORY_CONCEPT_IDS_BY_AGE: Map<String, Set<String>> = mapOf(
        "KIDS" to setOf("sun", "earth", "tree", "water", "bee", "book", "compass", "rocket", "triangle", "light", "moon", "fish", "seed", "clock", "snow", "ear"),
        "JUNIORS" to setOf("atom", "dna", "magnet", "microscope", "telescope", "battery", "gear", "globe", "prism", "balance", "volcano", "heart", "thermometer", "wave", "ruler", "seedling"),
        "TEENS_ADULTS" to setOf("cpu", "lock", "orbit", "neural", "flask", "sigma", "pi", "binary", "sat", "infinity", "vector", "probability", "database", "frequency", "circuit", "ecosystem")
    )

    val MEMORY_CONCEPT_IDS: Set<String> = MEMORY_CONCEPT_IDS_BY_AGE.values.flatten().toSet()

    val LOGIC_PUZZLE_ANSWERS: Map<String, Set<String>> = mapOf(
        // Kids
        "lp_k_1" to setOf("🟦"),
        "lp_k_2" to setOf("25"),
        "lp_k_3" to setOf("جزر", "Carrot", "carrot"),
        "lp_k_4" to setOf("ليلى", "Layla", "layla"),
        "lp_k_5" to setOf("22"),
        "lp_k_6" to setOf("10:00 صباحًا", "10:00 AM", "10:00", "10:00am"),
        // Juniors
        "lp_j_1" to setOf("48"),
        "lp_j_2" to setOf("الأرض تدور حول نجم", "Earth orbits a star", "earth orbits a star"),
        "lp_j_3" to setOf("36"),
        "lp_j_4" to setOf("الجنوب", "South", "south"),
        "lp_j_5" to setOf("21"),
        "lp_j_6" to setOf("4-15-7"),
        // Teens & Adults
        "lp_t_1" to setOf("29"),
        "lp_t_2" to setOf("البرنامج يحتوي على خطأ", "The build has at least one bug", "the build has at least one bug"),
        "lp_t_3" to setOf("216"),
        "lp_t_4" to setOf("10 أو 11 مقارنة", "10 to 11 comparisons", "10 to 11", "10", "11"),
        "lp_t_5" to setOf("95"),
        "lp_t_6" to setOf("7/8")
    )

    val WORD_CHALLENGE_ANSWERS: Map<String, Set<String>> = mapOf(
        // Kids
        "w_k1" to setOf("كوكب", "PLANET", "planet"),
        "w_k2" to setOf("مغناطيس", "MAGNET", "magnet"),
        "w_k3" to setOf("جاذبية", "GRAVITY", "gravity"),
        "w_k4" to setOf("بوصلة", "COMPASS", "compass"),
        "w_k5" to setOf("كلوروفيل", "CHLOROPHYLL", "chlorophyll"),
        "w_k6" to setOf("روبوت", "ROBOTICS", "robotics", "ROBOT", "robot"),
        // Juniors
        "w_j1" to setOf("خوارزمية", "ALGORITHM", "algorithm"),
        "w_j2" to setOf("مجرة", "GALAXY", "galaxy"),
        "w_j3" to setOf("تشفير", "ENCRYPTION", "encryption"),
        "w_j4" to setOf("جزيء", "MOLECULE", "molecule"),
        "w_j5" to setOf("عودية", "RECURSION", "recursion"),
        // Teens & Adults
        "w_t1" to setOf("صياغة", "SYNTAX", "syntax"),
        "w_t2" to setOf("تعدد الأشكال", "POLYMORPHISM", "polymorphism"),
        "w_t3" to setOf("غير متزامن", "ASYNCHRONOUS", "asynchronous"),
        "w_t4" to setOf("التعمية", "CRYPTOGRAPHY", "cryptography"),
        "w_t5" to setOf("معمارية", "ARCHITECTURE", "architecture")
    )

    val SCIENCE_QUESTION_ANSWERS: Map<String, Set<String>> = mapOf(
        // Kids
        "sq_k1" to setOf("المريخ", "Mars", "mars"),
        "sq_k2" to setOf("ثاني أكسيد الكربون", "Carbon Dioxide", "carbon dioxide", "CO2", "co2"),
        "sq_k3" to setOf("0° مئوية", "0°C", "0°c", "0", "0 C"),
        "sq_k4" to setOf("الشمس", "The Sun", "Sun", "the sun", "sun"),
        "sq_k5" to setOf("القلب", "Heart", "heart"),
        // Juniors
        "sq_j1" to setOf("الأكسجين", "Oxygen", "oxygen", "O2"),
        "sq_j2" to setOf("300,000 كم/ثانية", "300,000 km/s", "300000 km/s", "300,000", "300000"),
        "sq_j3" to setOf("Na", "na", "NA"),
        "sq_j4" to setOf("الميتوكوندريا", "Mitochondria", "mitochondria"),
        "sq_j5" to setOf("8 بت", "8 bits", "8 bit", "8"),
        // Teens & Adults
        "sq_t1" to setOf("القانون الثالث", "Third Law", "third law", "Newton's Third Law"),
        "sq_t2" to setOf("7"),
        "sq_t3" to setOf("المسافة", "Distance", "distance"),
        "sq_t4" to setOf("الواط (Watt)", "Watt (W)", "Watt", "watt", "الواط"),
        "sq_t5" to setOf("الانحدار التدريجي (Gradient Descent)", "Gradient Descent", "gradient descent")
    )
}
