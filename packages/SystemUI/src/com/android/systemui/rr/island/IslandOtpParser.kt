/*
 * SPDX-FileCopyrightText: The Resurrected Remix Project
 * SPDX-License-Identifier: Apache-2.0
 */
package com.android.systemui.rr.island

import java.util.Locale

/**
 * Extracts one-time passcodes / verification codes (OTPs) from notification text.
 *
 * Covers numeric codes (4–8 digits), grouped/hyphenated codes (`123-456`, `123 456`),
 * prefixed codes (`G-849201`), WebOTP lines (`@domain #123456`), and alphanumeric 2FA
 * codes (`A7B9K2`, `X4K-9M2`, `9F2A-4C8B`) while filtering out prices, dates, times,
 * phone numbers, card/account last-4 digits, expiry durations, and SMS Retriever hashes.
 */
object IslandOtpParser {

    const val MAX_CODES = 4

    /** Single extracted OTP candidate: [code] is the clean copyable string, [raw] its text span. */
    data class Match(val code: String, val raw: String, val start: Int, val end: Int)

    // Strip SMS Retriever 11-character base64 app-signature hashes on trailing lines
    // (e.g. "<#> Your code is 482910\nFA+9qCX9VSu").
    private val SMS_RETRIEVER_PREFIX = Regex("""^\s*<#>\s*""")
    private val SMS_RETRIEVER_HASH_LINE = Regex("""(?m)(?:\r?\n)[A-Za-z0-9+/=_-]{11}\s*$""")

    // WebOTP standard last line: "@example.com #123456"
    private val WEB_OTP = Regex("""@[A-Za-z0-9.-]+\s+#([A-Za-z0-9-]{4,10})\b""")

    // Prefixed Google/service SMS codes like "G-849201", "FB-12345", "WA-123456"
    private val PREFIXED_OTP = Regex("""(?<![A-Za-z0-9])([A-Za-z]{1,3})-(\d{4,8})(?![A-Za-z0-9])""")

    // Direct "label: code" or "label is code" patterns (high confidence)
    private val LABELED_NUMERIC = Regex(
        """(?i)(?:otp|one[- ]?time(?: pass)?(?:code|word|pin)?|pass\s*code|verification\s*code|verify\s*code|security\s*code|login\s*code|sign[- ]?in\s*code|auth(?:entication)?\s*code|confirmation\s*code|access\s*code|reset\s*code|2fa\s*code|mfa\s*code|pin\s*code|c[oó]digo(?:\s+de\s+(?:verificaci[oó]n|seguridad|acceso|inicio))?|clave(?:\s+de\s+seguridad)?|codice(?:\s+di\s+verifica)?|code\s+de\s+v[eé]rification|best[aä]tigungscode|sicherheitscode|인증번호|验证码|驗證碼|認証コード|код(?:\s+подтверждения)?|code|pin)\s*(?:(?:is|es|est|ist|lautet|é|は|是)\s*)?[:=\-—#]?\s*["'«\[\(]?\s*(\d{3}[-\s]\d{3}|\d{4}[-\s]\d{4}|\d{4,8})\b"""
    )

    // Code-first patterns like "482910 is your verification code"
    private val CODE_FIRST_NUMERIC = Regex(
        """(?i)\b(\d{3}[-\s]\d{3}|\d{4}[-\s]\d{4}|\d{4,8})\s+(?:is|es|est|ist)\s+(?:your|the|tu|su|votre|dein|ihr)?\s*(?:\w+\s+){0,3}(?:otp|code|passcode|pin|c[oó]digo|clave|codice|token)\b"""
    )

    // Alphanumeric 2FA / backup codes (must contain both at least one letter and one digit)
    private val LABELED_ALPHANUM = Regex(
        """(?i)(?:otp|code|pass\s*code|token|2fa|mfa|c[oó]digo|clave)\s*(?:(?:is|es|est|ist|lautet)\s*)?[:=\-—#]?\s*["'«\[\(]?\s*([A-Z0-9]{3,4}-[A-Z0-9]{3,4}|[A-Z0-9]{5,10})\b"""
    )

    // Generic numeric candidates (4–8 digits, or 3+3 / 4+4 grouped) when message has OTP cue words
    private val GENERIC_NUMERIC = Regex(
        """(?<![A-Za-z0-9@#$€£¥₹./:+-])(\d{3}[-\s]\d{3}|\d{4}[-\s]\d{4}|\d{4,8})(?![A-Za-z0-9/:+-]|\.\d)"""
    )

    // Generic alphanumeric uppercase codes (e.g., "A7B9K2", "X4K-9M2") in strong OTP context
    private val GENERIC_ALPHANUM = Regex(
        """(?<![A-Za-z0-9@#./:+-])([A-Z0-9]{3,4}-[A-Z0-9]{3,4}|[A-Z0-9]{5,8})(?![A-Za-z0-9/:+-]|\.\d)"""
    )

    // Cue words indicating the message is about verification / authentication / OTP
    private val OTP_CONTEXT = Regex(
        """(?i)<#>|\b(?:otp|one[- ]?time|verif(?:y|ication)|pass\s*code|security\s*code|login\s*code|sign[- ]?in|log[- ]?in|auth(?:enticat\w*)?|2fa|mfa|two[- ]?factor|multi[- ]?factor|confirm(?:ation)?\s*code|access\s*code|reset\s*code|activation\s*code|recovery\s*code|backup\s*code|temporary\s*code|do\s+not\s+share|don'?t\s+share|never\s+share|expires?\s+in|valid\s+for|c[oó]digo|verificaci[oó]n|clave\s+de\s+seguridad|best[aä]tigungscode|sicherheitscode|codice|c[oó]digo\s+de\s+verifica[cç][aã]o)\b|인증번호|验证码|驗證碼|認証コード|код\s+подтверждения"""
    )

    // Preceding context that marks a number as NOT an OTP (card last-4, order/ref, money, phone)
    private val FALSE_POSITIVE_BEFORE = Regex(
        """(?i)(?:ending(?:\s+in)?|last\s+4(?:\s+digits)?|card(?:\s+no\.?|\s+#|\s+ending)?|acct\.?|account(?:\s+no\.?|\s+#|\s+ending)?|order(?:\s+no\.?|\s+#)?|ref(?:erence)?(?:\s+no\.?|\s+#)?|case(?:\s+#)?|ticket(?:\s+#)?|invoice(?:\s+#)?|tracking(?:\s+#)?|call|dial|tel|phone|ext\.?|zip|usd|eur|gbp|cad|aud|inr|mxn|\$|€|£|¥|₹|xxxx|\*{2,})\s*[:#-]?\s*$"""
    )

    // Following context that marks a number as NOT an OTP (durations, currency, dates, units)
    private val FALSE_POSITIVE_AFTER = Regex(
        """(?i)^\s*(?:min(?:ute)?s?|sec(?:ond)?s?|hr?s?|hours?|days?|weeks?|months?|years?|am|pm|usd|eur|gbp|cad|aud|inr|mxn|%|gb|mb|kb|tb|px|dp|km|mi|lbs?|oz|°|st|nd|rd|th)\b"""
    )

    // Common phone number pattern (avoid extracting segments of a phone number)
    private val PHONE_CONTEXT = Regex("""(?:\+?\d{1,3}[\s.-]?)?\(?\d{3}\)?[\s.-]\d{3}[\s.-]\d{4}""")

    // URL / email spans to exclude from candidate extraction
    private val URL_OR_EMAIL = Regex("""(?i)(?:https?://\S+|www\.\S+|\S+@\S+\.\S+)""")

    /**
     * Extracts up to [MAX_CODES] unique OTP codes from one or more ordered text sources
     * (pass the newest / highest-priority text first).
     */
    @JvmStatic
    fun extract(vararg texts: CharSequence?): List<String> {
        val result = LinkedHashSet<String>()
        for (source in texts) {
            if (source.isNullOrBlank()) continue
            for (m in findMatches(source)) {
                result.add(m.code)
                if (result.size >= MAX_CODES) return result.toList()
            }
        }
        return result.toList()
    }

    /**
     * Extracts OTP codes from a conversation's title, preview text, and recent messages
     * (newest non-user messages first so [0] is always the freshest code).
     */
    @JvmStatic
    fun extractFromMessage(
        title: CharSequence?,
        text: CharSequence?,
        messages: List<IslandMessage>,
    ): List<String> {
        val sources = ArrayList<CharSequence>(messages.size + 2)
        // Check incoming messages newest first so the latest code always leads.
        for (i in messages.lastIndex downTo 0) {
            val m = messages[i]
            if (!m.fromUser && m.text.isNotBlank()) sources.add(m.text)
        }
        if (!text.isNullOrBlank()) sources.add(text)
        if (!title.isNullOrBlank()) sources.add(title)
        val combined = extract(*sources.toTypedArray())
        if (combined.isNotEmpty()) return combined
        // Sometimes the OTP keyword is in the title ("Verification Code") and the bare
        // digits are in the body ("482910"): evaluate title + body together as a fallback.
        if (!title.isNullOrBlank() && !text.isNullOrBlank()) {
            return extract("$title: $text")
        }
        return emptyList()
    }

    /**
     * Finds all OTP [Match] spans within a single [text], ordered by confidence then position.
     * Positions refer to indices in [text] so callers can highlight the matched code inline.
     */
    @JvmStatic
    fun findMatches(text: CharSequence): List<Match> {
        val raw = text.toString()
        if (raw.length < 4) return emptyList()

        // Mask SMS Retriever trailing hash line while preserving indices.
        val cleaned = maskSmsRetrieverHash(raw)
        val excluded = buildExcludedRanges(cleaned)

        data class Scored(val match: Match, val score: Int)
        val found = ArrayList<Scored>()

        fun addCandidate(rawToken: String, cleanCode: String, start: Int, end: Int, score: Int) {
            if (cleanCode.length !in 4..10) return
            if (isInRanges(start, end, excluded)) return
            if (isFalsePositive(cleaned, start, end, cleanCode)) return
            found.add(Scored(Match(cleanCode, rawToken, start, end), score))
        }

        // 1. WebOTP (@domain #123456)
        for (m in WEB_OTP.findAll(cleaned)) {
            val g = m.groups[1] ?: continue
            val norm = normalize(g.value)
            if (isValidOtpToken(norm, allowAlphanum = true)) {
                addCandidate(g.value, norm, g.range.first, g.range.last + 1, 100)
            }
        }

        // 2. Prefixed service codes (G-849201, FB-12345) — copy the digits part
        for (m in PREFIXED_OTP.findAll(cleaned)) {
            val prefix = m.groups[1]?.value ?: continue
            val digits = m.groups[2] ?: continue
            // Avoid matching things like "ID-2026" without OTP context unless single-letter G-/X- or OTP context present
            if (prefix.length == 1 || OTP_CONTEXT.containsMatchIn(cleaned)) {
                addCandidate(m.value, digits.value, m.range.first, m.range.last + 1, 95)
            }
        }

        // 3. Explicitly labeled numeric OTPs ("verification code is 482910", "OTP: 123-456")
        for (m in LABELED_NUMERIC.findAll(cleaned)) {
            val g = m.groups[1] ?: continue
            val norm = normalize(g.value)
            if (norm.length in 4..8 && norm.all(Char::isDigit)) {
                addCandidate(g.value, norm, g.range.first, g.range.last + 1, 92)
            }
        }

        // 4. Code-first numeric OTPs ("482910 is your verification code")
        for (m in CODE_FIRST_NUMERIC.findAll(cleaned)) {
            val g = m.groups[1] ?: continue
            val norm = normalize(g.value)
            if (norm.length in 4..8 && norm.all(Char::isDigit)) {
                addCandidate(g.value, norm, g.range.first, g.range.last + 1, 90)
            }
        }

        // 5. Explicitly labeled alphanumeric 2FA codes ("code: A7B9K2", "OTP: X4K-9M2")
        for (m in LABELED_ALPHANUM.findAll(cleaned)) {
            val g = m.groups[1] ?: continue
            val norm = normalize(g.value)
            if (isMixedAlphanum(norm)) {
                addCandidate(g.value, norm, g.range.first, g.range.last + 1, 88)
            }
        }

        // 6. Context-gated generic numeric & alphanumeric codes
        if (OTP_CONTEXT.containsMatchIn(cleaned)) {
            for (m in GENERIC_NUMERIC.findAll(cleaned)) {
                val g = m.groups[1] ?: continue
                val norm = normalize(g.value)
                if (norm.length !in 4..8 || !norm.all(Char::isDigit)) continue
                // Reject bare years like 2024–2035 unless explicitly labeled (already matched above)
                if (norm.length == 4 && norm.toIntOrNull() in 1900..2099) continue
                val score = when (norm.length) {
                    6 -> 75
                    5, 7, 8 -> 70
                    else -> 64
                }
                addCandidate(g.value, norm, g.range.first, g.range.last + 1, score)
            }
            for (m in GENERIC_ALPHANUM.findAll(cleaned)) {
                val g = m.groups[1] ?: continue
                val token = g.value
                // Require strictly uppercase letters + digits for generic alphanumeric codes
                if (token != token.uppercase(Locale.ROOT)) continue
                val norm = normalize(token)
                if (isMixedAlphanum(norm) && norm.length in 5..8) {
                    addCandidate(token, norm, g.range.first, g.range.last + 1, 62)
                }
            }
        }

        if (found.isEmpty()) return emptyList()

        // Deduplicate by normalized code, keeping the highest-scoring occurrence.
        val bestByCode = LinkedHashMap<String, Scored>()
        for (item in found.sortedByDescending { it.score }) {
            bestByCode.putIfAbsent(item.match.code, item)
        }
        return bestByCode.values
            .take(MAX_CODES)
            .map { it.match }
    }

    /** Formats a 6- or 8-digit purely numeric code as "482 910" / "4829 1024" for display only. */
    @JvmStatic
    fun formatForDisplay(code: String): String = when {
        code.length == 6 && code.all(Char::isDigit) -> "${code.substring(0, 3)} ${code.substring(3)}"
        code.length == 8 && code.all(Char::isDigit) -> "${code.substring(0, 4)} ${code.substring(4)}"
        else -> code
    }

    private fun normalize(token: String): String =
        token.filter { it.isLetterOrDigit() }

    private fun isMixedAlphanum(s: String): Boolean =
        s.length in 5..10 && s.any(Char::isDigit) && s.any(Char::isLetter)

    private fun isValidOtpToken(s: String, allowAlphanum: Boolean): Boolean = when {
        s.length in 4..8 && s.all(Char::isDigit) -> true
        allowAlphanum && isMixedAlphanum(s) -> true
        else -> false
    }

    private fun maskSmsRetrieverHash(text: String): String {
        var out = text
        if (SMS_RETRIEVER_PREFIX.containsMatchIn(out)) {
            out = SMS_RETRIEVER_HASH_LINE.replace(out) { m -> " ".repeat(m.value.length) }
        }
        return out
    }

    private fun buildExcludedRanges(text: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        for (m in URL_OR_EMAIL.findAll(text)) ranges.add(m.range)
        for (m in PHONE_CONTEXT.findAll(text)) ranges.add(m.range)
        return ranges
    }

    private fun isInRanges(start: Int, end: Int, ranges: List<IntRange>): Boolean {
        for (r in ranges) {
            if (start >= r.first && end - 1 <= r.last) return true
        }
        return false
    }

    private fun isFalsePositive(text: String, start: Int, end: Int, code: String): Boolean {
        val before = text.substring((start - 28).coerceAtLeast(0), start)
        if (FALSE_POSITIVE_BEFORE.containsMatchIn(before)) return true
        val after = text.substring(end, (end + 16).coerceAtMost(text.length))
        if (FALSE_POSITIVE_AFTER.containsMatchIn(after)) return true
        // Reject decimal prices like 49.99 or 1234.56
        if (start > 0 && text[start - 1] == '.') return true
        if (end < text.length && text[end] == '.' && end + 1 < text.length && text[end + 1].isDigit()) {
            return true
        }
        // Reject times like 10:30 or 12:45:00
        if (start > 0 && text[start - 1] == ':') {
            if (start >= 2 && text[start - 2].isDigit()) return true
        }
        if (end < text.length && text[end] == ':' && end + 1 < text.length && text[end + 1].isDigit()) {
            return true
        }
        // Reject all-identical 4-digit placeholders like 0000 unless explicitly labeled (handled by score, still guard 0000)
        if (code == "0000") return true
        return false
    }
}
