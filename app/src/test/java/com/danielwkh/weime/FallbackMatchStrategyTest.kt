package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FallbackMatchStrategyTest {
    private val products = linkedMapOf(
        "100000834" to ProductMatcher.Product("商品乙", "20", "18", "20"),
        "777777123456" to ProductMatcher.Product("蘋果紅色", "29.90", nonMemberPrice = "29.90")
    )

    private val matcher = ProductMatcher(products)

    @Test
    fun findsSingleDigitBarcodeTypoWithConfidence() {
        val candidates = matcher.findFallbackMatches("100000835")

        assertEquals(1, candidates.size)
        assertEquals(FuzzyMatchOrigin.BARCODE_TYPO, candidates.single().origin)
        assertEquals(1, candidates.single().editDistance)
        assertTrue(candidates.single().confidence >= 0.75)
        assertEquals("商品乙", candidates.single().name)
    }

    @Test
    fun acceptsOneDigitDeletionOrInsertion() {
        assertEquals("商品乙", matcher.findFallbackMatches("10000834").single().name)
        assertEquals("商品乙", matcher.findFallbackMatches("1000000834").single().name)
    }

    @Test
    fun findsOneCharacterProductNameTypo() {
        val candidates = matcher.findFallbackMatches("蘋果紅大")

        assertEquals(1, candidates.size)
        assertEquals(FuzzyMatchOrigin.PRODUCT_NAME, candidates.single().origin)
        assertEquals("蘋果紅色", candidates.single().name)
    }

    @Test
    fun doesNotRunFallbackWhenNormalMatchingAlreadyHasAResult() {
        assertTrue(matcher.findFallbackMatches("100000834").isEmpty())
        assertTrue(matcher.findFallbackMatches("000834").isEmpty())
    }

    @Test
    fun ambiguousFuzzyResultsRemainCandidatesForCallerConfirmation() {
        val ambiguousMatcher = ProductMatcher(
            linkedMapOf(
                "100000834" to ProductMatcher.Product("商品乙", "20"),
                "100000835" to ProductMatcher.Product("商品丙", "21")
            )
        )

        val candidates = ambiguousMatcher.findFallbackMatches("100000836")

        assertEquals(2, candidates.size)
        assertTrue(candidates.all { it.origin == FuzzyMatchOrigin.BARCODE_TYPO })
    }

    @Test
    fun keepsOnlyTheBestConfiguredNumberOfCandidates() {
        val products = listOf(834, 835, 837, 838, 839, 840).associate { suffix ->
            "100000$suffix" to ProductMatcher.Product("商品$suffix")
        }
        val candidates = ProductMatcher(products).findFallbackMatches("100000836")

        assertEquals(5, candidates.size)
        assertEquals(listOf("商品834", "商品835", "商品837", "商品838", "商品839"), candidates.map { it.name })
    }

    @Test
    fun scoringWeightsCanPrioritizeLengthSimilarity() {
        val input = "1" + "0".repeat(98) + "6"
        val oneDigitShort = input.dropLast(1)
        val twoDigitTypo = String(input.toCharArray().apply {
            set(size - 1, '7')
            set(size - 2, '8')
        })
        val weightedMatcher = ProductMatcher(
            linkedMapOf(
                oneDigitShort to ProductMatcher.Product("長度差一位"),
                twoDigitTypo to ProductMatcher.Product("同長度兩錯")
            )
        )

        val defaultCandidates = weightedMatcher.findFallbackMatches(
            input,
            ConservativeFallbackMatchStrategy(maxEditDistance = 2)
        )
        val lengthWeightedCandidates = weightedMatcher.findFallbackMatches(
            input,
            ConservativeFallbackMatchStrategy(
                maxEditDistance = 2,
                scoringWeights = FuzzyMatchScoringWeights(
                    editSimilarityWeight = 0.01,
                    lengthSimilarityWeight = 0.99
                )
            )
        )

        assertEquals("長度差一位", defaultCandidates.first().name)
        assertEquals("同長度兩錯", lengthWeightedCandidates.first().name)
        assertTrue(lengthWeightedCandidates.first().score > lengthWeightedCandidates[1].score)
    }

    @Test
    fun scoringWeightsRejectNegativeOrZeroTotalWeights() {
        assertTrue(runCatching {
            FuzzyMatchScoringWeights(editSimilarityWeight = -0.1, lengthSimilarityWeight = 1.0)
        }.isFailure)
        assertTrue(runCatching {
            FuzzyMatchScoringWeights(editSimilarityWeight = 0.0, lengthSimilarityWeight = 0.0)
        }.isFailure)
    }
}
