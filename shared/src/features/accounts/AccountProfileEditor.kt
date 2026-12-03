package com.mrboomdev.scrollix.features.accounts

import com.mrboomdev.scrollix.data.api.ApiManager
import com.mrboomdev.scrollix.data.model.Avatar
import com.mrboomdev.scrollix.data.model.UserProfileDetails
import com.mrboomdev.scrollix.platform.files.rememberFilePicker
import com.mrboomdev.scrollix.ui.components.AvatarCropDialog
import com.mrboomdev.scrollix.ui.components.AvatarImage
import com.mrboomdev.scrollix.ui.icons.edit_icon
import com.mrboomdev.scrollix.ui.notice.NoticeCenter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Editing of the account's own profile: the photo, the name, the username
 * (the "nick") and the bio.
 *
 * Each editor saves on its own: a username the provider refuses cannot lose a
 * name that was already accepted, and the photo is applied as soon as it is
 * cropped instead of waiting for the text fields.
 */
@Composable
internal fun AccountProfileEditor(accountId: String) {
    val session = remember(accountId) { ApiManager.session(accountId) }
    val scope = rememberCoroutineScope()

    var details by remember(accountId) { mutableStateOf<UserProfileDetails?>(null) }
    var firstName by remember(accountId) { mutableStateOf("") }
    var lastName by remember(accountId) { mutableStateOf("") }
    var username by remember(accountId) { mutableStateOf("") }
    var bio by remember(accountId) { mutableStateOf("") }
    var isSavingName by remember(accountId) { mutableStateOf(false) }
    var isSavingUsername by remember(accountId) { mutableStateOf(false) }
    var isUploadingPhoto by remember(accountId) { mutableStateOf(false) }
    var error by remember(accountId) { mutableStateOf<String?>(null) }
    /** Path of the picked photo whose square crop dialog is open. */
    var cropPath by remember(accountId) { mutableStateOf<String?>(null) }

    fun applyDetails(loaded: UserProfileDetails?) {
        if (loaded == null) return

        details = loaded

        val parts = (loaded.displayName ?: "").trim().split(' ', limit = 2)
        firstName = parts.firstOrNull().orEmpty()
        lastName = parts.getOrNull(1).orEmpty()
        username = loaded.username.orEmpty()
        bio = loaded.bio.orEmpty()
    }

    LaunchedEffect(accountId) {
        if (session == null) {
            error = "Account session is not available"
            return@LaunchedEffect
        }

        applyDetails(session.loadOwnProfile().getOrNull())
    }

    val filePicker = rememberFilePicker(
        onImagesPicked = { picked -> cropPath = picked.firstOrNull()?.path },
        onFilesPicked = {}
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarImage(
                avatar = details?.avatar ?: Avatar.fromName(firstName.ifBlank { "Account" }),
                size = 72.dp
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Profile photo",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = "Always square: the crop window cannot be stretched.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            TextButton(
                enabled = session != null && !isUploadingPhoto,
                onClick = { filePicker.pickImages() }
            ) {
                if (isUploadingPhoto) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        modifier = Modifier.size(18.dp),
                        imageVector = edit_icon,
                        contentDescription = null
                    )

                    Text(
                        modifier = Modifier.padding(start = 6.dp),
                        text = "Change"
                    )
                }
            }
        }

        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            value = firstName,
            onValueChange = { value -> firstName = value },
            label = { Text("First name") },
            singleLine = true
        )

        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            value = lastName,
            onValueChange = { value -> lastName = value },
            label = { Text("Last name") },
            singleLine = true
        )

        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            value = bio,
            onValueChange = { value -> bio = value },
            label = { Text("Bio") },
            minLines = 2,
            maxLines = 4
        )

        Button(
            enabled = session != null && !isSavingName && firstName.isNotBlank(),
            onClick = {
                val currentSession = session ?: return@Button

                isSavingName = true
                error = null

                scope.launch {
                    currentSession
                        .saveOwnProfile(firstName, lastName, bio)
                        .onSuccess {
                            NoticeCenter.post(
                                com.mrboomdev.scrollix.ui.notice.AppNotice(
                                    message = "Profile updated"
                                )
                            )

                            applyDetails(currentSession.loadOwnProfile().getOrNull())
                        }
                        .onFailure { failure ->
                            error = failure.message ?: "Failed to update the profile"
                        }

                    isSavingName = false
                }
            }
        ) {
            if (isSavingName) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Text("Save name and bio")
            }
        }

        OutlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            value = username,
            onValueChange = { value -> username = value },
            label = { Text("Username") },
            prefix = { Text("@") },
            singleLine = true,
            supportingText = {
                Text("Leave it empty to release the username.")
            }
        )

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                enabled = session != null && !isSavingUsername,
                onClick = {
                    val currentSession = session ?: return@Button

                    isSavingUsername = true
                    error = null

                    scope.launch {
                        currentSession
                            .setOwnUsername(username)
                            .onSuccess {
                                applyDetails(currentSession.loadOwnProfile().getOrNull())

                                NoticeCenter.post(
                                    com.mrboomdev.scrollix.ui.notice.AppNotice(
                                        message = if (username.isBlank()) {
                                            "Username released"
                                        } else {
                                            "Username updated"
                                        }
                                    )
                                )
                            }
                            .onFailure { failure ->
                                error = failure.message ?: "Failed to update the username"
                            }

                        isSavingUsername = false
                    }
                }
            ) {
                if (isSavingUsername) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                } else {
                    Text("Save username")
                }
            }
        }

        error?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }

    cropPath?.let { picked ->
        AvatarCropDialog(
            path = picked,
            onDismiss = { cropPath = null },
            onCropped = { croppedPath ->
                cropPath = null

                val currentSession = session

                if (currentSession == null) {
                    error = "Account session is not available"
                    return@AvatarCropDialog
                }

                isUploadingPhoto = true
                error = null

                scope.launch {
                    currentSession
                        .setOwnProfilePhoto(croppedPath)
                        .onSuccess {
                            applyDetails(currentSession.loadOwnProfile().getOrNull())

                            NoticeCenter.post(
                                com.mrboomdev.scrollix.ui.notice.AppNotice(
                                    message = "Profile photo updated"
                                )
                            )
                        }
                        .onFailure { failure ->
                            error = failure.message ?: "Failed to upload the photo"
                        }

                    isUploadingPhoto = false
                }
            }
        )
    }
}
