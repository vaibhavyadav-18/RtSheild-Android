package com.example.scamdetector.detection.hybrid

/**
 * Context-based scam detection analyzer.
 *
 * Detects scam patterns through:
 * - Urgency language
 * - Threat/intimidation language
 * - Financial intent
 * - Personal information requests
 * - Impersonation patterns
 *
 * Returns a score [0.0-1.0] and a set of triggered context flags.
 */
class ContextAnalyzer {

    data class ContextResult(
        val score: Float,
        val flags: Set<ContextFlag>
    )

    enum class ContextFlag {
        URGENCY,
        THREAT,
        FINANCIAL_INTENT,
        PERSONAL_INFO_REQUEST,
        IMPERSONATION
    }

    companion object {
        private val URGENCY_PATTERNS = listOf(
            "right now", "immediately", "hurry", "don't hang up", "do not hang up",
            "within 24 hours", "expire today", "last chance", "limited time",
            "as soon as possible", "urgent", "emergency", "quickly",
            "deadline", "before it's too late", "time is running out",
            "act now", "respond immediately", "abhi", "jaldi"
        )

        private val THREAT_PATTERNS = listOf(
            "arrest", "jail", "prison", "lawsuit", "legal action",
            "cancel your account", "suspend your", "block your",
            "penalt", "fine of", "prosecution", "court order",
            "law enforcement", "police will come", "fir", "case filed",
            "complaint registered", "action will be taken"
        )

        private val FINANCIAL_INTENT_PATTERNS = listOf(
            "send money", "wire transfer", "pay the fine", "share otp",
            "share your otp", "give me the code", "read the code",
            "transfer funds", "pay now", "rupees", "dollars",
            "payment required", "fees", "charges", "processing fee",
            "registration fee", "security deposit", "advance payment",
            "send to this account", "upi transfer"
        )

        private val PERSONAL_INFO_PATTERNS = listOf(
            "social security", "aadhaar number", "pan number",
            "date of birth", "mother's maiden", "your address",
            "account number", "routing number", "password",
            "login credential", "username", "your full name",
            "father's name", "bank details", "card details"
        )

        private val IMPERSONATION_PATTERNS = listOf(
            "this is your bank", "calling from bank", "from sbi",
            "from icici", "from hdfc", "from rbi", "reserve bank",
            "microsoft calling", "apple support", "google support",
            "we are from", "this is officer", "department calling",
            "customer care", "executive speaking", "calling from government",
            "telecom authority", "trai", "calling from police"
        )

        /** Weight per flag type. */
        private val FLAG_WEIGHTS = mapOf(
            ContextFlag.URGENCY to 0.15f,
            ContextFlag.THREAT to 0.25f,
            ContextFlag.FINANCIAL_INTENT to 0.30f,
            ContextFlag.PERSONAL_INFO_REQUEST to 0.20f,
            ContextFlag.IMPERSONATION to 0.25f
        )
    }

    /**
     * Analyze text for contextual scam patterns.
     * Returns score [0.0-1.0] and set of triggered flags.
     */
    fun analyze(text: String): ContextResult {
        val lowerText = text.lowercase()
        val flags = mutableSetOf<ContextFlag>()

        if (URGENCY_PATTERNS.any { lowerText.contains(it) }) {
            flags.add(ContextFlag.URGENCY)
        }

        if (THREAT_PATTERNS.any { lowerText.contains(it) }) {
            flags.add(ContextFlag.THREAT)
        }

        if (FINANCIAL_INTENT_PATTERNS.any { lowerText.contains(it) }) {
            flags.add(ContextFlag.FINANCIAL_INTENT)
        }

        if (PERSONAL_INFO_PATTERNS.any { lowerText.contains(it) }) {
            flags.add(ContextFlag.PERSONAL_INFO_REQUEST)
        }

        if (IMPERSONATION_PATTERNS.any { lowerText.contains(it) }) {
            flags.add(ContextFlag.IMPERSONATION)
        }

        if (flags.isEmpty()) {
            return ContextResult(0f, emptySet())
        }

        // Score = sum of triggered flag weights, capped at 1.0
        val score = flags.sumOf { (FLAG_WEIGHTS[it] ?: 0.1f).toDouble() }
            .toFloat()
            .coerceIn(0f, 1f)

        return ContextResult(score, flags)
    }
}
