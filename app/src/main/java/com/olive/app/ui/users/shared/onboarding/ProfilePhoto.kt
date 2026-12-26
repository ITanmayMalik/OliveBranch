// User role, the optional profile photo with initials as the fallback.
package com.olive.app.ui.users.shared.onboarding

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.ProfilePhotoStore
import com.olive.app.data.account.prepareProfilePhoto
import com.olive.app.data.errors.errorWithReason
import com.olive.app.ui.shared.ElevatedPaper
import com.olive.app.ui.shared.LocalizedIcon as Icon
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveRow
import com.olive.app.ui.shared.OliveSection
import com.olive.app.ui.shared.OliveSheet
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.shared.OliveTileColor
import com.olive.app.ui.users.shared.navigation.LocalQuickExit
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The saved photo of one account, shared by the preview and its controls. */
internal class ProfilePhotoState(val uid: String?, val store: ProfilePhotoStore) {
    var image by mutableStateOf<ImageBitmap?>(null)
}

/** The chosen file is not a picture this phone can open. */
private class UnreadablePhotoException : IllegalStateException("Unreadable photo")

/** Says why a profile picture was not saved. */
private fun photoFailure(context: Context, error: Throwable): String =
    if (error is UnreadablePhotoException || error is ImageDecoder.DecodeException) {
        context.getString(R.string.err_photo_unreadable)
    } else context.errorWithReason(R.string.err_photo_save, error)

/** Turns saved bytes into something Compose can draw, or null when they are unreadable. */
private fun decodePhoto(bytes: ByteArray): ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()

/**
 * Loads the photo saved for an account. An unreadable file only costs the picture.
 *
 * @param uid Account that owns the photo, or null when none is signed in.
 * @param store Encrypted photo storage.
 */
@Composable
internal fun rememberProfilePhoto(uid: String?, store: ProfilePhotoStore? = null): ProfilePhotoState {
    val context = LocalContext.current
    val actual = store ?: remember(context) { ProfilePhotoStore(context) }
    val state = remember(uid, actual) { ProfilePhotoState(uid, actual) }
    LaunchedEffect(state) {
        if (uid != null) state.image = withContext(Dispatchers.IO) {
            runCatching { actual.read(uid)?.let(::decodePhoto) }.getOrNull()
        }
    }
    return state
}

/**
 * Draws the chosen photo in a circle, or the green initials avatar when there is none.
 *
 * @param photo Saved photo, if any.
 * @param name Name used for the initials.
 * @param size Diameter of the circle.
 * @param paletteIndex Chosen colour for the initials avatar.
 * @param symbol Chosen symbol for the initials avatar.
 */
@Composable
internal fun ProfilePhotoAvatar(
    photo: ImageBitmap?,
    name: String,
    size: Dp,
    paletteIndex: Int? = null,
    symbol: ImageVector? = null,
) {
    if (photo == null) {
        Box(Modifier.testTag("profile_photo_letters")) {
            OliveAvatar(name, size = size, paletteIndex = paletteIndex, symbol = symbol)
        }
    } else {
        Image(
            photo,
            contentDescription = stringResource(R.string.profile_photo_description),
            modifier = Modifier.size(size).clip(CircleShape).testTag("profile_photo_image"),
            contentScale = ContentScale.Crop,
        )
    }
}

/**
 * Draws the profile avatar with a corner pencil button that opens a sheet to take a private photo,
 * choose a picture from the system picker, or remove the current picture.
 *
 * @param session Keeps the private area open while the system picker or permission prompt is in front.
 * @param photo Photo being edited.
 * @param name Name used for the fallback initials avatar.
 * @param size Diameter of the avatar circle.
 * @param ringColor Surface colour behind the avatar, used for the pencil badge border.
 * @param paletteIndex Optional colour index for the initials avatar.
 * @param symbol Optional symbol for the initials avatar.
 * @param prepare Crops and re-encodes the picked or captured picture; replaceable in tests.
 * @param showPrivacyNote Whether to show the short privacy caption beneath the avatar.
 */
@Composable
internal fun EditableProfilePhoto(
    session: SessionViewModel,
    photo: ProfilePhotoState,
    name: String,
    size: Dp,
    ringColor: Color = ElevatedPaper,
    paletteIndex: Int? = null,
    symbol: ImageVector? = null,
    prepare: ((Uri) -> ByteArray)? = null,
    showPrivacyNote: Boolean = true,
) {
    val uid = photo.uid
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val scheme = MaterialTheme.colorScheme
    var working by remember(photo) { mutableStateOf(false) }
    var failure by remember(photo) { mutableStateOf<String?>(null) }
    var sheetOpen by remember(photo) { mutableStateOf(false) }
    var cameraOpen by remember(photo) { mutableStateOf(false) }

    /** Runs one storage change off the main thread and finishes it even if the page is left. */
    fun change(cleanup: (() -> Unit)? = null, action: () -> ImageBitmap?) {
        if (!scope.isActive) {
            cleanup?.invoke()
            return
        }
        working = true
        failure = null
        scope.launch {
            val result = withContext(NonCancellable + Dispatchers.IO) {
                try {
                    runCatching(action)
                } finally {
                    cleanup?.invoke()
                }
            }
            result.onSuccess { photo.image = it }
            failure = result.exceptionOrNull()?.let { photoFailure(context, it) }
            working = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        session.endExternalFilePicker()
        val owner = uid ?: return@rememberLauncherForActivityResult
        if (uri != null) change {
            val bytes = prepare?.invoke(uri) ?: prepareProfilePhoto(context, uri)
            val image = decodePhoto(bytes) ?: throw UnreadablePhotoException()
            photo.store.save(owner, bytes)
            image
        }
    }

    /** Opens the system photo picker while keeping the private session unlocked. */
    fun launchPicker() {
        failure = null
        session.beginExternalFilePicker()
        runCatching {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }.onFailure {
            session.endExternalFilePicker()
            failure = context.getString(R.string.err_photo_picker)
        }
    }

    /** Saves a temporary private camera capture into [ProfilePhotoStore] and always deletes the file. */
    fun saveCapturedFile(tempFile: File) {
        val owner = uid
        if (owner == null) {
            tempFile.delete()
            return
        }
        change(cleanup = { tempFile.delete() }) {
            val uri = Uri.fromFile(tempFile)
            val bytes = prepare?.invoke(uri) ?: prepareProfilePhoto(context, uri)
            val image = decodePhoto(bytes) ?: throw UnreadablePhotoException()
            photo.store.save(owner, bytes)
            image
        }
    }

    val editDescription = stringResource(
        if (photo.image == null) R.string.profile_photo_choose else R.string.profile_photo_change,
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OliveSpace.xs),
    ) {
        Box(Modifier.size(size + 12.dp), contentAlignment = Alignment.Center) {
            ProfilePhotoAvatar(photo.image, name, size = size, paletteIndex = paletteIndex, symbol = symbol)
            if (uid != null) {
                Box(
                    Modifier.align(Alignment.BottomEnd)
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !working, role = Role.Button) { sheetOpen = true }
                        .testTag("profile_photo_edit")
                        .semantics { contentDescription = editDescription },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier.size(38.dp)
                            .background(scheme.primary, CircleShape)
                            .border(2.5.dp, ringColor, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = scheme.onPrimary,
                        )
                    }
                }
            }
        }
        if (working) Text(
            stringResource(R.string.profile_photo_working),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
        failure?.let { Text(
            it,
            modifier = Modifier.testTag("profile_photo_failed").semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        ) }
        if (showPrivacyNote) Text(
            stringResource(R.string.v4_photo_private),
            color = Muted,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
    }

    if (sheetOpen && uid != null) {
        OliveSheet(
            onDismiss = { sheetOpen = false },
            title = stringResource(R.string.list_account_photo_sheet_title),
            quickExit = LocalQuickExit.current,
        ) {
            OliveSection(footer = stringResource(R.string.v4_photo_private)) {
                OliveRow(
                    title = stringResource(R.string.list_account_take_photo),
                    modifier = Modifier.testTag("profile_photo_take"),
                    icon = Icons.Outlined.PhotoCamera,
                    iconTint = OliveTileColor.Leaf,
                    divider = true,
                    onClick = {
                        sheetOpen = false
                        failure = null
                        cameraOpen = true
                    },
                )
                OliveRow(
                    title = stringResource(
                        if (photo.image == null) R.string.profile_photo_choose else R.string.profile_photo_change,
                    ),
                    modifier = Modifier.testTag("profile_photo_choose"),
                    icon = Icons.Outlined.PhotoLibrary,
                    iconTint = OliveTileColor.Sky,
                    divider = photo.image != null,
                    onClick = {
                        sheetOpen = false
                        launchPicker()
                    },
                )
                if (photo.image != null) {
                    OliveRow(
                        title = stringResource(R.string.profile_photo_remove),
                        modifier = Modifier.testTag("profile_photo_remove"),
                        icon = Icons.Outlined.DeleteOutline,
                        destructive = true,
                        divider = false,
                        onClick = {
                            sheetOpen = false
                            change {
                                photo.store.remove(uid)
                                null
                            }
                        },
                    )
                }
            }
        }
    }

    if (cameraOpen && uid != null) {
        ProfilePhotoCameraDialog(
            session = session,
            onCaptured = { tempFile ->
                cameraOpen = false
                saveCapturedFile(tempFile)
            },
            onDismiss = { cameraOpen = false },
        )
    }
}

/**
 * The optional picture group of account setup. Simply continuing skips it and keeps the initials.
 *
 * @param session Keeps the private area open while the system picker is in front.
 * @param uid Account being set up.
 * @param name Name typed so far, used for the initials.
 * @param store Encrypted photo storage; replaceable in tests.
 * @param prepare Crops and re-encodes the picked picture; replaceable in tests.
 */
@Composable
internal fun ProfilePhotoSection(
    session: SessionViewModel,
    uid: String,
    name: String,
    store: ProfilePhotoStore? = null,
    prepare: ((Uri) -> ByteArray)? = null,
) {
    val photo = rememberProfilePhoto(uid, store)
    OnboardingGroup(title = stringResource(R.string.profile_photo_title)) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EditableProfilePhoto(
                session = session,
                photo = photo,
                name = name,
                size = 112.dp,
                ringColor = ElevatedPaper,
                prepare = prepare,
                showPrivacyNote = true,
            )
        }
    }
}
