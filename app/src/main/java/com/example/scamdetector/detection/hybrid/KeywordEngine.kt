package com.example.scamdetector.detection.hybrid

/**
 * Keyword-based scam detection engine.
 *
 * Maintains category-based keyword dictionaries covering:
 * - Banking/OTP scams
 * - UPI/KYC scams (India-specific)
 * - Tech support scams
 * - Lottery/prize scams
 * - Government/legal threats
 * - Gift card scams
 *
 * Returns a score [0.0-1.0] based on keyword density and category match.
 */
class KeywordEngine {

    data class KeywordResult(
        val score: Float,
        val matchedKeywords: List<String>,
        val detectedCategory: String?
    )

    companion object {
        /** All keyword categories with associated terms. */
        val CATEGORIES: Map<String, List<String>> = mapOf(
            "banking" to listOf(
                "otp", "one time password", "bank account", "account number",
                "credit card", "debit card", "cvv", "pin number", "card number",
                "account blocked", "account suspended", "verify your account",
                "transfer money", "wire transfer", "unauthorized transaction",
                "refund", "overpaid", "send the money back"
            ),
            "upi_kyc" to listOf(
                "upi pin", "upi id", "phonpe", "google pay", "paytm", "bhim",
                "aadhaar", "aadhar", "pan card", "pan number",
                "kyc", "kyc verification", "kyc expiring", "link your aadhaar",
                "sbi", "icici", "hdfc", "rbi", "reserve bank",
                "income tax refund", "gst", "gst registration",
                "your account will be blocked", "e-kyc"
            ),
            "tech_support" to listOf(
                "remote access", "teamviewer", "anydesk", "ultraviewer",
                "virus", "malware", "infected", "hacked",
                "microsoft support", "apple support", "tech support",
                "license expired", "windows license", "your computer has",
                "command prompt", "download this software", "install this app",
                "control your screen", "ip address"
            ),
            "lottery" to listOf(
                "you have won", "congratulations", "prize", "lottery",
                "selected", "winner", "reward", "claim your",
                "lucky draw", "jackpot", "million dollars", "lakh rupees"
            ),
            "government" to listOf(
                "irs", "income tax", "tax department", "lawsuit",
                "arrest warrant", "arrest you", "police", "court order",
                "legal action", "federal", "warrant", "law enforcement",
                "narcotics", "customs", "seized"
            ),
            "gift_card" to listOf(
                "gift card", "google play card", "itunes card", "amazon card",
                "prepaid card", "voucher", "buy gift cards",
                "pay with gift cards", "redeem code"
            )
        )

        /** Weights per category — some categories are stronger scam indicators. */
        private val CATEGORY_WEIGHTS = mapOf(
            "banking" to 1.0f,
            "upi_kyc" to 1.0f,
            "tech_support" to 0.9f,
            "lottery" to 0.8f,
            "government" to 1.0f,
            "gift_card" to 0.9f
        )
    }

    /**
     * Analyze text for scam keywords.
     * Returns score [0.0-1.0], matched keywords, and detected category.
     */
    fun analyze(text: String): KeywordResult {
        val lowerText = text.lowercase()
        val categoryScores = mutableMapOf<String, Float>()
        val allMatched = mutableListOf<String>()

        for ((category, keywords) in CATEGORIES) {
            val matched = keywords.filter { keyword ->
                lowerText.contains(keyword)
            }

            if (matched.isNotEmpty()) {
                allMatched.addAll(matched)
                val weight = CATEGORY_WEIGHTS[category] ?: 0.8f
                // Score = min(1.0, matchCount / 3) * categoryWeight
                val rawScore = (matched.size.toFloat() / 3f).coerceAtMost(1f)
                categoryScores[category] = rawScore * weight
            }
        }

        if (allMatched.isEmpty()) {
            return KeywordResult(0f, emptyList(), null)
        }

        // Final score = max category score (not sum, to avoid inflation)
        val maxEntry = categoryScores.maxByOrNull { it.value }
        val finalScore = maxEntry?.value?.coerceIn(0f, 1f) ?: 0f

        return KeywordResult(
            score = finalScore,
            matchedKeywords = allMatched.distinct(),
            detectedCategory = maxEntry?.key
        )
    }

    /** Get all keywords as a flat list (for testing/debugging). */
    fun getAllKeywords(): List<String> =
        CATEGORIES.values.flatten()
}
