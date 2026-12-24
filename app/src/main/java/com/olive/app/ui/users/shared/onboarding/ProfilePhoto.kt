// User role, the optional profile photo with initials as the fallback.
package com.olive.app.ui.users.shared.onboarding

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.olive.app.R
import com.olive.app.data.account.ProfilePhotoStore
import com.olive.app.data.account.prepareProfilePhoto
import com.olive.app.ui.shared.Muted
import com.olive.app.ui.shared.OliveAvatar
import com.olive.app.ui.shared.OliveOutlinedButton
import com.olive.app.ui.shared.OliveSpace
import com.olive.app.ui.users.shared.navigation.SessionViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The saved photo of one account, shared by the preview and its controls. */
internal class ProfilePhotoState(val uid: String?, val store: ProfilePhotoStore) {
    var image by mutableStateOf<ImageBitmap?>(null)
}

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
 * Choose, change and remove actions for the photo. It uses the system photo picker, so no storage
 * or camera permission is needed.
 *
 * @param session Keeps the private area open while the system picker is in front.
 * @param photo Photo being edited.
 * @param prepare Crops and re-encodes the picked picture; replaceable in tests.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfilePhotoControls(
    session: SessionViewModel,
    photo: ProfilePhotoState,
    prepare: ((Uri) -> ByteArray)? = null,
) {
    val uid = photo.uid ?: return
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var working by remember(photo) { mutableStateOf(false) }
    var failed by remember(photo) { mutableStateOf(false) }

    /** Runs one storage change off the main thread and finishes it even if the page is left. */
    fun change(action: () -> ImageBitmap?) {
        working = true
        failed = false
        scope.launch {
            val result = withContext(NonCancellable + Dispatchers.IO) { runCatching(action) }
            result.onSuccess { photo.image = it }
            failed = result.isFailure
            working = false
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        session.endExternalFilePicker()
        if (uri != null) change {
            val bytes = prepare?.invoke(uri) ?: prepareProfilePhoto(context, uri)
            val image = checkNotNull(decodePhoto(bytes))
            photo.store.save(uid, bytes)
            image
        }
    }
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(OliveSpace.sm, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(OliveSpace.sm),
        ) {
            OliveOutlinedButton(
                onClick = {
                    failed = false
                    session.beginExternalFilePicker()
                    runCatching {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }.onFailure {
                        session.endExternalFilePicker()
                        failed = true
                    }
                },
                enabled = !working,
                modifier = Modifier.heightIn(min = 48.dp).testTag("profile_photo_choose"),
            ) {
                Text(
                    stringResource(
                        if (photo.image == null) R.string.profile_photo_choose else R.string.profile_photo_change
                    )
                )
            }
            if (photo.image != null) OliveOutlinedButton(
                onClick = {
                    change {
                        photo.store.remove(uid)
                        null
                    }
                },
                enabled = !working,
                modifier = Modifier.heightIn(min = 48.dp).testTag("profile_photo_remove"),
            ) { Text(stringResource(R.string.profile_photo_remove)) }
        }
        if (working) Text(
            stringResource(R.string.profile_photo_working),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
        )
        if (failed) Text(
            stringResource(R.string.profile_photo_failed),
            modifier = Modifier.testTag("profile_photo_failed").semantics { liveRegion = LiveRegionMode.Polite },
            color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.profile_photo_private),
            color = Muted,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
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
            verticalArrangement = Arrangement.spacedBy(OliveSpace.md),
        ) {
            ProfilePhotoAvatar(photo.image, name, 112.dp)
            Text(
                stringResource(R.string.profile_photo_later),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            ProfilePhotoControls(session, photo, prepare)
        }
    }
}
