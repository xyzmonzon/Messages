package org.fossify.messages.extensions

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Parcelable

/**
 * Type-safe replacement for the deprecated [Intent.getParcelableArrayListExtra] overload.
 * On API 33+ it uses the class-aware variant; below that it falls back to the legacy call.
 */
inline fun <reified T : Parcelable> Intent.getParcelableArrayListExtraCompat(key: String): ArrayList<T>? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableArrayListExtra(key, T::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableArrayListExtra(key)
    }
}

/**
 * Collect every URI a content picker returned. Multiple selections arrive in [Intent.getClipData];
 * a single selection arrives in [Intent.getData]. Reading only `data` silently dropped all but the
 * last-selected item (the multi-photo attachment bug).
 */
fun Intent.getPickedContentUris(): List<Uri> {
    val clip = clipData
    val fromClip = if (clip != null) {
        (0 until clip.itemCount).mapNotNull { clip.getItemAt(it)?.uri }
    } else {
        emptyList()
    }
    return pickedContentUris(fromClip, data)
}

/**
 * Pure selection rule, extracted for unit testing: prefer the clip items; fall back to the single
 * data URI only when the clip is empty.
 */
fun <T> pickedContentUris(clipUris: List<T>, dataUri: T?): List<T> {
    return if (clipUris.isNotEmpty()) clipUris else listOfNotNull(dataUri)
}
