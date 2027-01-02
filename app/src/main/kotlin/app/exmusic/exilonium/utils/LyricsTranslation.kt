package app.exmusic.exilonium.utils

import app.exmusic.providers.translate.Translate
import app.exmusic.providers.translate.models.Language
import app.exmusic.providers.translate.models.languageOf
import app.exmusic.providers.translate.requests.translate
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray

sealed interface LyricsTranslationResult {
    data class Translated(
        val sourceLanguageCode: String,
        val lines: List<String?>
    ) : LyricsTranslationResult

    data class AlreadyInTargetLanguage(
        val sourceLanguageCode: String
    ) : LyricsTranslationResult
}

data class LyricsLanguageDetection(
    val sourceLanguageCode: String,
    val alreadyInTargetLanguage: Boolean
)

private data class ParsedTranslation(
    val text: String,
    val sourceLanguageCode: String,
    val segments: List<String>
)

private const val MAX_TRANSLATION_BATCH_LINES = 8
private const val MAX_TRANSLATION_BATCH_CHARACTERS = 2_400

/** Returns the best supported Google Translate target for the app's effective resource locale. */
fun translationLanguageFor(locale: Locale): Language? {
    val language = locale.language.lowercase(Locale.ROOT)
    return when (language) {
        "zh" -> if (
            locale.script.equals("Hant", ignoreCase = true) ||
            locale.country.uppercase(Locale.ROOT) in setOf("TW", "HK", "MO")
        ) Language.ChineseTraditional else Language.ChineseSimplified
        "in" -> Language.Indonesian
        "jv" -> Language.Javanese
        "fil" -> Language.Filipino
        else -> Language.codeLut[language]?.takeUnless { it == Language.Auto }
    }
}

private fun normalizeLanguageCode(code: String): String {
    val normalized = code.trim().lowercase(Locale.ROOT).replace('_', '-')
    return when (normalized) {
        "zh", "zh-hans", "zh-cn", "zh-sg" -> "zh-cn"
        "zh-hant", "zh-tw", "zh-hk", "zh-mo" -> "zh-tw"
        "in" -> "id"
        "jv" -> "jw"
        "fil" -> "tl"
        "he" -> "iw"
        else -> normalized.substringBefore('-')
    }
}

private fun parseTranslationResponse(raw: String): ParsedTranslation {
    val root = JSONArray(raw)
    val chunks = root.optJSONArray(0)
        ?: throw IllegalStateException("Translation response did not contain translated text")
    val segments = buildList {
        for (index in 0 until chunks.length()) {
            val chunk = chunks.optJSONArray(index) ?: continue
            val segment = chunk.optString(0).takeUnless { it == "null" }.orEmpty()
            if (segment.isNotEmpty()) add(segment)
        }
    }
    val translated = segments.joinToString(separator = "")
    val sourceLanguage = root.optString(2).takeUnless {
        it.isBlank() || it == "null" || it.equals("auto", ignoreCase = true)
    } ?: throw IllegalStateException("Translation service could not detect the lyric language")

    return ParsedTranslation(
        text = translated,
        sourceLanguageCode = normalizeLanguageCode(sourceLanguage),
        segments = segments
    )
}

private fun detectionSample(lines: List<String>): String {
    val sample = lines.asSequence()
        .filter(String::isNotBlank)
        .distinct()
        .take(12)
        .joinToString("\n")
        .take(3_500)
    require(sample.isNotBlank()) { "There are no lyrics to detect" }
    return sample
}

/** Detects the source language from a small lyric sample without enabling translation. */
suspend fun detectLyricsLanguage(
    lines: List<String>,
    target: Language
): LyricsLanguageDetection = withContext(Dispatchers.IO) {
    require(target != Language.Auto) { "A target language is required" }
    val detection = parseTranslationResponse(
        Translate.translate(detectionSample(lines), from = Language.Auto, to = target)
    )
    LyricsLanguageDetection(
        sourceLanguageCode = detection.sourceLanguageCode,
        alreadyInTargetLanguage = detection.sourceLanguageCode == normalizeLanguageCode(target.code)
    )
}

/**
 * Translates distinct lyric lines concurrently while preserving every original line index,
 * which keeps translated rows aligned with synchronized lyrics.
 */
suspend fun translateLyricsLines(
    lines: List<String>,
    target: Language,
    detectedSourceLanguageCode: String? = null
): LyricsTranslationResult = withContext(Dispatchers.IO) {
    require(target != Language.Auto) { "A target language is required" }

    val uniqueLines = lines.filter(String::isNotBlank).distinct()
    require(uniqueLines.isNotEmpty()) { "There are no lyrics to translate" }

    val sourceLanguageCode = detectedSourceLanguageCode?.let(::normalizeLanguageCode)
        ?: detectLyricsLanguage(uniqueLines, target).sourceLanguageCode
    if (sourceLanguageCode == normalizeLanguageCode(target.code)) {
        return@withContext LyricsTranslationResult.AlreadyInTargetLanguage(sourceLanguageCode)
    }

    val sourceLanguage = languageOf(sourceLanguageCode) ?: Language.Auto
    val batches = buildTranslationBatches(uniqueLines)
    val batchSemaphore = Semaphore(permits = 2)
    val translatedByLine = coroutineScope {
        batches.map { batch ->
            async(Dispatchers.IO) {
                batchSemaphore.withPermit {
                    translateBatch(batch, sourceLanguage, target)
                }
            }
        }.awaitAll().flatMap { it.entries }.associate { it.key to it.value }
    }

    if (translatedByLine.values.none { !it.isNullOrBlank() }) {
        throw IllegalStateException("The translation service did not return any translated lines")
    }

    LyricsTranslationResult.Translated(
        sourceLanguageCode = sourceLanguageCode,
        lines = lines.map { line -> translatedByLine[line] }
    )
}

private fun buildTranslationBatches(lines: List<String>): List<List<String>> = buildList {
    var batch = mutableListOf<String>()
    var batchCharacters = 0

    lines.forEach { line ->
        val addedCharacters = line.length + if (batch.isEmpty()) 0 else 1
        val batchIsFull = batch.size >= MAX_TRANSLATION_BATCH_LINES ||
            batchCharacters + addedCharacters > MAX_TRANSLATION_BATCH_CHARACTERS
        if (batch.isNotEmpty() && batchIsFull) {
            add(batch)
            batch = mutableListOf()
            batchCharacters = 0
        }

        batch += line
        batchCharacters += line.length + if (batch.size > 1) 1 else 0
    }

    if (batch.isNotEmpty()) add(batch)
}

private suspend fun translateBatch(
    batch: List<String>,
    source: Language,
    target: Language
): Map<String, String?> = try {
    translateBatchTogether(batch, source, target)
} catch (exception: CancellationException) {
    throw exception
} catch (_: Exception) {
    batch.associateWith { null }
}

private suspend fun translateBatchTogether(
    batch: List<String>,
    source: Language,
    target: Language
): Map<String, String?> {
    val parsed = parseTranslationResponse(
        Translate.translate(
            text = batch.joinToString("\n"),
            from = source,
            to = target
        )
    )
    val translatedLines = parsed.segments.takeIf { it.size == batch.size }
        ?: parsed.text.replace("\r\n", "\n").split('\n')

    return if (translatedLines.size == batch.size) {
        batch.zip(translatedLines).associate { (original, translated) ->
            original to translated.takeUsefulTranslation(original)
        }
    } else {
        // Some responses collapse line breaks. Translate only this small batch line-by-line
        // so each result remains attached to its original synchronized lyric row.
        translateBatchIndividually(batch, source, target)
    }
}

private suspend fun translateBatchIndividually(
    batch: List<String>,
    source: Language,
    target: Language
): Map<String, String?> = coroutineScope {
    val semaphore = Semaphore(permits = 2)
    batch.map { original ->
        async(Dispatchers.IO) {
            semaphore.withPermit {
                translateSingleLine(original, source, target)
            }
        }
    }.awaitAll().toMap()
}

private suspend fun translateSingleLine(
    original: String,
    source: Language,
    target: Language
): Pair<String, String?> = try {
    val translated = parseTranslationResponse(
        Translate.translate(text = original, from = source, to = target)
    ).text
    original to translated.takeUsefulTranslation(original)
} catch (exception: CancellationException) {
    throw exception
} catch (_: Exception) {
    original to null
}

private fun String.takeUsefulTranslation(original: String): String? = trim().takeIf {
    it.isNotBlank() && !it.equals(original.trim(), ignoreCase = true)
}
