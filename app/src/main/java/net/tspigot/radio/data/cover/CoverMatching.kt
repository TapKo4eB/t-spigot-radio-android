package net.tspigot.radio.data.cover

import java.text.Normalizer
import java.util.Locale

private val COMBINING_MARKS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
private val PARENTHETICAL_REGEX = Regex("""\s*[(\[][^()\[\]]*[)\]]""")
private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}]+""")

internal fun normalizeForCoverMatch(text: String): String {
    if (text.isBlank()) return ""
    val withoutParens = PARENTHETICAL_REGEX.replace(text, " ").trim()
    val base = withoutParens.ifEmpty { text }
    val decomposed = Normalizer.normalize(base, Normalizer.Form.NFD)
    val withoutDiacritics = COMBINING_MARKS_REGEX.replace(decomposed, "")
    return NON_ALNUM_REGEX
        .replace(withoutDiacritics.lowercase(Locale.ROOT).replace("&", " and "), " ")
        .trim()
}

internal fun textMatchScore(query: String, candidate: String): Double {
    if (query.isEmpty() || candidate.isEmpty()) return 0.0
    if (query == candidate) return 1.0

    val shorterLength = minOf(query.length, candidate.length)
    if (shorterLength >= 3 && (candidate.contains(query) || query.contains(candidate))) {
        return 0.85
    }

    val queryTokens = query.splitToSequence(' ').filter { it.isNotEmpty() }.toSet()
    val candidateTokens = candidate.splitToSequence(' ').filter { it.isNotEmpty() }.toSet()
    if (queryTokens.isEmpty() || candidateTokens.isEmpty()) return 0.0

    val overlap = queryTokens.count { it in candidateTokens }
    if (overlap == 0) return 0.0

    val queryCoverage = overlap.toDouble() / queryTokens.size
    val candidateCoverage = overlap.toDouble() / candidateTokens.size
    return ((queryCoverage * 0.7) + (candidateCoverage * 0.3)) * 0.8
}
