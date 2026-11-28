package ru.mangavoice

enum class Effect(val title: String) {
    EXPLOSION("взрыв"), HIT("удар"), FALL("падение"), SLASH("взмах"),
    THUNDER("гром"), KNOCK("стук"), STEPS("шаги"), WATER("плеск")
}

/**
 * Узнаёт звукоподражания (БУМ, THUD, ドン). Эффект выбирается, только когда вся
 * надпись состоит из таких слов: обычные реплики не превращаются в шум.
 */
object SoundWords {
    private val words: Map<String, Effect> = table(
        Effect.EXPLOSION to "бум бабах бах бдыщ boom kaboom blam",
        Effect.HIT to "бам бац хрясь тресь шмяк bam pow wham smack punch whack",
        Effect.FALL to "бух грох шлеп бряк thud crash thump",
        Effect.SLASH to "вжух вжик чик фьють свиш slash swoosh swish slice whoosh",
        Effect.THUNDER to "громых грохот rumble krakoom",
        Effect.KNOCK to "тук knock",
        Effect.STEPS to "топ цок stomp",
        Effect.WATER to "плюх буль плеск кап splash splish drip"
    )

    private val japanese = listOf(
        Effect.THUNDER to "ゴロゴロ", Effect.KNOCK to "コンコン", Effect.EXPLOSION to "ドカン|ドン|ボン",
        Effect.HIT to "バキ|ドカ|ボコ", Effect.FALL to "ドサ", Effect.SLASH to "ザシュ|ズバ",
        Effect.STEPS to "タタ|ドタ", Effect.WATER to "バシャ|ポチャ"
    ).map { (effect, pattern) -> effect to Regex("(?:$pattern)+") }

    private fun table(vararg groups: Pair<Effect, String>) = groups.flatMap { (effect, list) ->
        list.split(' ').map { normalize(it) to effect }
    }.toMap()

    // «буууум» и «бум» — одно и то же слово
    private fun normalize(word: String) =
        word.lowercase().replace('ё', 'е').replace(Regex("(.)\\1+"), "$1")

    fun detect(text: String, language: Int): Effect? {
        if (language == JAPANESE) {
            val kana = text.filter { it.isLetter() && it !in "ッっー" }
            return japanese.firstOrNull { it.second.matches(kana) }?.first
        }
        val found = text.split(Regex("[^\\p{L}\\-]+"))
            .filter { token -> token.any { it.isLetter() } }
            .flatMap { token ->
                // «ба-бах» — одно слово, «тук-тук» — два
                words[normalize(token.replace("-", ""))]?.let { listOf(it) }
                    ?: token.split('-').filter { it.isNotEmpty() }.map { words[normalize(it)] }
            }
        return if (found.isEmpty() || found.any { it == null }) null else found.first()
    }
}
