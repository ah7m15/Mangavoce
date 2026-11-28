package ru.mangavoice

enum class Gender { MALE, FEMALE }

/**
 * Угадывает пол говорящего по словам самой реплики (по оригиналу, не по переводу).
 * Если явных признаков нет, возвращает null.
 */
object SpeakerGuess {
    private val femaleWords = setOf("готова", "рада", "должна", "уверена", "согласна", "сама", "одна")
    private val maleWords = setOf("готов", "рад", "должен", "уверен", "согласен", "сам", "один")
    private val femaleJapanese = listOf("あたし", "アタシ", "かしら", "だわ", "わよ", "のよ")
    private val maleJapanese = listOf("俺", "オレ", "おれ", "僕", "ボク", "ぼく", "だぜ")
    private val femaleEnglish =
        Regex("\\bi(?: am|'m|’m) (?:a |an |your )?(girl|woman|mother|mom|sister|daughter|wife)\\b")
    private val maleEnglish =
        Regex("\\bi(?: am|'m|’m) (?:a |an |your )?(boy|man|father|dad|brother|son|husband)\\b")

    fun guess(text: String, language: Int): Gender? = when (language) {
        JAPANESE -> pick(femaleJapanese.any { it in text }, maleJapanese.any { it in text })
        ENGLISH -> text.lowercase().let {
            pick(femaleEnglish.containsMatchIn(it), maleEnglish.containsMatchIn(it))
        }
        else -> russian(text.lowercase())
    }

    /** Ищет «я пошла / я пошёл» в пределах одной части предложения. */
    private fun russian(text: String): Gender? {
        var female = false
        var male = false
        for (part in text.split(Regex("[.!?,;:…—]+"))) {
            val words = part.split(Regex("[^а-яё]+")).filter { it.isNotEmpty() }
            val me = words.indexOf("я")
            if (me < 0) continue
            // три слова после «я»; первое подходящее решает
            for (word in words.drop(me + 1).take(3)) {
                if (word in femaleWords || word.endsWith("ла") || word.endsWith("лась")) {
                    female = true
                    break
                }
                if (word in maleWords || word.endsWith("л") || word.endsWith("лся") ||
                    word.endsWith("шел") || word.endsWith("шёл")
                ) {
                    male = true
                    break
                }
            }
        }
        return pick(female, male)
    }

    private fun pick(female: Boolean, male: Boolean): Gender? = when {
        female && !male -> Gender.FEMALE
        male && !female -> Gender.MALE
        else -> null
    }
}
