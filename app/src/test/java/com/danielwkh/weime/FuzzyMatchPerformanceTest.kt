package com.danielwkh.weime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FuzzyMatchPerformanceTest {
    @Test(timeout = 10_000)
    fun largeCatalogFuzzyMatchingStaysWithinCpuAndMemoryBudget() {
        val products = LinkedHashMap<String, ProductMatcher.Product>()
        repeat(20_000) { index ->
            val length = 8 + (index % 7)
            val code = index.toString().padStart(length, '0')
            products[code] = ProductMatcher.Product("雜訊商品$index", "$index")
        }
        products["777777123456"] = ProductMatcher.Product("目標商品", "29.90", nonMemberPrice = "29.90")
        val matcher = ProductMatcher(products)
        val input = "777777123457"

        val warmup = matcher.findFallbackMatches(input)
        assertEquals(listOf("目標商品"), warmup.map { it.name })
        forceGc()
        val before = usedMemory()

        val started = System.nanoTime()
        var candidateCount = 0
        repeat(40) {
            candidateCount += matcher.findFallbackMatches(input).size
        }
        val elapsedMillis = (System.nanoTime() - started) / 1_000_000

        forceGc()
        val after = usedMemory()
        val retainedDelta = (after - before).coerceAtLeast(0L)
        println("FuzzyMatchPerformance: 20k products, 40 queries, ${elapsedMillis}ms, retained ${retainedDelta / 1024}KiB")

        assertEquals(40, candidateCount)
        assertTrue("模糊匹配耗時 ${elapsedMillis}ms", elapsedMillis < 7_000)
        assertTrue("重複模糊查詢保留 ${retainedDelta / 1024}KiB", retainedDelta < 48L * 1024L * 1024L)
    }

    private fun forceGc() {
        System.gc()
        Thread.sleep(50)
    }

    private fun usedMemory(): Long {
        val runtime = Runtime.getRuntime()
        return runtime.totalMemory() - runtime.freeMemory()
    }
}
