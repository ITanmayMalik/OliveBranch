// Keeps the optional profile photo, encrypted, on this phone only.
package com.olive.app.data.account

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import com.olive.app.security.EncryptedVault
import com.olive.app.security.JsonVault
import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.roundToInt

private const val PHOTO_SIDE = 384
private const val PHOTO_DECODE_LIMIT = 4096
private const val PHOTO_QUALITY = 85

/**
 * Saves one small photo per account in its own encrypted file. Chats get a small copy locked with their own key.
 *
 * @param vault Encrypted file that holds the photos.
 */
internal class ProfilePhotoStore(private val vault: JsonVault) {
    constructor(context: Context) : this(EncryptedVault(context.applicationContext, "profile-photo"))

    /**
     * Reads the photo saved for one account, or null when its letters should show.
     *
     * @param uid Account whose photo is read.
     */
    fun read(uid: String): ByteArray? = vault.read().optString(uid).takeIf(String::isNotBlank)
        ?.let { Base64.getDecoder().decode(it) }

    /**
     * Replaces the photo saved for one account without touching any other account.
     *
     * @param uid Account whose photo is saved.
     * @param photo Already cropped and re-encoded picture.
     */
    fun save(uid: String, photo: ByteArray) {
        require(uid.isNotBlank() && photo.isNotEmpty())
        vault.update { it.put(uid, Base64.getEncoder().encodeToString(photo)) }
    }

    /**
     * Deletes the photo of one account.
     *
     * @param uid Account whose photo is removed.
     */
    fun remove(uid: String) {
        require(uid.isNotBlank())
        vault.update { it.remove(uid) }
    }
}

/**
 * Crops the chosen picture to a small square and re-encodes it in memory, which drops location and
 * camera metadata. Nothing is written to disk here.
 *
 * @param context Used to open the picked content.
 * @param uri Picture returned by the system photo picker.
 * @return JPEG bytes of the square picture.
 */
internal fun prepareProfilePhoto(context: Context, uri: Uri): ByteArray {
    val source = ImageDecoder.createSource(context.contentResolver, uri)
    val decoded = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        val scale = minOf(
            1f,
            PHOTO_SIDE.toFloat() / minOf(width, height),
            PHOTO_DECODE_LIMIT.toFloat() / maxOf(width, height),
        )
        decoder.setTargetSize(
            (width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1),
        )
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    val side = minOf(decoded.width, decoded.height)
    val square = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    Canvas(square).apply {
        // JPEG has no transparency, so see-through areas become white rather than black.
        drawColor(Color.WHITE)
        drawBitmap(decoded, -(decoded.width - side) / 2f, -(decoded.height - side) / 2f, null)
    }
    return ByteArrayOutputStream().use { output ->
        check(square.compress(Bitmap.CompressFormat.JPEG, PHOTO_QUALITY, output))
        output.toByteArray()
    }
}
