package org.fossify.messages.extensions

import android.content.ClipData
import android.content.ClipDescription
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Exercises the real bug path with genuine Android Intent/ClipData/Uri objects on the JVM (no device
 * needed). This is what the picker actually returns; the pure test covers the selection rule.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PickedContentUrisRobolectricTest {

    @Test
    fun `multi-select clipData yields every uri`() {
        val uris = listOf("content://media/1", "content://media/2", "content://media/3").map(Uri::parse)
        val clip = ClipData(
            ClipDescription("photos", arrayOf("image/*")),
            ClipData.Item(uris[0])
        )
        clip.addItem(ClipData.Item(uris[1]))
        clip.addItem(ClipData.Item(uris[2]))

        val intent = Intent().apply {
            clipData = clip
            data = uris.last() // some providers also set data to one of the items
        }

        assertEquals(uris, intent.getPickedContentUris())
    }

    @Test
    fun `single-select uses data uri when there is no clipData`() {
        val uri = Uri.parse("content://media/42")
        val intent = Intent().apply { data = uri }
        assertEquals(listOf(uri), intent.getPickedContentUris())
    }

    @Test
    fun `empty result yields no uris`() {
        assertEquals(emptyList<Uri>(), Intent().getPickedContentUris())
    }
}
