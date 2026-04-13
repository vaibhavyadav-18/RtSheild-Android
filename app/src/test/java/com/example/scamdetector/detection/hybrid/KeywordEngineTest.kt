package com.example.scamdetector.detection.hybrid

import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Unit tests for KeywordEngine.
 * Verifies keyword matching, scoring, and category detection.
 */
class KeywordEngineTest {

    private lateinit var engine: KeywordEngine

    @Before
    fun setup() {
        engine = KeywordEngine()
    }

    @Test
    fun `clean text returns zero score`() {
        val result = engine.analyze("hello how are you doing today")
        assertEquals(0f, result.score, 0.001f)
        assertTrue(result.matchedKeywords.isEmpty())
        assertNull(result.detectedCategory)
    }

    @Test
    fun `banking keywords detected`() {
        val result = engine.analyze("please share your OTP for bank account verification")
        assertTrue(result.score > 0f)
        assertTrue(result.matchedKeywords.contains("otp"))
        assertTrue(result.matchedKeywords.contains("bank account"))
        assertEquals("banking", result.detectedCategory)
    }

    @Test
    fun `upi kyc keywords detected - India specific`() {
        val result = engine.analyze("your KYC is expiring link your Aadhaar and PAN card now")
        assertTrue(result.score > 0f)
        assertTrue(result.matchedKeywords.any { it.contains("kyc") })
        assertTrue(result.matchedKeywords.any { it.contains("aadhaar") })
        assertEquals("upi_kyc", result.detectedCategory)
    }

    @Test
    fun `tech support keywords detected`() {
        val result = engine.analyze("install TeamViewer so I can access your computer it has a virus")
        assertTrue(result.score > 0f)
        assertTrue(result.matchedKeywords.contains("teamviewer"))
        assertEquals("tech_support", result.detectedCategory)
    }

    @Test
    fun `lottery keywords detected`() {
        val result = engine.analyze("congratulations you have won a prize in the lottery")
        assertTrue(result.score > 0f)
        assertEquals("lottery", result.detectedCategory)
    }

    @Test
    fun `government keywords detected`() {
        val result = engine.analyze("there is an arrest warrant and a lawsuit filed against you")
        assertTrue(result.score > 0f)
        assertEquals("government", result.detectedCategory)
    }

    @Test
    fun `gift card keywords detected`() {
        val result = engine.analyze("buy Google Play gift cards and read me the code")
        assertTrue(result.score > 0f)
        // Could be gift_card or banking depending on match count
        assertNotNull(result.detectedCategory)
    }

    @Test
    fun `score capped at 1`() {
        // Many keywords from same category should produce score <= 1.0
        val result = engine.analyze(
            "otp bank account credit card debit card transfer verify blocked suspended pin number"
        )
        assertTrue(result.score <= 1.0f)
        assertTrue(result.score > 0f)
    }

    @Test
    fun `case insensitive matching`() {
        val result = engine.analyze("Your BANK ACCOUNT has been BLOCKED share OTP")
        assertTrue(result.matchedKeywords.isNotEmpty())
    }

    @Test
    fun `empty text returns zero`() {
        val result = engine.analyze("")
        assertEquals(0f, result.score, 0.001f)
    }
}
