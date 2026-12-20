package com.rtiqa.mobile.ui.games.garden

import java.util.Locale
import kotlin.random.Random

internal enum class Challenge { FIND, TRACE, SPELL, READ, SENTENCE, WRITE, COUNT, CALCULATE, LISTEN, SIGN, PATTERN }

internal data class Mission(
    val id: String,
    val kind: Challenge,
    val picture: String,
    val speech: String,
    val parts: List<String>,
    val pool: List<String> = emptyList(),
    val clue: String = "",
    val quantity: Int? = null,
    val addend: Int? = null,
    val addition: Boolean = true,
    val directions: String = "",
    val patternPrefix: List<String> = emptyList(),
) {
    val answer get() = when (kind) {
        Challenge.SENTENCE, Challenge.PATTERN -> parts.joinToString(" ")
        Challenge.SPELL -> parts.joinToString("")
        else -> parts.single()
    }

    fun choices(step: Int, attempt: Int = 0): List<String> {
        val target = parts[step]
        val random = Random(id.hashCode() xor (step * 31) xor (attempt * 97))
        return (pool.distinct().filter { it != target }.shuffled(random).take(2) + target).shuffled(random)
    }

    fun acceptsWriting(input: String): Boolean =
        kind == Challenge.WRITE && normalizeWriting(input) == normalizeWriting(answer)
}

internal data class Chapter(val id: String, val icon: String, val title: String, val missions: List<Mission>) {
    fun resume(done: Set<String>): Int = missions.indexOfFirst { it.id !in done }.coerceAtLeast(0)
}

// Ignore optional vowel marks and spacing differences, but preserve letters and hamza.
internal fun String.plain() = replace(Regex("[ً-ْ]"), "")
internal fun normalizeWriting(input: String): String =
    input.plain().trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

internal fun journey(learnArabic: Boolean, uiArabic: Boolean = learnArabic): List<Chapter> {
    val alphabet = if (learnArabic) Track.ARABIC.lessons else Track.ENGLISH.lessons
    val lang = if (learnArabic) "ar" else "en"
    val symbols = alphabet.map { it.symbol }
    val letters = alphabet.flatMap { it.word.plain().map { ch -> ch.toString() } }.distinct()
    val words = alphabet.map { it.word.plain() }
    val lines = if (learnArabic) listOf(
        "🚪" to "هذا باب", "📕" to "هذا كتاب", "🌙" to "أرى القمر", "🍎" to "آكل تفاحة",
        "🌳" to "أرسم شجرة", "💧" to "أشرب الماء", "🏠" to "أعود إلى البيت", "📖" to "أقرأ قصة قصيرة"
    ) else listOf(
        "🚪" to "Open the door", "📕" to "This is a book", "🌙" to "I see the moon",
        "🍎" to "I eat an apple", "🌳" to "I draw a tree", "💧" to "I drink water",
        "🏠" to "I go home", "📖" to "I read a story"
    )
    // Learn the alphabet first; then build unfamiliar combinations of letters and words.
    val letterMissions = alphabet.flatMap { l ->
        val key = "journey.2.$lang.${l.symbol}"
        val variants = if (learnArabic) listOf(l.symbol) else listOf(l.symbol, l.alternate)
        listOf(Mission("$key.find", Challenge.FIND, l.picture, l.name + ". " + l.word,
            listOf(l.symbol), symbols, l.symbol)) +
            variants.mapIndexed { index, value ->
                Mission("$key.trace.$index", Challenge.TRACE, l.picture, l.name, listOf(value))
            }
    }
    val wordMissions = alphabet.flatMapIndexed { i, l ->
        val key = "journey.2.$lang.${l.symbol}"
        val word = words[i]
        listOf(
            Mission("$key.spell", Challenge.SPELL, l.picture, l.word, word.map { ch -> ch.toString() }, letters, l.word),
            Mission("$key.read", Challenge.READ, l.picture, l.word, listOf(word), words),
            Mission("$key.write", Challenge.WRITE, l.picture, l.word, listOf(word))
        )
    }
    val story = lines.flatMapIndexed { i, (icon, line) ->
        val key = "journey.2.$lang.story.$i"
        listOf(
            Mission("$key.build", Challenge.SENTENCE, icon, line, line.split(" "),
                lines.flatMap { it.second.split(" ") }, line),
            Mission("$key.read", Challenge.READ, icon, line, listOf(line), lines.map { it.second }),
            Mission("$key.write", Challenge.WRITE, icon, line, listOf(line))
        )
    }
    // Start with tangible quantities. Zero is introduced after five.
    val digits = (0..20).map { it.digits(learnArabic) }
    val count = ((1..5).toList() + 0 + (6..20)).map { i ->
        val lesson = Track.NUMBERS.lessons[i]
        Mission("journey.2.$lang.count.$i", Challenge.COUNT, lesson.picture,
            if (learnArabic) lesson.arabicWord else lesson.word, listOf(digits[i]), digits,
            quantity = i)
    }
    val market = (1..10).flatMap { x ->
        val y = (x + 1) / 2
        listOf(true, false).map { add ->
            val sign = if (add) "+" else "−"
            val total = if (add) x + y else x - y
            val task = if (uiArabic) {
                if (add) "معك $x من التفاح. أضف $y. كم صار معك؟" else "معك $x من التفاح. بِع $y. كم بقي؟"
            } else {
                val fruit = if (x == 1) "apple" else "apples"
                if (add) "You have $x $fruit. Add $y. How many now?" else "You have $x $fruit. Sell $y. How many remain?"
            }
            Mission("journey.2.$lang.market.$x.$sign", Challenge.CALCULATE, "🍎", task,
                listOf(digits[total]), digits, "\u2066${digits[x]} $sign ${digits[y]} = ?\u2069",
                quantity = x, addend = y, addition = add)
        }
    }
    return listOf(
        Chapter("letters", "🚪", if (uiArabic) "بوابة الحروف" else "Letter gate", letterMissions),
        Chapter("words", "🔑", if (uiArabic) "مفاتيح الكلمات" else "Word keys", wordMissions),
        Chapter("story", "📖", if (uiArabic) "رسائل مصوّرة" else "Picture messages", story),
        Chapter("count", "🧺", if (uiArabic) "حصاد الحديقة" else "Garden harvest", count),
        Chapter("market", "🍎", if (uiArabic) "سوق التفاح" else "Apple market", market)
    ) + discoveryChapters(learnArabic, uiArabic)
}
