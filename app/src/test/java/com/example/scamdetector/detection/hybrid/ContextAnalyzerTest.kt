package com.example.scamdetector.detection.hybrid

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for ContextAnalyzer.
 * Verifies detection of urgency, threats, financial intent, personal info, and impersonation.
 */
class ContextAnalyzerTest {

    private lateinit var analyzer: ContextAnalyzer

    @Before
    fun setup() {
        analyzer = ContextAnalyzer()
    }

    @Test
    fun `clean text returns zero score`() {
        val result = analyzer.analyze("the weather is nice today let's go for a walk")
        assertEquals(0f, result.score, 0.001f)
        assertTrue(result.flags.isEmpty())
    }

    @Test
    fun `urgency detected`() {
        val result = analyzer.analyze("you need to act right now immediately before it's too late")
        assertTrue(result.flags.contains(ContextAnalyzer.ContextFlag.URGENCY))
        assertTrue(result.score > 0f)
    }

    @Test
    fun `threat detected`() {
        val result = analyzer.analyze("you will be under arrest and face legal action in court")
        assertTrue(result.flags.contains(ContextAnalyzer.ContextFlag.THREAT))
    }

    @Test
    fun `financial intent detected`() {
        val result = analyzer.analyze("please send money via wire transfer and share otp")
        assertTrue(result.flags.contains(ContextAnalyzer.ContextFlag.FINANCIAL_INTENT))
    }

    @Test
    fun `personal info request detected`() {
        val result = analyzer.analyze("we need your aadhaar number and date of birth for verification")
        assertTrue(result.flags.contains(ContextAnalyzer.ContextFlag.PERSONAL_INFO_REQUEST))
    }

    @Test
    fun `impersonation detected`() {
        val result = analyzer.analyze("this is your bank calling from SBI customer care")
        assertTrue(result.flags.contains(ContextAnalyzer.ContextFlag.IMPERSONATION))
    }

    @Test
    fun `multiple flags combined`() {
        val result = analyzer.analyze(
            "this is your bank calling about fraud you need to send money right now or face arrest"
        )
        assertTrue(result.flags.size >= 3)
        assertTrue(result.score > 0.3f)
    }

    @Test
    fun `score capped at 1`() {
        // Trigger all flags
        val result = analyzer.analyze(
            "this is your bank calling right now send money immediately or face arrest " +
            "share your aadhaar number and date of birth"
        )
        assertTrue(result.score <= 1.0f)
    }

    @Test
    fun `empty text returns zero`() {
        val result = analyzer.analyze("")
        assertEquals(0f, result.score, 0.001f)
    }

    @Test
    fun `Hindi urgency word detected`() {
        val result = analyzer.analyze("jaldi karo abhi transfer karo money")
        // "jaldi" and "abhi" are in urgency patterns
        assertTrue(result.flags.contains(ContextAnalyzer.ContextFlag.URGENCY))
    }
}
