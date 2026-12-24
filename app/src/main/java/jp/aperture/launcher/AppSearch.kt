package jp.aperture.launcher

import android.util.LruCache
import com.atilika.kuromoji.ipadic.Tokenizer
import java.text.Normalizer
import java.util.Locale

private val japanese = Regex("[\\p{IsHan}\\p{IsHiragana}\\p{IsKatakana}]")
private val latinQuery = Regex("[a-z0-9'\\- ]+")
private val combiningLatinAccents = Regex("(?<=[a-z])\\p{M}+")
private val longVowels = Regex("aa|ii|uu|ee|oo|ou")
private val ignoredInRomanInput = Regex("[ '\\-]")

internal fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKC)
    .lowercase(Locale.ROOT)

private fun latinKey(value: String): String = Normalizer.normalize(
    Normalizer.normalize(value, Normalizer.Form.NFKD).lowercase(Locale.ROOT).replace(combiningLatinAccents, ""),
    Normalizer.Form.NFC,
)

private fun katakana(value: String): String = normalize(value).map {
    if (it in 'ぁ'..'ゖ') it + 0x60 else it
}.joinToString("")

internal class AppSearchKey(
    val label: String,
    private val reading: String?,
    private val spellings: Set<String>,
    val section: Char,
) {
    fun matches(query: AppQuery): Boolean =
        query.native in label || query.katakana in (reading ?: label) ||
            (query.roman != null && spellings.any { query.roman in it })
}

internal class AppQuery(text: String) {
    val native = latinKey(text.trim())
    val katakana = katakana(native)
    val roman = native.takeIf { latinQuery.matches(it) }?.let(::compactRoman)
        ?.takeIf(String::isNotEmpty)
}

internal object AppSearchLabels {
    private val tokenizer by lazy {
        runCatching { Tokenizer() }
            .onFailure { android.util.Log.w("ApertureSearch", "Japanese dictionary unavailable", it) }
            .getOrNull()
    }
    private val cache = LruCache<String, AppSearchKey>(768)

    fun key(label: String): AppSearchKey {
        cache.get(label)?.let { return it }
        val normalized = normalize(label)
        val reading = if (japanese.containsMatchIn(normalized)) {
            val split = tokenizer?.tokenize(normalized)?.joinToString("") {
                it.reading?.takeIf { reading -> reading != "*" && reading.isNotEmpty() } ?: it.surface
            }
            katakana(split ?: normalized)
        } else null
        val hep = reading?.let { romanize(it, false) }
        val kun = reading?.let { romanize(it, true) }
        val spellings = listOfNotNull(hep, kun).flatMap { listOf(it, compactRoman(it)) }.toSet()
        val native = latinKey(normalized)
        val section = sequenceOf(native.firstOrNull(), hep?.firstOrNull())
            .filterNotNull().map(Char::uppercaseChar).firstOrNull { it in 'A'..'Z' } ?: '#'
        return AppSearchKey(native, reading, spellings, section).also { cache.put(label, it) }
    }
}

private fun compactRoman(value: String): String =
    value.replace(ignoredInRomanInput, "").replace(longVowels) { it.value.take(1) }

private val kana = buildMap<String, String> {
    fun row(chars: String, sounds: String) {
        chars.toList().zip(sounds.split(' ')).forEach { (c, sound) -> put(c.toString(), sound) }
    }
    row("アイウエオ", "a i u e o")
    row("カキクケコガギグゲゴ", "ka ki ku ke ko ga gi gu ge go")
    row("サシスセソザジズゼゾ", "sa shi su se so za ji zu ze zo")
    row("タチツテトダヂヅデド", "ta chi tsu te to da ji zu de do")
    row("ナニヌネノ", "na ni nu ne no")
    row("ハヒフヘホバビブベボパピプペポ", "ha hi fu he ho ba bi bu be bo pa pi pu pe po")
    row("マミムメモヤユヨラリルレロワヰヱヲンヴ", "ma mi mu me mo ya yu yo ra ri ru re ro wa wi we o n vu")
    row("ァィゥェォャュョヮヵヶ", "a i u e o ya yu yo wa ka ke")
    for ((base, stem) in mapOf('キ' to "ky", 'ギ' to "gy", 'シ' to "sh", 'ジ' to "j",
        'チ' to "ch", 'ヂ' to "j", 'ニ' to "ny", 'ヒ' to "hy", 'ビ' to "by",
        'ピ' to "py", 'ミ' to "my", 'リ' to "ry")) {
        for ((suffix, vowel) in listOf('ャ' to "a", 'ュ' to "u", 'ョ' to "o", 'ェ' to "e")) {
            put("$base$suffix", stem + vowel)
        }
    }
    putAll(mapOf("イェ" to "ye", "ウィ" to "wi", "ウェ" to "we", "ウォ" to "wo",
        "ヴァ" to "va", "ヴィ" to "vi", "ヴェ" to "ve", "ヴォ" to "vo", "ヴュ" to "vyu",
        "ファ" to "fa", "フィ" to "fi", "フェ" to "fe", "フォ" to "fo", "フュ" to "fyu",
        "ティ" to "ti", "ディ" to "di", "トゥ" to "tu", "ドゥ" to "du",
        "ツァ" to "tsa", "ツィ" to "tsi", "ツェ" to "tse", "ツォ" to "tso"))
}

private val kunrei = mapOf("shi" to "si", "chi" to "ti", "tsu" to "tu", "fu" to "hu", "ji" to "zi",
    "sha" to "sya", "shu" to "syu", "sho" to "syo", "cha" to "tya", "chu" to "tyu",
    "cho" to "tyo", "ja" to "zya", "ju" to "zyu", "jo" to "zyo")

private fun romanize(reading: String, alternative: Boolean): String = buildString {
    var position = 0
    var doubleNext = false
    while (position < reading.length) {
        val char = reading[position]
        val pair = reading.substring(position, minOf(position + 2, reading.length))
        val sound = kana[pair]
        when {
            char == 'ッ' -> doubleNext = true
            char == 'ー' -> lastOrNull()?.takeIf { it in "aiueo" }?.let { append(it) }
            else -> {
                val base = sound ?: kana[char.toString()] ?: char.toString()
                val syllable = if (alternative) kunrei[base] ?: base else base
                if (doubleNext && syllable.first() in "bcdfghjklmnpqrstvwxyz") {
                    append(if (syllable.startsWith("ch")) 't' else syllable.first())
                }
                append(syllable)
                doubleNext = false
            }
        }
        position += if (sound != null) 2 else 1
    }
}
