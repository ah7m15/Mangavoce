package ru.mangavoice

/** Превращает распознанный текст в то, что синтезатор прочитает по-человечески. */
object SpeechText {
    private val noise = Regex("[^\\p{L}\\p{Nd} .,!?:;%\\-]")
    private val stutter = Regex("(?iu)(?<!\\p{L})(?:(\\p{L})-)+(?=\\1)")
    private val stretched = Regex("(?iu)(\\p{L})\\1{2,}")
    private val spaced = Regex("(?<!\\p{L})(?:\\p{L} ){3,}\\p{L}(?!\\p{L})")
    private val cyrillicWord = Regex("(?iu)[а-яё]{2,}")
    private val vowels = "аеёиоуыэюя"
    // слова без гласных синтезатор читает по буквам
    private val sounds = mapOf(
        "хм" to "хым", "хмм" to "хым", "мм" to "мым", "ммм" to "мым",
        "пф" to "пуф", "пфф" to "пуф", "тс" to "тсы", "тсс" to "тсы"
    )

    fun clean(raw: String): String {
        var text = raw.replace("…", "...").replace(noise, " ")
        // СЛОВА ЗАГЛАВНЫМИ часто читаются как сокращения
        if (text.count { it.isUpperCase() } > text.count { it.isLowerCase() }) text = text.lowercase()
        text = text.replace(spaced) { it.value.replace(" ", "") }
        text = text.replace(stutter, "")
        text = text.replace(cyrillicWord) { match ->
            val word = match.value.lowercase()
            sounds[word]
                ?: if (word.none { it in vowels }) ""
                else match.value.replace(stretched, "$1")
        }
        return text
            .replace(Regex("(?<![\\p{L}\\p{Nd}])-+|-+(?![\\p{L}\\p{Nd}])"), " — ")
            .replace(Regex("\\.{2,}"), "...")
            .replace(Regex("([!?])[!?]+"), "$1")
            .replace(Regex("\\s+"), " ")
            .replace(Regex(" ([.,!?:;])"), "$1")
            .trim(' ', '—', ',', ';', ':')
    }
}
