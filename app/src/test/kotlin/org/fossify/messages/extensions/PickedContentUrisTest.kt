package org.fossify.messages.extensions

import org.junit.Assert.assertEquals
import org.junit.Test

class PickedContentUrisTest {

    @Test
    fun `single selection falls back to the data uri`() {
        assertEquals(listOf("only"), pickedContentUris(emptyList(), "only"))
    }

    @Test
    fun `multiple selections use every clip item, not just the last`() {
        // The bug: only the last-selected photo survived. All must survive now.
        val clip = listOf("a", "b", "c")
        assertEquals(clip, pickedContentUris(clip, "c"))
    }

    @Test
    fun `clip data wins over the redundant data uri`() {
        assertEquals(listOf("a", "b"), pickedContentUris(listOf("a", "b"), "b"))
    }

    @Test
    fun `no selection yields an empty list`() {
        assertEquals(emptyList<String>(), pickedContentUris(emptyList(), null))
    }
}
