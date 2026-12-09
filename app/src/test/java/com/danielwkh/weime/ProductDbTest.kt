package com.danielwkh.weime

import android.content.Context
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class ProductDbTest {
    @Test
    fun barcodeMatchingSuffixesAndPricesAreStable() {
        val context = RuntimeEnvironment.getApplication() as Context
        val source = File(context.cacheDir, "product-matching-test.xlsx")
        writeMinimalXlsx(source, listOf(
            listOf("商品條碼", "商品名稱", "售價", "會員價", "非會員價"),
            listOf("000833", "商品甲", "12.50", "10.00", "12.50"),
            listOf("100000834", "商品乙", "20", "18", "20"),
            listOf("200000834", "商品丙", "", "", "19.90")
        ))
        ProductDb.import(context, Uri.fromFile(source))

        val exact = ProductDb.findMatches(context, "000833-1")
        assertEquals(listOf("商品甲"), exact.map { it.name })
        assertEquals("12.5", exact.single().price)
        assertEquals("10", exact.single().memberPrice)
        assertEquals("12.5", exact.single().nonMemberPrice)

        val choices = ProductDb.findMatches(context, "000834")
        assertEquals(listOf("商品丙", "商品乙"), choices.map { it.name })
        assertEquals("19.9", choices.first { it.name == "商品丙" }.nonMemberPrice)

        val selected = ProductDb.lookupProduct(context, "000834", "商品丙")
        assertEquals("商品丙", selected?.name)
        assertEquals("19.9", selected?.price)
        assertEquals("19.9", selected?.nonMemberPrice)

        assertTrue(ProductDb.findMatches(context, "12345").isEmpty())
    }

    @Test
    fun importPublishesCompleteProductSnapshot() {
        val context = RuntimeEnvironment.getApplication() as Context
        val code = "9876543210123"
        val name = "匯入測試商品"
        val source = File(context.cacheDir, "product-import-test.xlsx")
        writeMinimalXlsx(source, listOf(
            listOf("商品條碼", "商品名稱", "售價", "會員價"),
            listOf(code, name, "25.50", "20.00")
        ))

        val countBefore = ProductDb.count(context)
        assertTrue(ProductDb.findMatches(context, code).none { it.name == name })

        val result = ProductDb.import(context, Uri.fromFile(source))

        assertEquals(1, result.added)
        assertEquals(countBefore + 1, ProductDb.count(context))
        assertEquals(name, ProductDb.lookupProduct(context, code)?.name)
        assertEquals("25.5", ProductDb.lookupProduct(context, code)?.price)
        assertEquals("20", ProductDb.lookupProduct(context, code)?.memberPrice)
        assertEquals("25.5", ProductDb.lookupProduct(context, code)?.nonMemberPrice)
    }

    private fun writeMinimalXlsx(file: File, rows: List<List<String>>) {
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zip.write(buildSheetXml(rows).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun buildSheetXml(rows: List<List<String>>): String {
        val body = rows.mapIndexed { rowIndex, row ->
            val cells = row.mapIndexed { columnIndex, value ->
                val column = ('A'.code + columnIndex).toChar()
                if (rowIndex == 0 || columnIndex == 0 || columnIndex == 1) {
                    "<c r=\"$column${rowIndex + 1}\" t=\"inlineStr\"><is><t>${xmlEscape(value)}</t></is></c>"
                } else {
                    "<c r=\"$column${rowIndex + 1}\"><v>${xmlEscape(value)}</v></c>"
                }
            }.joinToString("")
            "<row r=\"${rowIndex + 1}\">$cells</row>"
        }.joinToString("")
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?><worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>$body</sheetData></worksheet>"
    }

    private fun xmlEscape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
