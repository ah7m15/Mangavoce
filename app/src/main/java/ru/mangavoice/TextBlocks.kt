package ru.mangavoice

/** Распознанная строка или собранный из строк блок (реплика). */
data class TextBox(val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Tesseract в режиме «разрозненный текст» лучше всего находит обычные шрифты,
 * но отдаёт отдельные строки. Здесь строки одного облачка собираются вместе.
 */
object TextBlocks {
    fun merge(lines: List<TextBox>): List<TextBox> {
        val blocks = mutableListOf<MutableList<TextBox>>()
        for (line in lines.sortedBy { it.top }) {
            val block = blocks.firstOrNull { follows(it.last(), line) }
            if (block != null) block += line else blocks += mutableListOf(line)
        }
        return blocks.map { block ->
            TextBox(
                block.joinToString("\n") { it.text.trim() },
                block.minOf { it.left }, block.minOf { it.top },
                block.maxOf { it.right }, block.maxOf { it.bottom }
            )
        }.filter { readable(it.text) }
    }

    private fun follows(upper: TextBox, lower: TextBox): Boolean {
        val a = upper.bottom - upper.top
        val b = lower.bottom - lower.top
        val height = maxOf(a, b)
        val gap = lower.top - upper.bottom
        val overlap = minOf(upper.right, lower.right) - maxOf(upper.left, lower.left)
        val narrow = minOf(upper.right - upper.left, lower.right - lower.left)
        return gap >= -height / 2 && gap <= height && overlap > narrow * 0.4 &&
            minOf(a, b) * 2 >= height
    }

    /** Мусор из рисунка обычно не содержит ни одного слова с гласной. */
    private fun readable(text: String): Boolean =
        Regex("[а-яёА-ЯЁ]{2,}").findAll(text)
            .any { word -> word.value.lowercase().any { it in "аеёиоуыэюя" } }
}
