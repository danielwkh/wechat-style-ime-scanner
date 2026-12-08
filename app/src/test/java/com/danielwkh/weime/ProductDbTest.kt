package com.danielwkh.weime

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class ProductDbTest {
    @Test
    fun barcodeMatchingSuffixesAndPricesAreStable() {
        val context = RuntimeEnvironment.getApplication() as Context
        val products = File(context.filesDir, "products.tsv")
        products.writeText(
            listOf(
                listOf("833", "商品甲", "12.50", "10.00", "12.50"),
                listOf("100000834", "商品乙", "20", "18", "20"),
                listOf("200000834", "商品丙", "", "", "19.90")
            ).joinToString("\n") { it.joinToString("\t") } + "\n"
        )

        val exact = ProductDb.findMatches(context, "000833-1")
        assertEquals(listOf("商品甲"), exact.map { it.name })
        assertEquals("12.50", exact.single().price)
        assertEquals("10.00", exact.single().memberPrice)
        assertEquals("12.50", exact.single().nonMemberPrice)

        val choices = ProductDb.findMatches(context, "000834")
        assertEquals(listOf("商品乙", "商品丙"), choices.map { it.name })
        assertEquals("19.90", choices.first { it.name == "商品丙" }.nonMemberPrice)

        val selected = ProductDb.lookupProduct(context, "000834", "商品丙")
        assertEquals("商品丙", selected?.name)
        assertEquals("19.90", selected?.price)
        assertEquals("19.90", selected?.nonMemberPrice)

        assertTrue(ProductDb.findMatches(context, "12345").isEmpty())
    }
}
