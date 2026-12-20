package com.rtiqa.core.ai

/** A learning path is a preference. It never grants account permissions or records an age. */
enum class StudyPath { COUNT, STORY, FRACTIONS, MOTION, DATA, TEACHING, SELF_STUDY }

data class StudyProgress(val completed: Int = 0, val mastery: Int = 0) {
    init { require(completed in 0..999999 && mastery in 0..6) }
    val tier get() = mastery / 3

    fun advance(assisted: Boolean) = StudyProgress(
        (completed + 1).coerceAtMost(999999),
        (mastery + if (assisted) -1 else 1).coerceIn(0, 6)
    )
}

data class Journey(val metres: Int, val seconds: Int)

data class GuidedTask(
    val prompt: String,
    val choices: List<String>,
    val correct: Int,
    val hint: String,
    val explanation: String,
    val left: Int = 0,
    val right: Int = 0,
    val motion: Journey? = null
) {
    val total get() = left + right
}

data class GuidedRound(
    val task: GuidedTask,
    val counted: List<Int> = emptyList(),
    val misses: Set<Int> = emptySet(),
    val helped: Boolean = false,
    val solved: Boolean = false
) {
    fun tap(index: Int): GuidedRound =
        if (solved || index !in 0 until task.total || index in counted) this
        else copy(counted = counted + index)

    fun help() = if (solved) this else copy(helped = true)

    fun answer(index: Int): GuidedRound = when {
        solved || index !in task.choices.indices || index in misses -> this
        index == task.correct -> copy(solved = true)
        else -> copy(helped = true, misses = misses + index, counted = emptyList())
    }

    fun feedback(ar: Boolean): String = when {
        solved -> (if (ar) "أحسنت! " else "Well done! ") + task.explanation
        misses.size >= 2 -> task.explanation
        misses.isNotEmpty() -> (if (ar) "لنجرّب معًا. " else "Let's try together. ") + task.hint
        helped -> task.hint
        else -> ""
    }
}

/** Bilingual lessons designed for an unconnected classroom. No input, login or model required. */
object GuidedStudy {
    fun start(path: StudyPath, progress: StudyProgress, ar: Boolean): GuidedRound {
        val step = progress.completed
        val tier = progress.tier
        fun say(a: String, e: String) = if (ar) a else e
        fun n(value: Int) = if (ar) value.toString().map { '٠' + (it - '0') }.joinToString("") else value.toString()
        fun task(prompt: String, answer: String, other: String, third: String, hint: String,
                 why: String, left: Int = 0, right: Int = 0): GuidedRound {
            val pos = (step * 2 + tier + 1) % 3
            val choices = mutableListOf(other, third).apply { add(pos, answer) }
            return GuidedRound(GuidedTask(prompt, choices, pos, hint, why, left, right))
        }
        fun numeric(prompt: String, answer: Int, hint: String, why: String, left: Int = 0, right: Int = 0) =
            task(prompt, n(answer), n(answer - 1), n(answer + 1), hint, why, left, right)

        return when (path) {
            StudyPath.COUNT -> {
                val a = if (step == 0) 3 else 1 + tier + step % 3
                val b = if (step == 0) 2 else 1 + tier + (step / 3 + 1) % 3
                val total = a + b
                val prompt = if (step == 0) say(
                    "مرحبًا! معك ثلاث تفاحات، وأعطاك والدك تفاحتين. كم تفاحة معك الآن؟",
                    "Hello! You have three apples. Your dad gives you two more. How many apples do you have now?"
                ) else say("تفّاح في سلّتين. في الأولى ${n(a)} وفي الثانية ${n(b)}. كم تفاحة في السلّتين معًا؟",
                    "There are $a apples in one basket and $b in another. How many apples altogether?")
                val steps = (a + 1..total).joinToString(say("، ", ", ")) { n(it) }
                numeric(prompt, total, say("المس تفاحات المجموعة الأولى، ثم واصل العدّ في الثانية دون أن تبدأ من جديد.",
                    "Tap the apples in the first group. Keep counting in the next group without starting over."),
                    say("نبدأ من ${n(a)} ثم نعدّ $steps. صار المجموع ${n(total)}.",
                        "Start at $a and count on $steps. That makes $total."), a, b)
            }
            StudyPath.STORY -> when (step % 3) {
                0 -> task(say("وضعت مريم بذرة في التراب وسقتها كل يوم. بعد أيام رأت ورقتين خضراوين. ماذا فعلت أولًا؟",
                    "Mariam planted a seed and watered it every day. Days later, she saw two green leaves. What did she do first?"),
                    say("زرعت البذرة", "Planted the seed"), say("رأت ورقتين", "Saw two leaves"), say("قطفت ثمرة", "Picked a fruit"),
                    say("استمع إلى بداية القصة.", "Listen to the beginning."),
                    say("زرعت البذرة ثم سقتها، وبعد ذلك ظهرت الورقتان.", "She planted the seed, watered it, then saw the leaves."))
                1 -> task(say("رأى سامي عصفورًا يبحث عن الماء. ملأ صحنًا صغيرًا ووضعه في الظل. لماذا ملأ الصحن؟",
                    "Sami saw a bird looking for water. He filled a small dish and put it in the shade. Why did he fill it?"),
                    say("ليشرب العصفور", "So the bird could drink"), say("ليزرع شجرة", "To plant a tree"), say("ليغسل يديه", "To wash his hands"),
                    say("عمّ كان العصفور يبحث؟", "What did the bird need?"),
                    say("بحث العصفور عن الماء، فساعده سامي.", "The bird needed water, so Sami helped."))
                else -> task(say("كان لدى نور كتاب واحد وأراد صديقاها قراءته. جلسوا معًا وقرأت لهم. ما عنوان القصة الأنسب؟",
                    "Nour had one book. Two friends wanted to read it. They sat together and Nour read aloud. Which title fits?"),
                    say("كتاب يجمعنا", "A book to share"), say("يوم في السوق", "Market day"), say("رحلة بحرية", "A sea journey"),
                    say("ما الشيء الذي شاركه الأصدقاء؟", "What did the friends share?"),
                    say("قرأ الأصدقاء كتابًا واحدًا معًا.", "The friends enjoyed one book together."))
            }
            StudyPath.FRACTIONS -> {
                val people = 2 + tier + step % 2
                val share = 2 + (step * 3 + tier) % 5
                val pieces = people * share
                numeric(say("نقسّم رغيفًا إلى ${n(pieces)} قطعة متساوية ونوزّعه بالتساوي على ${n(people)} أشخاص. كم قطعة لكل شخص؟",
                    "A loaf is cut into $pieces equal pieces. Share them equally among $people people. How many pieces does each get?"),
                    share, say("ارسم دائرة لكل شخص. ضع نقطة في كل دائرة بالتناوب حتى تنتهي القطع.",
                        "Draw a circle per person. Add one dot to each circle in turn until all pieces are used."),
                    say("نصيب كل شخص ${n(share)} قطع. نتحقق بضرب ${n(share)} في ${n(people)} فنحصل على ${n(pieces)}.",
                        "Each gets $share pieces. Check by multiplying $share by $people to get $pieces."))
            }
            StudyPath.MOTION -> {
                val speed = 2 + step % 5 + tier * 3
                val time = 3 + step % 4
                val distance = speed * time
                val challenge = numeric(say("قطعت درّاجة ${n(distance)} مترًا خلال ${n(time)} ثوانٍ. ما متوسط سرعتها بالمتر في الثانية؟",
                    "A bicycle covers $distance metres in $time seconds. What is its average speed in metres per second?"),
                    speed, say("وزّع المسافة على عدد الثواني. تخيّل موضع الدراجة في نهاية كل ثانية بسرعة ثابتة.",
                        "Divide the distance by the time. Imagine equal steps each second."),
                    say("نقسم ${n(distance)} على ${n(time)} فنحصل على ${n(speed)} متر في الثانية. ضاعف الزمن والمسافة معًا، هل تتغيّر السرعة؟",
                        "Divide $distance by $time to get $speed m/s. What happens if distance and time both double?"))
                challenge.copy(task = challenge.task.copy(motion = Journey(distance, time)))
            }
            StudyPath.DATA -> {
                val low = 4 + step % 7
                val high = low + 3 * (tier + 1)
                val mean = low + 2 * (tier + 1)
                numeric(say("متوسط مجموعة من ${n(10)} قياسات هو ${n(low)}، ومتوسط ${n(20)} قياسًا إضافيًا هو ${n(high)}. ما متوسط القياسات كلها؟",
                    "Ten measurements have mean $low. Twenty more have mean $high. Find the overall mean."),
                    mean, say("حوّل متوسط كل مجموعة إلى مجموع بضربه في حجمها. اقسم مجموع القيم على عددها الكلي.",
                        "Multiply each mean by its group size. Divide the combined sum by the total sample size."),
                    say("للمجموعة الثانية ضعف وزن الأولى. مجموع القيم ${n(mean * 30)}، وبالقسمة على ٣٠ نحصل على ${n(mean)}.",
                        "The second group has twice the weight. The total is ${mean * 30}. Divide by 30 to get $mean."))
            }
            StudyPath.TEACHING -> if (step % 2 == 0) task(
                say("معك صف كبير وسبورة فقط. بعد شرح الجمع، كيف تعرف في دقيقة من يحتاج مساعدة؟",
                    "You have a large class and a board. After teaching addition, how can you check everyone in one minute?"),
                say("اعرض مسألة صغيرة واطلب من الجميع إظهار الإجابة بالأصابع معًا", "Show a small sum. Everyone answers together with fingers"),
                say("اسأل أسرع طالب", "Ask the fastest student"), say("أعد الشرح نفسه", "Repeat the explanation"),
                say("اختر ما يكشف فهم كل طالب.", "Look for evidence from every student."),
                say("جرّب اثنين زائد ثلاثة. دع من تعثّر يعدّ خمس حصوات، ثم اختبره بمثال جديد.",
                    "Try two plus three. Let a learner who struggled count five stones, then check with a different sum."))
                else task(say("يشترك أربعة طلاب في كتاب واحد. كيف يتدرّب الأربعة على فهم فقرة؟",
                    "Four students share one book. How can all four practise understanding a paragraph?"),
                    say("يتناوبون القراءة والسؤال والشرح والتلخيص", "Rotate reading, questioning, explaining and summarising"),
                    say("يقرأ واحد دائمًا", "One reads every time"), say("ينسخون العنوان", "Copy the title"),
                    say("وزّع أدوارًا تتغير مع كل فقرة.", "Change roles after each paragraph."),
                    say("اختم بسؤال قصير يجيب عنه كل طالب بمفرده.", "Finish with a short question each learner answers alone."))
            StudyPath.SELF_STUDY -> if (step % 2 == 0) task(
                say("قرأت صفحة وبقيت لك خمس دقائق. كيف تتحقق مما تذكّرته؟", "You read a page and have five minutes left. How do you check what you remember?"),
                say("أغلق الكتاب وأشرح الفكرة ثم أقارن", "Close the book, explain and compare"),
                say("أعدّ السطور", "Count the lines"), say("ألوّن الصفحة كلها", "Highlight the entire page"),
                say("جرّب استرجاع الفكرة من الذاكرة.", "Try to recall the idea from memory."),
                say("اكتب ثلاث أفكار دون النظر إلى الصفحة. راجع الناقص غدًا.", "Recall three ideas without looking. Review the gaps tomorrow."))
                else task(say("أخطأت في مسألة بعد مراجعة الحل. ما خطوتك التالية؟", "You made a mistake after reading a solution. What next?"),
                    say("أحدّد أول خطوة أخطأت فيها وأحلّ مثالًا مشابهًا", "Find the first wrong step and solve a similar example"),
                    say("أحفظ الجواب وحده", "Memorise the final answer"), say("أترك الموضوع", "Skip this topic"),
                    say("ابحث عن سبب الخطأ.", "Look for the reason behind the mistake."),
                    say("اشرح الخطوة ثم اختبرها بأعداد أخرى.", "Explain the step, then test it with new numbers."))
        }
    }
}
