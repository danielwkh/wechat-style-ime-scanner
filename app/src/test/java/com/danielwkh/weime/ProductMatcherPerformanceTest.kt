package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductMatcherPerformanceTest {
    @Test(timeout = 5_000)
    fun partialMatchingRemainsResponsiveWithLargeProductList() {
        val products = LinkedHashMap<String, ProductMatcher.Product>()
        repeat(20_000) { index ->
            val code = "1${index.toString().padStart(11, '0')}"
            products[code] = ProductMatcher.Product("雜訊商品$index", "$index")
        }
        products["777777123456"] = ProductMatcher.Product("目標商品", "29.90", nonMemberPrice = "29.90")
        val matcher = ProductMatcher(products)

        val start = System.nanoTime()
        val first = matcher.findMatches("123456")
        repeat(200) {
            assertEquals(first, matcher.findMatches("123456"))
        }
        val elapsedMillis = (System.nanoTime() - start) / 1_000_000

        assertEquals(listOf("目標商品"), first.map { it.name })
        assertTrue("大量商品清單匹配耗時 ${elapsedMillis}ms", elapsedMillis < 4_000)
    }
}
