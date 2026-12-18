package com.rtiqa.mobile.ui.games

import kotlin.random.Random

data class MemoryConceptPair(
    val pairId: String,
    val symbol: String,
    val labelAr: String,
    val labelEn: String,
    val factAr: String,
    val factEn: String
)

data class LogicPuzzle(
    val id: String,
    val categoryAr: String,
    val categoryEn: String,
    val promptAr: String,
    val promptEn: String,
    val optionsAr: List<String>,
    val optionsEn: List<String>,
    val correctOptionIndex: Int,
    val hintAr: String,
    val hintEn: String,
    val explanationAr: String,
    val explanationEn: String,
    val minAgeGroup: AgeGroup = AgeGroup.KIDS,
    val tier: GameDifficulty = GameDifficulty.EASY
)

data class PreparedLogicPuzzle(
    val id: String,
    val categoryAr: String,
    val categoryEn: String,
    val promptAr: String,
    val promptEn: String,
    val optionsAr: List<String>,
    val optionsEn: List<String>,
    val correctIndex: Int,
    val hintAr: String,
    val hintEn: String,
    val explanationAr: String,
    val explanationEn: String
)

object LogicAndMemoryBank {

    fun memoryPairCount(difficulty: GameDifficulty): Int = when (difficulty) {
        GameDifficulty.EASY -> 4
        GameDifficulty.MEDIUM -> 6
        GameDifficulty.HARD -> 8
        GameDifficulty.EXPERT -> 10
    }

    fun memoryGridColumns(difficulty: GameDifficulty): Int = when (difficulty) {
        GameDifficulty.EASY -> 4 // 4x2 = 8 cards
        GameDifficulty.MEDIUM -> 3 // 3x4 = 12 cards
        GameDifficulty.HARD -> 4 // 4x4 = 16 cards
        GameDifficulty.EXPERT -> 4 // 4x5 = 20 cards
    }

    fun getMemoryPairs(
        difficulty: GameDifficulty,
        ageGroup: AgeGroup,
        random: Random = Random.Default
    ): List<MemoryConceptPair> {
        val needed = memoryPairCount(difficulty)
        return memoryConcepts(ageGroup).shuffled(random).take(needed)
    }

    fun memoryConcepts(ageGroup: AgeGroup): List<MemoryConceptPair> = when (ageGroup) {
        AgeGroup.KIDS -> kidsMemoryConcepts
        AgeGroup.JUNIORS -> juniorsMemoryConcepts
        AgeGroup.TEENS_ADULTS -> teensAdultsMemoryConcepts
    }

    fun getLogicRound(
        difficulty: GameDifficulty,
        ageGroup: AgeGroup,
        random: Random = Random.Default
    ): List<PreparedLogicPuzzle> {
        val exactMatch = logicPuzzles.filter { it.tier == difficulty && it.minAgeGroup == ageGroup }
        val ageMatch = logicPuzzles.filter { it.minAgeGroup == ageGroup && it.tier != difficulty }
        val fallback = logicPuzzles.filter { it.minAgeGroup != ageGroup }

        val selected = (exactMatch.shuffled(random) + ageMatch.shuffled(random) + fallback.shuffled(random))
            .distinctBy { it.id }
            .take(5)

        return selected.map { puzzle ->
            val indices = puzzle.optionsAr.indices.shuffled(random)
            val newCorrectIndex = indices.indexOf(puzzle.correctOptionIndex)
            PreparedLogicPuzzle(
                id = puzzle.id,
                categoryAr = puzzle.categoryAr,
                categoryEn = puzzle.categoryEn,
                promptAr = puzzle.promptAr,
                promptEn = puzzle.promptEn,
                optionsAr = indices.map { puzzle.optionsAr[it] },
                optionsEn = indices.map { puzzle.optionsEn[it] },
                correctIndex = newCorrectIndex,
                hintAr = puzzle.hintAr,
                hintEn = puzzle.hintEn,
                explanationAr = puzzle.explanationAr,
                explanationEn = puzzle.explanationEn
            )
        }
    }

    private val kidsMemoryConcepts = listOf(
        MemoryConceptPair("sun", "☀️", "الشمس", "The Sun", "الشمس نجم يمنح الأرض الضوء والحرارة.", "The Sun is a star that gives Earth light and warmth."),
        MemoryConceptPair("earth", "🌍", "الأرض", "Earth", "الأرض هي الكوكب الثالث بُعدًا عن الشمس.", "Earth is the third planet from the Sun."),
        MemoryConceptPair("tree", "🌳", "الشجرة", "Tree", "الأشجار تنتج الأكسجين وتنقي الهواء.", "Trees produce oxygen and help clean the air."),
        MemoryConceptPair("water", "💧", "الماء", "Water", "الماء يغطي نحو 71% من سطح الأرض.", "Water covers about 71% of Earth's surface."),
        MemoryConceptPair("bee", "🐝", "النحلة", "Bee", "النحل يساعد في تلقيح الأزهار والنباتات.", "Bees help pollinate flowers and plants."),
        MemoryConceptPair("book", "📚", "الكتاب", "Book", "القراءة اليومية تنمي المفردات والخيال.", "Daily reading builds vocabulary and imagination."),
        MemoryConceptPair("compass", "🧭", "البوصلة", "Compass", "تتجه إبرة البوصلة نحو الشمال المغناطيسي تقريبًا بعيدًا عن مصادر التشويش.", "Away from magnetic interference, a compass needle points approximately toward magnetic north."),
        MemoryConceptPair("rocket", "🚀", "الصاروخ", "Rocket", "تُطلق الصواريخ الأقمار الصناعية إلى الفضاء.", "Rockets launch satellites into space."),
        MemoryConceptPair("triangle", "🔺", "مثلث", "Triangle", "المثلث شكل هندسي له 3 أضلاع و3 زوايا.", "A triangle has 3 sides and 3 angles."),
        MemoryConceptPair("light", "💡", "الطاقة", "Light Bulb", "الطاقة الكهربائية تتحول إلى ضوء داخل المصباح.", "Electrical energy turns into light inside a bulb."),
        MemoryConceptPair("moon", "🌙", "القمر", "Moon", "القمر تابع طبيعي للأرض.", "The Moon is Earth's natural satellite."),
        MemoryConceptPair("fish", "🐟", "السمكة", "Fish", "تتنفس معظم الأسماك بواسطة الخياشيم.", "Most fish breathe using gills."),
        MemoryConceptPair("seed", "🌱", "البذرة", "Seed", "يمكن للبذرة أن تنمو إلى نبات عند توفر ظروف مناسبة.", "A seed can grow into a plant under suitable conditions."),
        MemoryConceptPair("clock", "🕒", "الساعة", "Clock", "تتكون الساعة الواحدة من ستين دقيقة.", "One hour contains sixty minutes."),
        MemoryConceptPair("snow", "❄️", "الثلج", "Snow", "يتكون الثلج من بلورات جليد.", "Snow consists of ice crystals."),
        MemoryConceptPair("ear", "👂", "الأذن", "Ear", "تساعدنا الأذن على السمع والتوازن.", "The ear helps us hear and maintain balance.")
    )

    private val juniorsMemoryConcepts = listOf(
        MemoryConceptPair("atom", "⚛️", "الذرة", "Atom", "الذرة أصغر وحدة بنائية للعنصر الكيميائي.", "An atom is the basic unit of a chemical element."),
        MemoryConceptPair("dna", "🧬", "الحمض النووي", "DNA", "الحمض النووي DNA يحمل التعليمات الوراثية للكائن الحي.", "DNA carries genetic instructions in living organisms."),
        MemoryConceptPair("magnet", "🧲", "المغناطيس", "Magnet", "الأقطاب المتشابهة تتنافر والمختلفة تتجاذب.", "Like magnetic poles repel while opposite poles attract."),
        MemoryConceptPair("microscope", "🔬", "المجهر", "Microscope", "يمكّننا المجهر من رؤية الخلايا والكائنات الدقيقة.", "Microscopes reveal cells and microorganisms."),
        MemoryConceptPair("telescope", "🔭", "التلسكوب", "Telescope", "يرصد التلسكوب المجرات والكواكب البعيدة.", "Telescopes observe distant planets and galaxies."),
        MemoryConceptPair("battery", "🔋", "البطارية", "Battery", "تخزن البطارية الطاقة الكيميائية وتحولها لكهربائية.", "Batteries store chemical energy and release electrical power."),
        MemoryConceptPair("gear", "⚙️", "الخوارزمية", "Algorithm", "الخوارزمية مجموعة خطوات منظمة لحل مشكلة.", "An algorithm is an ordered set of steps to solve a problem."),
        MemoryConceptPair("globe", "🌐", "الشبكة", "Network", "الإنترنت شبكة عالمية تصل ملايين الحواسيب.", "The Internet is a global network connecting computers."),
        MemoryConceptPair("prism", "🌈", "الطيف", "Spectrum", "المنشور الزجاجي يحلل الضوء الأبيض إلى ألوان الطيف.", "A prism splits white light into spectrum colors."),
        MemoryConceptPair("balance", "⚖️", "الاتزان", "Balance", "التساوي بين طرفي المعادلة أساس حل المسائل الجبرية.", "Balance across both sides is the core of solving equations."),
        MemoryConceptPair("volcano", "🌋", "البركان", "Volcano", "قد تخرج الحمم والغازات من فتحات بركانية.", "Lava and gases can emerge from volcanic vents."),
        MemoryConceptPair("heart", "🫀", "القلب", "Heart", "يضخ القلب الدم عبر الأوعية الدموية.", "The heart pumps blood through blood vessels."),
        MemoryConceptPair("thermometer", "🌡️", "مقياس الحرارة", "Thermometer", "يقيس مقياس الحرارة درجة الحرارة.", "A thermometer measures temperature."),
        MemoryConceptPair("wave", "🌊", "الموجة", "Wave", "تنقل الموجات الطاقة دون نقل دائم للمادة.", "Waves transfer energy without permanent transport of matter."),
        MemoryConceptPair("ruler", "📏", "المسطرة", "Ruler", "تُستخدم المسطرة لقياس الأطوال.", "A ruler is used to measure lengths."),
        MemoryConceptPair("seedling", "🪴", "البناء الضوئي", "Photosynthesis", "تستخدم النباتات الضوء لصنع السكريات من الماء وثاني أكسيد الكربون.", "Plants use light to make sugars from water and carbon dioxide.")
    )

    private val teensAdultsMemoryConcepts = listOf(
        MemoryConceptPair("cpu", "🖥️", "المعالج CPU", "Processor", "وحدة المعالجة المركزية تنفذ التعليمات الحسابية والمنطقية.", "The CPU executes arithmetic and logic instructions."),
        MemoryConceptPair("lock", "🔐", "التشفير", "Encryption", "التشفير يحمي سرية البيانات أثناء النقل والتخزين.", "Encryption protects confidentiality in transit and at rest."),
        MemoryConceptPair("orbit", "🪐", "المدار", "Orbit", "توازن الجاذبية والسرعة المماسية يُبقي الكواكب في مداراتها.", "Gravity balanced with tangential speed keeps planets in orbit."),
        MemoryConceptPair("neural", "🧠", "الشبكة العصبية", "Neural Net", "تستلهم الشبكات العصبية الاصطناعية طريقة ترابط العصبونات.", "Artificial neural networks are inspired by biological neurons."),
        MemoryConceptPair("flask", "🧪", "التفاعل", "Reaction", "تحفظ التفاعلات الكيميائية الكتلة وفق قانون لافوازييه.", "Chemical reactions conserve total mass."),
        MemoryConceptPair("sigma", "∑", "المجموع Σ", "Summation", "الرمز Σ يعبّر عن جمع سلسلة من الحدود الرياضية.", "Sigma (Σ) denotes the sum of a mathematical series."),
        MemoryConceptPair("pi", "π", "باي π", "Pi (π)", "النسبة التقريبية π تساوي محيط الدائرة مقسومًا على قطرها.", "Pi (π) is the ratio of a circle's circumference to its diameter."),
        MemoryConceptPair("binary", "01", "النظام الثنائي", "Binary", "تعتمد الحواسيب الحديثة على البتّات 0 و 1 في تمثيل البيانات.", "Digital computers represent data using binary 0s and 1s."),
        MemoryConceptPair("sat", "🛰️", "الاستشعار", "Telemetry", "الأقمار الصناعية تقيس المناخ والملاحة بدقة عالية.", "Satellites power precision climate sensing and navigation."),
        MemoryConceptPair("infinity", "∞", "اللانهاية ∞", "Infinity", "الرمز ∞ يعبّر عن كمية غير محدودة في التحليل الرياضي.", "The symbol ∞ represents an unbounded mathematical quantity."),
        MemoryConceptPair("vector", "↗️", "المتجه", "Vector", "للمتجه مقدار واتجاه.", "A vector has magnitude and direction."),
        MemoryConceptPair("probability", "🎲", "الاحتمال", "Probability", "يقع احتمال أي حدث بين صفر وواحد.", "The probability of an event lies between zero and one."),
        MemoryConceptPair("database", "🗄️", "قاعدة البيانات", "Database", "تنظم قواعد البيانات المعلومات لتسهيل تخزينها واسترجاعها.", "Databases organize information for storage and retrieval."),
        MemoryConceptPair("frequency", "🎵", "التردد", "Frequency", "يقيس التردد عدد الدورات في وحدة الزمن.", "Frequency measures cycles per unit of time."),
        MemoryConceptPair("circuit", "🔌", "الدائرة", "Circuit", "تحتاج الدائرة الكهربائية البسيطة إلى مسار مغلق لمرور التيار.", "A simple electric circuit needs a closed path for current."),
        MemoryConceptPair("ecosystem", "🌿", "النظام البيئي", "Ecosystem", "يشمل النظام البيئي الكائنات الحية وبيئتها وتفاعلاتها.", "An ecosystem includes living organisms, their environment and interactions.")
    )

    internal val logicPuzzles = listOf(
        // KIDS - EASY / MEDIUM / HARD / EXPERT
        LogicPuzzle(
            id = "lp_k_1",
            categoryAr = "أنماط بصرية",
            categoryEn = "Visual Patterns",
            promptAr = "أكمل النمط المتكرر: 🔺، 🟦، 🔺، 🟦، 🔺، ؟",
            promptEn = "Complete the pattern: 🔺, 🟦, 🔺, 🟦, 🔺, ?",
            optionsAr = listOf("🟦", "🟢", "⭐", "🔺"),
            optionsEn = listOf("🟦", "🟢", "⭐", "🔺"),
            correctOptionIndex = 0,
            hintAr = "لاحظ التبديل المنتظم بين شكلين فقط.",
            hintEn = "Notice the alternating rhythm between two shapes.",
            explanationAr = "النمط يتناوب بانتظام: مثلث ثم مربع، وبعد المثلث يأتي المربع 🟦.",
            explanationEn = "The pattern alternates triangle then square, so 🟦 follows 🔺.",
            minAgeGroup = AgeGroup.KIDS,
            tier = GameDifficulty.EASY
        ),
        LogicPuzzle(
            id = "lp_k_2",
            categoryAr = "تسلسل عددي",
            categoryEn = "Number Sequence",
            promptAr = "ما العدد التالي في النمط: 5، 10، 15، 20، ؟",
            promptEn = "What is the next number: 5, 10, 15, 20, ?",
            optionsAr = listOf("25", "22", "30", "24"),
            optionsEn = listOf("25", "22", "30", "24"),
            correctOptionIndex = 0,
            hintAr = "كم نضيف في كل خطوة؟",
            hintEn = "How much is added at each step?",
            explanationAr = "نضيف 5 في كل خطوة، إذن 20 + 5 = 25.",
            explanationEn = "Add 5 each step: 20 + 5 = 25.",
            minAgeGroup = AgeGroup.KIDS,
            tier = GameDifficulty.EASY
        ),
        LogicPuzzle(
            id = "lp_k_3",
            categoryAr = "المختلف بين المجموعة",
            categoryEn = "Odd One Out",
            promptAr = "أي عنصر لا ينتمي لنفس المجموعة؟ تفاح، موز، جزر، عنب",
            promptEn = "Which item does not belong? Apple, Banana, Carrot, Grape",
            optionsAr = listOf("جزر", "تفاح", "موز", "عنب"),
            optionsEn = listOf("Carrot", "Apple", "Banana", "Grape"),
            correctOptionIndex = 0,
            hintAr = "فكّر في الفرق بين الفواكه والخضروات.",
            hintEn = "Think about fruits vs. vegetables.",
            explanationAr = "التفاح والموز والعنب فواكه، بينما الجزر من الخضروات الجذرية.",
            explanationEn = "Apple, banana, and grape are fruits, whereas carrot is a root vegetable.",
            minAgeGroup = AgeGroup.KIDS,
            tier = GameDifficulty.MEDIUM
        ),
        LogicPuzzle(
            id = "lp_k_4",
            categoryAr = "ترتيب منطقي",
            categoryEn = "Logical Ordering",
            promptAr = "ليلى أطول من سارة، وهند أقصر من سارة. من الأطول؟",
            promptEn = "Layla is taller than Sara, and Hind is shorter than Sara. Who is tallest?",
            optionsAr = listOf("ليلى", "سارة", "هند", "سارة وليلى متساويتان"),
            optionsEn = listOf("Layla", "Sara", "Hind", "Sara and Layla are equal"),
            correctOptionIndex = 0,
            hintAr = "رتّب الأسماء من الأطول إلى الأقصر.",
            hintEn = "Order the names from tallest to shortest.",
            explanationAr = "الترتيب من الأطول للأقصر: ليلى ثم سارة ثم هند، إذن ليلى هي الأطول.",
            explanationEn = "From tallest to shortest: Layla > Sara > Hind, so Layla is tallest.",
            minAgeGroup = AgeGroup.KIDS,
            tier = GameDifficulty.MEDIUM
        ),
        LogicPuzzle(
            id = "lp_k_5",
            categoryAr = "تسلسل متصاعد",
            categoryEn = "Growing Sequence",
            promptAr = "أوجد العدد المفقود: 2، 4، 7، 11، 16، ؟",
            promptEn = "Find the missing number: 2, 4, 7, 11, 16, ?",
            optionsAr = listOf("22", "20", "21", "24"),
            optionsEn = listOf("22", "20", "21", "24"),
            correctOptionIndex = 0,
            hintAr = "احسب الفرق بين كل عددين متتاليين: +2، +3، +4...",
            hintEn = "Check the differences: +2, +3, +4...",
            explanationAr = "الزيادات تزيد بمقدار 1 كل مرة (+2، +3، +4، +5، +6)، إذن 16 + 6 = 22.",
            explanationEn = "The step increases by 1 each time (+2, +3, +4, +5, +6), so 16 + 6 = 22.",
            minAgeGroup = AgeGroup.KIDS,
            tier = GameDifficulty.HARD
        ),
        LogicPuzzle(
            id = "lp_k_6",
            categoryAr = "لغز التوقيت",
            categoryEn = "Time Reasoning",
            promptAr = "بدأت الحصة الساعة 9:15 صباحًا واستمرت 45 دقيقة. متى انتهت؟",
            promptEn = "A class started at 9:15 AM and lasted 45 minutes. When did it end?",
            optionsAr = listOf("10:00 صباحًا", "9:55 صباحًا", "10:15 صباحًا", "9:45 صباحًا"),
            optionsEn = listOf("10:00 AM", "9:55 AM", "10:15 AM", "9:45 AM"),
            correctOptionIndex = 0,
            hintAr = "كم دقيقة في الساعة الكاملة؟ (60 دقيقة)",
            hintEn = "How many minutes make one full hour? (60 minutes)",
            explanationAr = "15 + 45 = 60 دقيقة، أي ساعة كاملة بعد التاسعة فتصبح 10:00 صباحًا.",
            explanationEn = "15 + 45 = 60 minutes, completing the hour at 10:00 AM.",
            minAgeGroup = AgeGroup.KIDS,
            tier = GameDifficulty.EXPERT
        ),

        // JUNIORS - EASY / MEDIUM / HARD / EXPERT
        LogicPuzzle(
            id = "lp_j_1",
            categoryAr = "مضاعفة هندسية",
            categoryEn = "Geometric Sequence",
            promptAr = "ما العدد التالي في المتتالية: 3، 6، 12، 24، ؟",
            promptEn = "What comes next: 3, 6, 12, 24, ?",
            optionsAr = listOf("48", "36", "42", "54"),
            optionsEn = listOf("48", "36", "42", "54"),
            correctOptionIndex = 0,
            hintAr = "قارن بين كل حد والحد السابق له بالضرب.",
            hintEn = "Compare each term with the previous one by multiplication.",
            explanationAr = "كل حد يساوي ضعف السابق (× 2)، إذن 24 × 2 = 48.",
            explanationEn = "Each term is doubled (× 2), so 24 × 2 = 48.",
            minAgeGroup = AgeGroup.JUNIORS,
            tier = GameDifficulty.EASY
        ),
        LogicPuzzle(
            id = "lp_j_2",
            categoryAr = "قياس منطقي",
            categoryEn = "Syllogism",
            promptAr = "كل الكواكب تدور حول نجوم، والأرض كوكب. ماذا نستنتج حتمًا؟",
            promptEn = "All planets orbit stars, and Earth is a planet. What must be true?",
            optionsAr = listOf("الأرض تدور حول نجم", "كل النجوم كواكب", "الأرض هي الشمس", "لا يمكن الاستنتاج"),
            optionsEn = listOf("Earth orbits a star", "All stars are planets", "Earth is the Sun", "Cannot be deduced"),
            correctOptionIndex = 0,
            hintAr = "طبّق القاعدة العامة على الحالة الخاصة (الأرض).",
            hintEn = "Apply the general rule to the specific case (Earth).",
            explanationAr = "بما أن كل الكواكب تدور حول نجم والأرض كوكب، فإن الأرض تدور حول نجم (الشمس).",
            explanationEn = "By deductive syllogism, Earth is a planet and therefore orbits a star.",
            minAgeGroup = AgeGroup.JUNIORS,
            tier = GameDifficulty.EASY
        ),
        LogicPuzzle(
            id = "lp_j_3",
            categoryAr = "مربعات الأعداد",
            categoryEn = "Square Numbers",
            promptAr = "أوجد العدد التالي: 1، 4، 9، 16، 25، ؟",
            promptEn = "Find the next number: 1, 4, 9, 16, 25, ?",
            optionsAr = listOf("36", "32", "35", "49"),
            optionsEn = listOf("36", "32", "35", "49"),
            correctOptionIndex = 0,
            hintAr = "هذه الأعداد هي 1²، 2²، 3²، 4²، 5²...",
            hintEn = "These are 1², 2², 3², 4², 5²...",
            explanationAr = "الحد السادس هو مربع العدد 6، أي 6 × 6 = 36.",
            explanationEn = "The 6th term is 6² = 36.",
            minAgeGroup = AgeGroup.JUNIORS,
            tier = GameDifficulty.MEDIUM
        ),
        LogicPuzzle(
            id = "lp_j_4",
            categoryAr = "دوران الاتجاهات",
            categoryEn = "Direction Rotation",
            promptAr = "تتجه بوصلة نحو الشمال، ثم تدور 90° مع عقارب الساعة مرتين. إلى أين تشير الآن؟",
            promptEn = "Facing North, you turn 90° clockwise twice. Which direction are you facing?",
            optionsAr = listOf("الجنوب", "الشرق", "الغرب", "الشمال"),
            optionsEn = listOf("South", "East", "West", "North"),
            correctOptionIndex = 0,
            hintAr = "90° + 90° = 180° (نصف دورة كاملة).",
            hintEn = "90° + 90° = 180° (half turn).",
            explanationAr = "دوران 180 درجة يعكس الاتجاه تمامًا من الشمال إلى الجنوب.",
            explanationEn = "A 180° turn reverses North directly to South.",
            minAgeGroup = AgeGroup.JUNIORS,
            tier = GameDifficulty.MEDIUM
        ),
        LogicPuzzle(
            id = "lp_j_5",
            categoryAr = "متتالية فيبوناتشي",
            categoryEn = "Fibonacci Sequence",
            promptAr = "أوجد العدد التالي: 1، 1، 2، 3، 5، 8، 13، ؟",
            promptEn = "Find the next number: 1, 1, 2, 3, 5, 8, 13, ?",
            optionsAr = listOf("21", "18", "20", "26"),
            optionsEn = listOf("21", "18", "20", "26"),
            correctOptionIndex = 0,
            hintAr = "اجمع آخر عددين معًا.",
            hintEn = "Add the last two numbers together.",
            explanationAr = "في متتالية فيبوناتشي كل عدد يساوي مجموع السابقين: 8 + 13 = 21.",
            explanationEn = "In Fibonacci, each number is the sum of the two before it: 8 + 13 = 21.",
            minAgeGroup = AgeGroup.JUNIORS,
            tier = GameDifficulty.HARD
        ),
        LogicPuzzle(
            id = "lp_j_6",
            categoryAr = "منطق الشفرات",
            categoryEn = "Cipher Logic",
            promptAr = "إذا كانت كلمة CAT تقابل 3-1-20 حسب ترتيب الحروف الإنجليزية، فما رمز DOG؟",
            promptEn = "If CAT is coded as 3-1-20 by alphabet position, what is DOG?",
            optionsAr = listOf("4-15-7", "4-14-7", "5-15-8", "3-15-6"),
            optionsEn = listOf("4-15-7", "4-14-7", "5-15-8", "3-15-6"),
            correctOptionIndex = 0,
            hintAr = "D هو الحرف الرابع، وG هو الحرف السابع.",
            hintEn = "D is the 4th letter and G is the 7th letter.",
            explanationAr = "الترتيب الأبجدي: D=4، O=15، G=7، إذن الرمز هو 4-15-7.",
            explanationEn = "Alphabet positions: D=4, O=15, G=7, so DOG is 4-15-7.",
            minAgeGroup = AgeGroup.JUNIORS,
            tier = GameDifficulty.EXPERT
        ),

        // TEENS & ADULTS - EASY / MEDIUM / HARD / EXPERT
        LogicPuzzle(
            id = "lp_t_1",
            categoryAr = "الأعداد الأولية",
            categoryEn = "Prime Sequences",
            promptAr = "أكمل تسلسل الأعداد الأولية: 11، 13، 17، 19، 23، ؟",
            promptEn = "Complete the prime sequence: 11, 13, 17, 19, 23, ?",
            optionsAr = listOf("29", "25", "27", "31"),
            optionsEn = listOf("29", "25", "27", "31"),
            correctOptionIndex = 0,
            hintAr = "العدد الأولي لا يقبل القسمة إلا على 1 ونفسه.",
            hintEn = "A prime number has exactly two divisors: 1 and itself.",
            explanationAr = "25 يقبل القسمة على 5 و27 على 3، أما أول عدد أولي بعد 23 فهو 29.",
            explanationEn = "25 is divisible by 5 and 27 by 3; the next prime after 23 is 29.",
            minAgeGroup = AgeGroup.TEENS_ADULTS,
            tier = GameDifficulty.EASY
        ),
        LogicPuzzle(
            id = "lp_t_2",
            categoryAr = "استدلال شرطي",
            categoryEn = "Conditional Logic",
            promptAr = "إذا كان البرنامج يعمل بدون أخطاء فإن الاختبارات تنجح. الاختبارات فشلت اليوم. ماذا نستنتج؟",
            promptEn = "If the build is bug-free, all tests pass. Today the tests failed. What follows?",
            optionsAr = listOf("البرنامج يحتوي على خطأ", "البرنامج خالٍ من الأخطاء", "الاختبارات لم تُنفّذ", "لا علاقة بينهما"),
            optionsEn = listOf("The build has at least one bug", "The build is bug-free", "Tests did not run", "No logical link"),
            correctOptionIndex = 0,
            hintAr = "استخدم عكس النقيض (Modus Tollens): إذا كان P → Q وكان ¬Q، فإن ¬P.",
            hintEn = "Use Modus Tollens: if P → Q and ¬Q, then ¬P.",
            explanationAr = "قاعدة عكس النقيض: عدم تحقق النتيجة (فشل الاختبارات) يثبت عدم تحقق الشرط (وجود خطأ).",
            explanationEn = "By Modus Tollens, since the tests failed, the build cannot be bug-free.",
            minAgeGroup = AgeGroup.TEENS_ADULTS,
            tier = GameDifficulty.MEDIUM
        ),
        LogicPuzzle(
            id = "lp_t_3",
            categoryAr = "مكعبات الأعداد",
            categoryEn = "Cubic Progression",
            promptAr = "ما العدد التالي: 1، 8، 27، 64، 125، ؟",
            promptEn = "Find the next term: 1, 8, 27, 64, 125, ?",
            optionsAr = listOf("216", "196", "225", "256"),
            optionsEn = listOf("216", "196", "225", "256"),
            correctOptionIndex = 0,
            hintAr = "جرّب رفع الأعداد 1، 2، 3، 4، 5 إلى القوة الثالثة.",
            hintEn = "Try cubing 1, 2, 3, 4, 5...",
            explanationAr = "الحدود هي 1³، 2³، 3³، 4³، 5³، والحد التالي هو 6³ = 216.",
            explanationEn = "Terms are n³: 6³ = 6 × 6 × 6 = 216.",
            minAgeGroup = AgeGroup.TEENS_ADULTS,
            tier = GameDifficulty.MEDIUM
        ),
        LogicPuzzle(
            id = "lp_t_4",
            categoryAr = "تعقيد الخوارزميات",
            categoryEn = "Algorithmic Thinking",
            promptAr = "للبحث عن اسم في قائمة مرتّبة من 1024 اسمًا بالبحث الثنائي، ما أقصى عدد من المقارنات؟",
            promptEn = "Using binary search on a sorted list of 1024 names, what is the worst-case comparisons?",
            optionsAr = listOf("10 أو 11 مقارنة", "512 مقارنة", "1024 مقارنة", "100 مقارنة"),
            optionsEn = listOf("10 to 11 comparisons", "512 comparisons", "1024 comparisons", "100 comparisons"),
            correctOptionIndex = 0,
            hintAr = "البحث الثنائي ينصّف المساحة في كل خطوة: 2¹⁰ = 1024.",
            hintEn = "Binary search halves the search space each step: 2¹⁰ = 1024.",
            explanationAr = "بما أن log₂(1024) = 10، يكفي نحو 10–11 مقارنة في أسوأ الحالات بدل 1024.",
            explanationEn = "Since log₂(1024) = 10, binary search needs at most 11 steps.",
            minAgeGroup = AgeGroup.TEENS_ADULTS,
            tier = GameDifficulty.HARD
        ),
        LogicPuzzle(
            id = "lp_t_5",
            categoryAr = "متتالية مزدوجة القاعدة",
            categoryEn = "Dual-Rule Sequence",
            promptAr = "ما العدد التالي: 2، 5، 11، 23، 47، ؟",
            promptEn = "What comes next: 2, 5, 11, 23, 47, ?",
            optionsAr = listOf("95", "94", "96", "91"),
            optionsEn = listOf("95", "94", "96", "91"),
            correctOptionIndex = 0,
            hintAr = "اضرب الحد السابق في 2 ثم أضف عددًا ثابتًا.",
            hintEn = "Double the previous number and add a constant.",
            explanationAr = "القاعدة هي (الحد × 2) + 1: إذن (47 × 2) + 1 = 94 + 1 = 95.",
            explanationEn = "The rule is (previous × 2) + 1: (47 × 2) + 1 = 95.",
            minAgeGroup = AgeGroup.TEENS_ADULTS,
            tier = GameDifficulty.HARD
        ),
        LogicPuzzle(
            id = "lp_t_6",
            categoryAr = "الاحتمالات والمنطق",
            categoryEn = "Combinatorial Logic",
            promptAr = "إذا ألقينا عملة معدنية متزنة 3 مرات، فما احتمال ظهور «صورة» مرة واحدة على الأقل؟",
            promptEn = "Flip a fair coin 3 times. What is the probability of getting at least one Heads?",
            optionsAr = listOf("7/8", "1/2", "3/8", "5/8"),
            optionsEn = listOf("7/8", "1/2", "3/8", "5/8"),
            correctOptionIndex = 0,
            hintAr = "احسب احتمال عدم ظهور أي صورة إطلاقًا (كتابة في المرات الثلاث) ثم اطرحه من 1.",
            hintEn = "Compute 1 minus the probability of getting all Tails.",
            explanationAr = "احتمال ظهور كتابة 3 مرات هو (1/2)³ = 1/8، إذن احتمال صورة واحدة على الأقل = 1 − 1/8 = 7/8.",
            explanationEn = "P(all Tails) = (1/2)³ = 1/8, so P(at least one Heads) = 1 − 1/8 = 7/8.",
            minAgeGroup = AgeGroup.TEENS_ADULTS,
            tier = GameDifficulty.EXPERT
        )
    )
}
