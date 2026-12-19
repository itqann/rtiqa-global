package com.rtiqa.mobile.ui.games.garden

import kotlin.random.Random

internal enum class Track { ARABIC, ENGLISH, NUMBERS }

internal data class Lesson(
    val symbol: String,
    val word: String,
    val picture: String,
    val name: String = symbol,
    val alternate: String = symbol,
    val arabicWord: String = word
)

internal val Track.lessons: List<Lesson>
    get() = when (this) {
        Track.ARABIC -> arabic
        Track.ENGLISH -> english
        Track.NUMBERS -> numbers
    }

private val arabic = listOf(
    Lesson("ا", "أَرْنَب", "🐇", "أَلِف", "أ"),
    Lesson("ب", "بَطَّة", "🦆", "بَاء"),
    Lesson("ت", "تُفَّاحَة", "🍎", "تَاء"),
    Lesson("ث", "ثَعْلَب", "🦊", "ثَاء"),
    Lesson("ج", "جَمَل", "🐪", "جِيم"),
    Lesson("ح", "حُوت", "🐋", "حَاء"),
    Lesson("خ", "خَرُوف", "🐑", "خَاء"),
    Lesson("د", "دُبّ", "🐻", "دَال"),
    Lesson("ذ", "ذُرَة", "🌽", "ذَال"),
    Lesson("ر", "رُمَّان", "🔴", "رَاء"),
    Lesson("ز", "زَهْرَة", "🌸", "زَاي"),
    Lesson("س", "سَمَكَة", "🐟", "سِين"),
    Lesson("ش", "شَمْس", "☀️", "شِين"),
    Lesson("ص", "صَارُوخ", "🚀", "صَاد"),
    Lesson("ض", "ضِفْدَع", "🐸", "ضَاد"),
    Lesson("ط", "طَائِرَة", "✈️", "طَاء"),
    Lesson("ظ", "ظَرْف", "✉️", "ظَاء"),
    Lesson("ع", "عِنَب", "🍇", "عَيْن"),
    Lesson("غ", "غَيْمَة", "☁️", "غَيْن"),
    Lesson("ف", "فِيل", "🐘", "فَاء"),
    Lesson("ق", "قَمَر", "🌙", "قَاف"),
    Lesson("ك", "كِتَاب", "📕", "كَاف"),
    Lesson("ل", "لَيْمُون", "🍋", "لَام"),
    Lesson("م", "مَوْز", "🍌", "مِيم"),
    Lesson("ن", "نَحْلَة", "🐝", "نُون"),
    Lesson("ه", "هَدِيَّة", "🎁", "هَاء"),
    Lesson("و", "وَرْدَة", "🌹", "وَاو"),
    Lesson("ي", "يَد", "✋", "يَاء")
)

private val english = listOf(
    "apple" to "🍎", "bear" to "🐻", "cat" to "🐱", "duck" to "🦆",
    "elephant" to "🐘", "fish" to "🐟", "grapes" to "🍇", "house" to "🏠",
    "ice cream" to "🍦", "jet" to "✈️", "key" to "🔑", "lion" to "🦁",
    "moon" to "🌙", "nose" to "👃", "orange" to "🍊", "pencil" to "✏️",
    "question mark" to "❓", "rabbit" to "🐇", "star" to "⭐", "tree" to "🌳",
    "umbrella" to "☂️", "violin" to "🎻", "watermelon" to "🍉", "xylophone" to "🎶",
    "yacht" to "⛵", "zero" to "0️⃣"
).map { (word, picture) ->
    Lesson(word.first().uppercase(), word, picture, alternate = word.take(1))
}

internal fun Int.digits(eastern: Boolean): String =
    if (!eastern) toString() else toString().map { '٠' + (it - '0') }.joinToString("")

private val numbers = listOf(
    "zero" to "صِفْر", "one" to "وَاحِد", "two" to "اِثْنَان", "three" to "ثَلَاثَة",
    "four" to "أَرْبَعَة", "five" to "خَمْسَة", "six" to "سِتَّة", "seven" to "سَبْعَة",
    "eight" to "ثَمَانِيَة", "nine" to "تِسْعَة", "ten" to "عَشَرَة", "eleven" to "أَحَدَ عَشَر",
    "twelve" to "اِثْنَا عَشَر", "thirteen" to "ثَلَاثَةَ عَشَر", "fourteen" to "أَرْبَعَةَ عَشَر",
    "fifteen" to "خَمْسَةَ عَشَر", "sixteen" to "سِتَّةَ عَشَر", "seventeen" to "سَبْعَةَ عَشَر",
    "eighteen" to "ثَمَانِيَةَ عَشَر", "nineteen" to "تِسْعَةَ عَشَر", "twenty" to "عِشْرُون"
).mapIndexed { i, (word, translation) ->
    Lesson(i.toString(), word, listOf("🍎", "🍐", "🍊", "🍓", "🍋")[i % 5],
        alternate = i.digits(true), arabicWord = translation)
}

internal fun Track.id(index: Int) = "${name}:${lessons[index].symbol}"

/** A flower is a local practice marker. Only the three known options can change an answer. */
internal data class GardenRound(
    val track: Track,
    val order: List<Int>,
    val seed: Int,
    val position: Int = 0,
    val wrong: Int = 0,
    val picked: Int = 0,
    val solved: Boolean = false
) {
    val target get() = order[position]
    val lesson get() = track.lessons[target]
    val last get() = position == order.lastIndex
    val flowers get() = position + if (solved) 1 else 0
    val counted get() = picked.countOneBits()

    val options: List<Int> by lazy {
        val random = Random(seed xor target)
        val pool = track.lessons.indices.filter {
            it != target && (track != Track.NUMBERS || kotlin.math.abs(it - target) <= 3)
        }
        (pool.shuffled(random).take(2) + target).shuffled(random)
    }

    fun isWrong(index: Int) = (wrong and (1 shl index)) != 0
    fun isPicked(index: Int) = (picked and (1 shl index)) != 0

    fun pick(index: Int): GardenRound =
        if (solved || track != Track.NUMBERS || index !in 0 until target || isPicked(index)) this
        else copy(picked = picked or (1 shl index))

    fun answer(index: Int): GardenRound = when {
        solved || index !in options || isWrong(index) -> this
        index == target -> copy(solved = true)
        else -> copy(wrong = wrong or (1 shl index))
    }

    fun next(): GardenRound =
        if (!solved || last) this else GardenRound(track, order, seed, position + 1)

    companion object {
        const val SIZE = 5

        fun start(track: Track, learned: Set<String>, startAt: Int? = null, seed: Int = Random.nextInt()): GardenRound {
            val indices = track.lessons.indices.toList()
            // Introduce zero after children have counted a full row of fruit.
            val sequence = if (track == Track.NUMBERS) (1..5).toList() + 0 + indices.drop(6) else indices
            val pending = sequence.filterNot { track.id(it) in learned }
            val order = when {
                startAt != null -> indices.drop(startAt)
                pending.isNotEmpty() -> pending
                else -> indices.shuffled(Random(seed))
            }
            return GardenRound(track, order.take(SIZE), seed)
        }
    }
}
