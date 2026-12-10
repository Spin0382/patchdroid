package dev.spin.patchdroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MergePageTest {
    private fun bundle(id: String, created: String = "2026-01-01") = Bundle(
        id = id,
        source = "App",
        version = "v1",
        format = "Morphe:V1",
        patches = 1,
        created = created,
    )

    private fun page(vararg items: Bundle, total: Int = items.size) =
        CatalogPage(items.toList(), total)

    @Test
    fun `appends only rows not already present`() {
        val merged = mergePage(
            page(bundle("a"), bundle("b"), total = 3),
            page(bundle("b"), bundle("c"), total = 3),
        ) { it.id }!!

        assertEquals(listOf("a", "b", "c"), merged.items.map { it.id })
        assertEquals(3, merged.total)
    }

    @Test
    fun `same id with a newer created is still the same row`() {
        // The registry rewrites timestamps between pages. Comparing whole
        // objects used to add this row twice and crash the keyed list.
        val merged = mergePage(
            page(bundle("a", created = "2026-01-01"), total = 2),
            page(bundle("a", created = "2026-06-01"), bundle("b"), total = 2),
        ) { it.id }!!

        assertEquals(listOf("a", "b"), merged.items.map { it.id })
    }

    @Test
    fun `nothing new keeps the current list`() {
        val merged = mergePage(
            page(bundle("a"), bundle("b"), total = 2),
            page(bundle("a"), bundle("b"), total = 2),
        ) { it.id }

        assertNull(merged)
    }

    @Test
    fun `empty page keeps the current list`() {
        val merged = mergePage(page(bundle("a"), total = 5), page(total = 5)) { it.id }

        assertNull(merged)
    }
}
