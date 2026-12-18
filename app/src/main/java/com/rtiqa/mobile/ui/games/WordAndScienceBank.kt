package com.rtiqa.mobile.ui.games

import kotlin.random.Random

data class WordEntry(
    val id: String,
    val wordAr: String,
    val wordEn: String,
    val hintAr: String,
    val hintEn: String,
    val definitionAr: String,
    val definitionEn: String,
    val distractorsAr: List<String>,
    val distractorsEn: List<String>,
    val ageGroup: AgeGroup,
    val difficulty: GameDifficulty
)

data class PreparedWordChallenge(
    val id: String,
    val targetWord: String,
    val scrambled: String,
    val hint: String,
    val definition: String,
    val options: List<String>
)

data class ScienceQuestionEntry(
    val id: String,
    val disciplineAr: String,
    val disciplineEn: String,
    val promptAr: String,
    val promptEn: String,
    val correctAr: String,
    val distractorsAr: List<String>,
    val correctEn: String,
    val distractorsEn: List<String>,
    val explanationAr: String,
    val explanationEn: String,
    val ageGroup: AgeGroup,
    val difficulty: GameDifficulty
)

data class PreparedScienceQuestion(
    val id: String,
    val disciplineAr: String,
    val disciplineEn: String,
    val promptAr: String,
    val promptEn: String,
    val optionsAr: List<String>,
    val optionsEn: List<String>,
    val correctIndex: Int,
    val explanationAr: String,
    val explanationEn: String
)

object WordAndScienceBank {

    /**
     * Scrambles a word preserving its exact character multiset and guaranteeing
     * that the scrambled output never equals the original word (when length >= 2 and has distinct chars).
     */
    fun scrambleWord(word: String, random: Random = Random.Default): String {
        val clean = word.trim()
        if (clean.length < 2 || clean.toSet().size <= 1) return clean
        val chars = clean.toCharArray().toMutableList()
        repeat(12) {
            val shuffled = chars.shuffled(random).joinToString("")
            if (shuffled != clean) return shuffled
        }
        // Deterministic fallback rotation guaranteed to differ when > 1 unique character exists.
        for (shift in 1 until chars.size) {
            val rotated = (chars.drop(shift) + chars.take(shift)).joinToString("")
            if (rotated != clean) return rotated
        }
        return clean
    }

    fun getWordRound(
        difficulty: GameDifficulty,
        ageGroup: AgeGroup,
        isArabic: Boolean,
        random: Random = Random.Default
    ): List<PreparedWordChallenge> {
        val exact = wordEntries.filter { it.difficulty == difficulty && it.ageGroup == ageGroup }
        val sameAge = wordEntries.filter { it.ageGroup == ageGroup && it.difficulty != difficulty }
        val rest = wordEntries.filter { it.ageGroup != ageGroup }

        val chosen = (exact.shuffled(random) + sameAge.shuffled(random) + rest.shuffled(random))
            .distinctBy { it.id }
            .take(5)

        return chosen.map { entry ->
            val target = if (isArabic) entry.wordAr else entry.wordEn
            val distractors = if (isArabic) entry.distractorsAr else entry.distractorsEn
            val options = (listOf(target) + distractors.take(3)).shuffled(random)
            PreparedWordChallenge(
                id = entry.id,
                targetWord = target,
                scrambled = scrambleWord(target, random),
                hint = if (isArabic) entry.hintAr else entry.hintEn,
                definition = if (isArabic) entry.definitionAr else entry.definitionEn,
                options = options
            )
        }
    }

    fun getScienceRound(
        difficulty: GameDifficulty,
        ageGroup: AgeGroup,
        random: Random = Random.Default
    ): List<PreparedScienceQuestion> {
        val exact = scienceQuestions.filter { it.difficulty == difficulty && it.ageGroup == ageGroup }
        val sameAge = scienceQuestions.filter { it.ageGroup == ageGroup && it.difficulty != difficulty }
        val rest = scienceQuestions.filter { it.ageGroup != ageGroup }

        val chosen = (exact.shuffled(random) + sameAge.shuffled(random) + rest.shuffled(random))
            .distinctBy { it.id }
            .take(5)

        return chosen.map { q ->
            val rawAr = listOf(q.correctAr) + q.distractorsAr.take(3)
            val rawEn = listOf(q.correctEn) + q.distractorsEn.take(3)
            val shuffledIndices = rawAr.indices.shuffled(random)
            val correctIdx = shuffledIndices.indexOf(0)
            PreparedScienceQuestion(
                id = q.id,
                disciplineAr = q.disciplineAr,
                disciplineEn = q.disciplineEn,
                promptAr = q.promptAr,
                promptEn = q.promptEn,
                optionsAr = shuffledIndices.map { rawAr[it] },
                optionsEn = shuffledIndices.map { rawEn[it] },
                correctIndex = correctIdx,
                explanationAr = q.explanationAr,
                explanationEn = q.explanationEn
            )
        }
    }

    internal val wordEntries = listOf(
        // KIDS
        WordEntry("w_k1", "كوكب", "PLANET", "جسم سماوي يدور حول نجم", "A celestial body orbiting a star", "الكوكب يدور حول نجم ولا يُصدر ضوءًا ذاتيًا مثل الأرض والمريخ.", "A planet orbits a star, like Earth and Mars orbiting the Sun.", listOf("مذنب", "نيزك", "مجرة"), listOf("GALAXY", "COMET", "METEOR"), AgeGroup.KIDS, GameDifficulty.EASY),
        WordEntry("w_k2", "مغناطيس", "MAGNET", "يجذب الحديد وله قطبان", "Attracts iron and has two poles", "المغناطيس جسم يُنشئ مجالًا يجذب الحديد والفولاذ.", "A magnet creates a field that attracts iron and steel.", listOf("بطارية", "زجاج", "بوصلة"), listOf("BATTERY", "COPPER", "PRISM"), AgeGroup.KIDS, GameDifficulty.EASY),
        WordEntry("w_k3", "جاذبية", "GRAVITY", "قوة تجذب الأجسام نحو الأرض", "Force that pulls objects toward Earth", "الجاذبية تحفظ أقدامنا على الأرض وتُبقي القمر في مداره.", "Gravity keeps us grounded and holds the Moon in orbit.", listOf("احتكاك", "طاقة", "سرعة"), listOf("FRICTION", "ENERGY", "MOTION"), AgeGroup.KIDS, GameDifficulty.MEDIUM),
        WordEntry("w_k4", "بوصلة", "COMPASS", "أداة لتحديد الاتجاهات الجغرافية", "Tool used to find directions", "البوصلة تشير دائمًا إلى الشمال المغناطيسي لمساعدة المسافرين.", "A compass points north to guide navigation.", listOf("خريطة", "منظار", "ساعة"), listOf("TELESCOPE", "LANTERN", "SUNDIAL"), AgeGroup.KIDS, GameDifficulty.MEDIUM),
        WordEntry("w_k5", "كلوروفيل", "CHLOROPHYLL", "صبغة خضراء في أوراق النبات", "Green pigment in plant leaves", "تمكّن صبغة الكلوروفيل النباتات من صنع غذائها باستخدام ضوء الشمس.", "Chlorophyll helps plants convert sunlight into food.", listOf("تنفس خلوي", "تبخر", "انصهار"), listOf("RESPIRATION", "EVAPORATION", "OSMOSIS"), AgeGroup.KIDS, GameDifficulty.HARD),
        WordEntry("w_k6", "روبوت", "ROBOTICS", "آلة مبرمجة لتنفيذ مهام دقيقة", "Machines programmed to perform tasks", "الروبوت يجمع بين الهندسة والبرمجة لمساعدة الإنسان.", "Robotics blends engineering and coding to build smart machines.", listOf("حساس", "شاشة", "محرك"), listOf("SENSORS", "DISPLAY", "CIRCUIT"), AgeGroup.KIDS, GameDifficulty.EXPERT),

        // JUNIORS
        WordEntry("w_j1", "خوارزمية", "ALGORITHM", "خطوات منطقية متسلسلة لحل مشكلة", "Step-by-step problem solving rules", "الخوارزمية أساس البرمجة وتساعد الحاسوب على تنفيذ المهام بكفاءة.", "An algorithm is a well-defined sequence of steps to solve a problem.", listOf("متغير", "مصفوفة", "دالة"), listOf("VARIABLE", "COMPILER", "PROTOCOL"), AgeGroup.JUNIORS, GameDifficulty.EASY),
        WordEntry("w_j2", "مجرة", "GALAXY", "تجمع هائل لمليارات النجوم", "A massive system of billions of stars", "تقع مجموعتنا الشمسية داخل مجرة درب التبانة.", "Our solar system belongs to the Milky Way galaxy.", listOf("سديم", "مدار", "كويكب"), listOf("NEBULA", "QUASAR", "ECLIPSE"), AgeGroup.JUNIORS, GameDifficulty.EASY),
        WordEntry("w_j3", "تشفير", "ENCRYPTION", "تحويل البيانات لصيغة آمنة سرية", "Encoding data to keep it confidential", "يحمي التشفير كلمات المرور والرسائل من الاطلاع غير المصرح.", "Encryption turns readable text into ciphertext to protect privacy.", listOf("ضغط", "تخزين", "فهرسة"), listOf("COMPRESSION", "HASHING", "DEBUGGING"), AgeGroup.JUNIORS, GameDifficulty.MEDIUM),
        WordEntry("w_j4", "جزيء", "MOLECULE", "اتحاد ذرتين أو أكثر بروابط كيميائية", "Two or more atoms bonded together", "يتكون جزيء الماء من ذرتي هيدروجين وذرة أكسجين واحدة.", "A water molecule forms from two hydrogen atoms and one oxygen atom.", listOf("نواة", "إلكترون", "مذيب"), listOf("ELECTRON", "ISOTOPE", "PROTON"), AgeGroup.JUNIORS, GameDifficulty.HARD),
        WordEntry("w_j5", "عودية", "RECURSION", "دالة تستدعي نفسها لحل أجزاء أصغر", "A function solving a task by calling itself", "الاستدعاء الذاتي أو العودية (Recursion) يحل المسائل المتكررة بتقسيمها لحالات أبسط.", "Recursion breaks big problems into smaller identical subproblems.", listOf("تكرار", "مصفوفة", "تفرع"), listOf("ITERATION", "POINTER", "BRANCHING"), AgeGroup.JUNIORS, GameDifficulty.EXPERT),

        // TEENS & ADULTS
        WordEntry("w_t1", "صياغة", "SYNTAX", "القواعد البنائية للغة البرمجة", "Structural grammar of a coding language", "الالتزام بقواعد الصياغة (Syntax) يمكّن المترجم من فهم الشفرة.", "Syntax defines valid code structure in a programming language.", listOf("مترجم", "وسيط", "مكتبة"), listOf("LINKER", "PARSER", "RUNTIME"), AgeGroup.TEENS_ADULTS, GameDifficulty.EASY),
        WordEntry("w_t2", "تعدد الأشكال", "POLYMORPHISM", "قدرة الكائنات على اتخاذ صور متعددة", "Objects responding differently to one interface", "تعدد الأشكال ركيزة في البرمجة كائنية التوجه لتبسيط التوسع.", "Polymorphism lets one interface represent multiple concrete forms.", listOf("التغليف", "الوراثة", "التجريد"), listOf("INHERITANCE", "ABSTRACTION", "ENCAPSULATION"), AgeGroup.TEENS_ADULTS, GameDifficulty.MEDIUM),
        WordEntry("w_t3", "غير متزامن", "ASYNCHRONOUS", "تنفيذ مهام دون تجميد الواجهة الرئيسية", "Non-blocking concurrent execution", "البرمجة غير المتزامنة تبقي التطبيق سريع الاستجابة أثناء الشبكة.", "Asynchronous execution keeps apps responsive during I/O tasks.", listOf("تسلسلي", "متوازي", "مؤقت"), listOf("SYNCHRONOUS", "SEQUENTIAL", "MONOLITHIC"), AgeGroup.TEENS_ADULTS, GameDifficulty.HARD),
        WordEntry("w_t4", "التعمية", "CRYPTOGRAPHY", "علم حماية الاتصالات والمفاتيح الرقمية", "Science of securing communications mathematically", "يعتمد علم التعمية والتشفير الحديث على نظريات الأعداد والمصادقة المتقدمة.", "Cryptography applies mathematics to authenticate and secure data.", listOf("الخوارزميات", "الطوبولوجيا", "الإحصاء"), listOf("TOPOLOGY", "TELEMETRY", "BANDWIDTH"), AgeGroup.TEENS_ADULTS, GameDifficulty.HARD),
        WordEntry("w_t5", "معمارية", "ARCHITECTURE", "تصميم البنية الهندسية القابلة للتوسع", "High-level structural design of systems", "المعمارية النظيفة تفصل منطق العمل عن التفاصيل التقنية المتغيرة.", "Clean architecture separates core business logic from frameworks.", listOf("تجربة", "محاكاة", "توثيق"), listOf("SIMULATION", "DEPLOYMENT", "PROTOTYPING"), AgeGroup.TEENS_ADULTS, GameDifficulty.EXPERT)
    )

    internal val scienceQuestions = listOf(
        // KIDS
        ScienceQuestionEntry(
            id = "sq_k1", disciplineAr = "الفضاء", disciplineEn = "Astronomy",
            promptAr = "أي كوكب في مجموعتنا الشمسية يُعرف بالكوكب الأحمر؟",
            promptEn = "Which planet in our solar system is known as the Red Planet?",
            correctAr = "المريخ", distractorsAr = listOf("الزهرة", "زحل", "عطارد"),
            correctEn = "Mars", distractorsEn = listOf("Venus", "Saturn", "Mercury"),
            explanationAr = "يبدو المريخ بلون أحمر بسبب غبار أكسيد الحديد (الصدأ) المنتشر على سطحه.",
            explanationEn = "Mars looks red because its surface soil is rich in iron oxide.",
            ageGroup = AgeGroup.KIDS, difficulty = GameDifficulty.EASY
        ),
        ScienceQuestionEntry(
            id = "sq_k2", disciplineAr = "الأحياء", disciplineEn = "Biology",
            promptAr = "ما الغاز الذي تتنفسه النباتات لصنع غذائها في عملية البناء الضوئي؟",
            promptEn = "Which gas do plants absorb during photosynthesis to make food?",
            correctAr = "ثاني أكسيد الكربون", distractorsAr = listOf("النيتروجين", "الهيليوم", "الأرجون"),
            correctEn = "Carbon Dioxide", distractorsEn = listOf("Nitrogen", "Helium", "Argon"),
            explanationAr = "تمتص النباتات ثاني أكسيد الكربون وتطلق الأكسجين بمساعدة ضوء الشمس.",
            explanationEn = "Plants take in carbon dioxide and release oxygen using sunlight.",
            ageGroup = AgeGroup.KIDS, difficulty = GameDifficulty.EASY
        ),
        ScienceQuestionEntry(
            id = "sq_k3", disciplineAr = "علوم الأرض", disciplineEn = "Earth Science",
            promptAr = "عند أي درجة مئوية يتجمد الماء النقي عند مستوى سطح البحر؟",
            promptEn = "At what temperature Celsius does pure water freeze at sea level?",
            correctAr = "0° مئوية", distractorsAr = listOf("10° مئوية", "50° مئوية", "100° مئوية"),
            correctEn = "0°C", distractorsEn = listOf("10°C", "50°C", "100°C"),
            explanationAr = "يتجمد الماء النقي عند 0° مئوية ويغلي عند 100° مئوية.",
            explanationEn = "Pure water freezes at 0°C and boils at 100°C at sea level.",
            ageGroup = AgeGroup.KIDS, difficulty = GameDifficulty.MEDIUM
        ),
        ScienceQuestionEntry(
            id = "sq_k4", disciplineAr = "الفيزياء", disciplineEn = "Physics",
            promptAr = "ما مصدر الطاقة الأساسي الذي يدفع دورة المياه على كوكب الأرض؟",
            promptEn = "What is the main energy source driving Earth's water cycle?",
            correctAr = "الشمس", distractorsAr = listOf("القمر", "البراكين", "الرياح فقط"),
            correctEn = "The Sun", distractorsEn = listOf("The Moon", "Volcanoes", "Ocean Tides"),
            explanationAr = "تسخن أشعة الشمس مياه البحار فتتبخر وتصعد لتشكل السحب والأمطار.",
            explanationEn = "Solar heat evaporates ocean water, forming clouds and precipitation.",
            ageGroup = AgeGroup.KIDS, difficulty = GameDifficulty.HARD
        ),
        ScienceQuestionEntry(
            id = "sq_k5", disciplineAr = "جسم الإنسان", disciplineEn = "Human Body",
            promptAr = "ما العضو المسؤول عن ضخ الدم عبر الأوعية الدموية في الجسم؟",
            promptEn = "Which organ pumps blood through blood vessels across the body?",
            correctAr = "القلب", distractorsAr = listOf("المعدة", "الكبد", "الرئة"),
            correctEn = "Heart", distractorsEn = listOf("Stomach", "Liver", "Lungs"),
            explanationAr = "يعمل القلب كمضخة عضلية تنقل الأكسجين والغذاء إلى جميع خلايا الجسم.",
            explanationEn = "The heart pumps oxygenated blood and nutrients to all body cells.",
            ageGroup = AgeGroup.KIDS, difficulty = GameDifficulty.EXPERT
        ),

        // JUNIORS
        ScienceQuestionEntry(
            id = "sq_j1", disciplineAr = "الكيمياء", disciplineEn = "Chemistry",
            promptAr = "ما العنصر الكيميائي الأكثر وفرةً في قشرة الأرض؟",
            promptEn = "Which chemical element is the most abundant in Earth's crust?",
            correctAr = "الأكسجين", distractorsAr = listOf("الحديد", "السيليكون", "الألمنيوم"),
            correctEn = "Oxygen", distractorsEn = listOf("Iron", "Silicon", "Aluminum"),
            explanationAr = "يشكل الأكسجين نحو 46% من كتلة قشرة الأرض مرتبطًا بمعادن السيليكات والأكاسيد.",
            explanationEn = "Oxygen makes up ~46% of Earth's crust by mass, bonded in silicates and oxides.",
            ageGroup = AgeGroup.JUNIORS, difficulty = GameDifficulty.EASY
        ),
        ScienceQuestionEntry(
            id = "sq_j2", disciplineAr = "الفيزياء", disciplineEn = "Physics",
            promptAr = "ما السرعة التقريبية للضوء في الفراغ؟",
            promptEn = "What is the approximate speed of light in a vacuum?",
            correctAr = "300,000 كم/ثانية", distractorsAr = listOf("150,000 كم/ثانية", "3,000 كم/ثانية", "3,000,000 كم/ثانية"),
            correctEn = "300,000 km/s", distractorsEn = listOf("150,000 km/s", "3,000 km/s", "3,000,000 km/s"),
            explanationAr = "يسير الضوء في الفراغ بسرعة ~299,792 كم/ث، ويستغرق نحو 8 دقائق ليصلنا من الشمس.",
            explanationEn = "Light travels at ~299,792 km/s, reaching Earth from the Sun in ~8 minutes.",
            ageGroup = AgeGroup.JUNIORS, difficulty = GameDifficulty.MEDIUM
        ),
        ScienceQuestionEntry(
            id = "sq_j3", disciplineAr = "الكيمياء", disciplineEn = "Chemistry",
            promptAr = "ما الرمز الكيميائي لعنصر الصوديوم في الجدول الدوري؟",
            promptEn = "What is the chemical symbol for Sodium on the periodic table?",
            correctAr = "Na", distractorsAr = listOf("So", "S", "K"),
            correctEn = "Na", distractorsEn = listOf("So", "S", "K"),
            explanationAr = "يرمز للصوديوم بـ Na نسبةً إلى اسمه اللاتيني Natrium، بينما K هو البوتاسيوم.",
            explanationEn = "Sodium's symbol Na comes from its Latin name Natrium.",
            ageGroup = AgeGroup.JUNIORS, difficulty = GameDifficulty.MEDIUM
        ),
        ScienceQuestionEntry(
            id = "sq_j4", disciplineAr = "الأحياء", disciplineEn = "Biology",
            promptAr = "أي عضية داخل الخلية تُعرف بمصنع إنتاج الطاقة (ATP)؟",
            promptEn = "Which cell organelle is known as the powerhouse producing ATP?",
            correctAr = "الميتوكوندريا", distractorsAr = listOf("الريبوسوم", "الفجوة العصارية", "جهاز جولجي"),
            correctEn = "Mitochondria", distractorsEn = listOf("Ribosome", "Vacuole", "Golgi Body"),
            explanationAr = "تُحوّل الميتوكوندريا الجلوكوز والأكسجين إلى جزيئات ATP اللازمة لنشاط الخلية.",
            explanationEn = "Mitochondria perform cellular respiration to generate ATP energy.",
            ageGroup = AgeGroup.JUNIORS, difficulty = GameDifficulty.HARD
        ),
        ScienceQuestionEntry(
            id = "sq_j5", disciplineAr = "الحوسبة", disciplineEn = "Computing",
            promptAr = "كم بت (Bit) يوجد في البايت الواحد (Byte)؟",
            promptEn = "How many bits make up one single byte?",
            correctAr = "8 بت", distractorsAr = listOf("4 بت", "16 بت", "32 بت"),
            correctEn = "8 bits", distractorsEn = listOf("4 bits", "16 bits", "32 bits"),
            explanationAr = "يتكون البايت من 8 بتات، ويمكنه تمثيل 256 قيمة مختلفة (من 0 إلى 255).",
            explanationEn = "One byte equals 8 bits, representing 2⁸ = 256 distinct values.",
            ageGroup = AgeGroup.JUNIORS, difficulty = GameDifficulty.EXPERT
        ),

        // TEENS & ADULTS
        ScienceQuestionEntry(
            id = "sq_t1", disciplineAr = "الفيزياء", disciplineEn = "Physics",
            promptAr = "أي قانون لنيوتن ينص على أن لكل فعل رد فعل مساويًا له في المقدار ومعاكسًا في الاتجاه؟",
            promptEn = "Which Newton's law states every action has an equal and opposite reaction?",
            correctAr = "القانون الثالث", distractorsAr = listOf("القانون الأول", "القانون الثاني", "قانون الجذب العام"),
            correctEn = "Third Law", distractorsEn = listOf("First Law", "Second Law", "Law of Gravitation"),
            explanationAr = "قانون نيوتن الثالث يفسر دفع الصواريخ وحركة القوارب بالارتداد المتبادل للقوى.",
            explanationEn = "Newton's Third Law explains rocket propulsion and paired action-reaction forces.",
            ageGroup = AgeGroup.TEENS_ADULTS, difficulty = GameDifficulty.EASY
        ),
        ScienceQuestionEntry(
            id = "sq_t2", disciplineAr = "الكيمياء", disciplineEn = "Chemistry",
            promptAr = "ما قيمة الرقم الهيدروجيني (pH) للمحلول المتعادل كالماء النقي عند 25°م؟",
            promptEn = "What is the pH value of a neutral solution like pure water at 25°C?",
            correctAr = "7", distractorsAr = listOf("0", "5", "14"),
            correctEn = "7", distractorsEn = listOf("0", "5", "14"),
            explanationAr = "أقل من 7 يُعد حمضيًا وأعلى من 7 يُعد قاعديًا، بينما 7 هو التعادل التام.",
            explanationEn = "Below 7 is acidic, above 7 is basic, and 7 is neutral.",
            ageGroup = AgeGroup.TEENS_ADULTS, difficulty = GameDifficulty.MEDIUM
        ),
        ScienceQuestionEntry(
            id = "sq_t3", disciplineAr = "الفلك", disciplineEn = "Astrophysics",
            promptAr = "بماذا تُقاس «السنة الضوئية» في علم الفلك؟",
            promptEn = "What physical quantity does a Light-Year measure in astronomy?",
            correctAr = "المسافة", distractorsAr = listOf("الزمن", "السرعة", "السطوع"),
            correctEn = "Distance", distractorsEn = listOf("Time", "Velocity", "Luminosity"),
            explanationAr = "السنة الضوئية هي المسافة التي يقطعها الضوء في سنة أرضية واحدة (~9.46 تريليون كم).",
            explanationEn = "A light-year is the distance light travels in one Julian year (~9.46 trillion km).",
            ageGroup = AgeGroup.TEENS_ADULTS, difficulty = GameDifficulty.HARD
        ),
        ScienceQuestionEntry(
            id = "sq_t4", disciplineAr = "الفيزياء", disciplineEn = "Thermodynamics",
            promptAr = "ما وحدة قياس القدرة الكهربائية في النظام الدولي للوحدات (SI)؟",
            promptEn = "What is the SI unit of electrical power?",
            correctAr = "الواط (Watt)", distractorsAr = listOf("الفولت (Volt)", "الأمبير (Ampere)", "الأوم (Ohm)"),
            correctEn = "Watt (W)", distractorsEn = listOf("Volt (V)", "Ampere (A)", "Ohm (Ω)"),
            explanationAr = "الواط يساوي جول واحد في الثانية (P = V × I).",
            explanationEn = "One Watt equals one Joule per second (Power = Voltage × Current).",
            ageGroup = AgeGroup.TEENS_ADULTS, difficulty = GameDifficulty.HARD
        ),
        ScienceQuestionEntry(
            id = "sq_t5", disciplineAr = "الأمن السيبراني والذكاء", disciplineEn = "Computer Science",
            promptAr = "أي خوارزمية تعلم آلي تحسّن الأوزان بتقليل دالة الخسارة عبر حساب التدرّج؟",
            promptEn = "Which optimization method updates neural weights by following the negative gradient of loss?",
            correctAr = "الانحدار التدريجي (Gradient Descent)", distractorsAr = listOf("البحث الخطي (Linear Search)", "فرز الدمج (Merge Sort)", "تشفير التناظر (AES)"),
            correctEn = "Gradient Descent", distractorsEn = listOf("Linear Search", "Merge Sort", "AES Block Cipher"),
            explanationAr = "يحسب الانحدار التدريجي مشتقة دالة الخسارة ليتجه تدريجيًا نحو أقل خطأ ممكن.",
            explanationEn = "Gradient Descent computes loss derivatives to step iteratively toward minimum error.",
            ageGroup = AgeGroup.TEENS_ADULTS, difficulty = GameDifficulty.EXPERT
        )
    )
}
