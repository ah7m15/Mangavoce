package ru.mangavoice

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File
import java.net.URL

data class Line(
    val text: String,
    val box: Rect,
    val gender: Gender? = null,
    val effect: Effect? = null // надпись-звук: вместо чтения играет эффект
)

const val RUSSIAN = 0
const val ENGLISH = 1
const val JAPANESE = 2

/**
 * Распознавание и перевод. Все методы блокирующие: вызывать из фонового потока.
 * ML Kit не читает кириллицу, поэтому для русского используется Tesseract.
 */
class TextReader(private val context: Context, private val language: Int) : AutoCloseable {
    private var recognizer: TextRecognizer? = null
    private var translator: Translator? = null
    private var tess: TessBaseAPI? = null

    fun prepare() {
        if (language == RUSSIAN) {
            val folder = File(context.filesDir, "tessdata").apply { mkdirs() }
            val model = File(folder, "rus.traineddata")
            if (!model.exists()) {
                val temp = File(folder, "rus.part")
                URL("https://github.com/tesseract-ocr/tessdata_fast/raw/main/rus.traineddata")
                    .openStream().use { input -> temp.outputStream().use { input.copyTo(it) } }
                check(temp.renameTo(model)) { "Не удалось сохранить модель" }
            }
            tess = TessBaseAPI().also {
                check(it.init(context.filesDir.absolutePath, "rus")) { "Ошибка запуска Tesseract" }
                // облачка разбросаны по странице: режим по умолчанию находит вдвое меньше слов
                it.setPageSegMode(TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT)
            }
            return
        }
        recognizer = if (language == JAPANESE) {
            TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
        } else {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        }
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(
                if (language == JAPANESE) TranslateLanguage.JAPANESE else TranslateLanguage.ENGLISH
            )
            .setTargetLanguage(TranslateLanguage.RUSSIAN)
            .build()
        translator = Translation.getClient(options).also {
            Tasks.await(it.downloadModelIfNeeded(DownloadConditions.Builder().build()))
        }
    }

    fun read(page: Bitmap): List<Line> {
        val found = if (language == RUSSIAN) readRussian(page) else {
            val result = Tasks.await(recognizer!!.process(InputImage.fromBitmap(page, 0)))
            result.textBlocks.mapNotNull { block ->
                val box = block.boundingBox ?: return@mapNotNull null
                Line(block.text, box)
            }
        }
        return order(found, page.height).mapNotNull { line ->
            val clean = clean(line.text)
            if (clean.count { it.isLetter() } < 2) return@mapNotNull null
            SoundWords.detect(clean, language)?.let {
                return@mapNotNull Line(it.title, line.box, effect = it)
            }
            val russian = translator?.let { Tasks.await(it.translate(clean)) } ?: clean
            // пол определяем по оригиналу: перевод его часто искажает
            Line(russian, line.box, SpeakerGuess.guess(clean, language))
        }
    }

    private fun readRussian(page: Bitmap): List<Line> {
        val api = tess!!
        api.setImage(page)
        api.getUTF8Text() // запускает распознавание
        val found = mutableListOf<TextBox>()
        val level = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
        val iterator = api.resultIterator ?: return emptyList()
        iterator.begin()
        do {
            val text = iterator.getUTF8Text(level)
            // отсекаем мусор, распознанный из рисунка
            // крупные звуки распознаются хуже, для них порог ниже
            val confidence = iterator.confidence(level)
            if (text != null && (confidence > 55 ||
                    confidence > 35 && SoundWords.detect(text, RUSSIAN) != null)
            ) {
                val box = iterator.getBoundingRect(level)
                found += TextBox(text, box.left, box.top, box.right, box.bottom)
            }
        } while (iterator.next(level))
        iterator.delete()
        return TextBlocks.merge(found).map { Line(it.text, Rect(it.left, it.top, it.right, it.bottom)) }
    }

    private fun clean(raw: String): String {
        if (language == JAPANESE) return raw.replace("\n", "")
        val joined = raw.replace("-\n", "").replace('\n', ' ').trim()
        // Манга обычно набрана ЗАГЛАВНЫМИ: синтезатор и переводчик читают такое хуже
        return joined.lowercase().replaceFirstChar { it.uppercase() }
    }

    /** Порядок чтения: сверху вниз; в японской манге внутри ряда справа налево. */
    private fun order(lines: List<Line>, height: Int): List<Line> {
        val rowHeight = maxOf(height / 8, 1)
        val rows = mutableListOf<MutableList<Line>>()
        for (line in lines.sortedBy { it.box.top }) {
            val row = rows.lastOrNull()
            if (row != null && line.box.top - row.first().box.top < rowHeight) row += line
            else rows += mutableListOf(line)
        }
        return rows.flatMap { row ->
            if (language == JAPANESE) row.sortedByDescending { it.box.centerX() }
            else row.sortedBy { it.box.centerX() }
        }
    }

    override fun close() {
        recognizer?.close()
        translator?.close()
        tess?.recycle()
    }
}
