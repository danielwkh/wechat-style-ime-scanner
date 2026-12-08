package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductMatcherTest {
    private val matcher = ProductMatcher(
        linkedMapOf(
            "833" to ProductMatcher.Product("商品甲", "12.50", "10.00", "12.50"),
            "100000834" to ProductMatcher.Product("商品乙", "20", "18", "20"),
            "200000834" to ProductMatcher.Product("商品丙", "", "", "19.90")
        )
    )

    @Test
    fun matchesVariantSuffixAndKeepsAllPrices() {
        val match = matcher.findMatches("000833-1").single()

        assertEquals("833", match.code)
        assertEquals("商品甲", match.name)
        assertEquals("12.50", match.price)
        assertEquals("10.00", match.memberPrice)
        assertEquals("12.50", match.nonMemberPrice)
    }

    @Test
    fun partialMatchesAreDeduplicatedAndSortedByName() {
        val matches = matcher.findMatches("000834")

        assertEquals(listOf("商品丙", "商品乙"), matches.map { it.name })
        assertEquals("19.90", matches.first { it.name == "商品丙" }.nonMemberPrice)
    }

    @Test
    fun lookupUsesNonMemberPriceWhenRegularPriceIsBlank() {
        val product = matcher.lookupProduct("000834", "商品丙")

        assertEquals("商品丙", product?.name)
        assertEquals("19.90", product?.price)
        assertEquals("19.90", product?.nonMemberPrice)
    }

    @Test
    fun rejectsShortInputAndInvalidVariantSuffix() {
        assertTrue(matcher.findMatches("12345").isEmpty())
        assertTrue(ProductMatcher.normalizeCode("000833-5") == null)
        assertEquals("833", ProductMatcher.normalizeCode("000833-1"))
    }

    @Test
    fun handlesBlankWhitespaceAndPunctuationOnlyInput() {
        assertTrue(matcher.findMatches("").isEmpty())
        assertTrue(matcher.findMatches("   \t\n").isEmpty())
        assertTrue(matcher.findMatches("---").isEmpty())
        assertEquals("833", ProductMatcher.normalizeCode(" 000833-1 "))
    }

    @Test
    fun handlesVeryLongInputWithoutThrowingOrMatchingAccidentally() {
        val longInput = "9".repeat(100_000)

        assertTrue(matcher.findMatches(longInput).isEmpty())
        assertTrue(ProductMatcher.normalizeCode(longInput) == null)
    }

    @Test
    fun cacheNeverExceedsItsFixedEntryLimit() {
        repeat(256) { index ->
            matcher.findMatches((1_000_000 + index).toString())
        }

        assertEquals(128, matcher.cachedQueryCount())
    }
}
