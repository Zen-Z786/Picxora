package com.picxora.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picxora.app.data.local.AppLanguage
import com.picxora.app.data.model.UserDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.ui.components.PicxoraGradientButton
import com.picxora.app.ui.components.UserAvatar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditProfileScreen(
    user: UserDto,
    currentLanguage: AppLanguage,
    isSaving: Boolean,
    error: String?,
    resolveUrl: (String) -> String,
    onBackClick: () -> Unit,
    onSaveClick: (fullName: String, bio: String, lang: AppLanguage, avatarUri: Uri?) -> Unit,
    onSaveExtendedClick: ((fullName: String, bio: String, website: String, pronouns: String, gender: String, isPrivate: Boolean, lang: AppLanguage, avatarUri: Uri?, username: String) -> Unit)? = null
) {
    val strings = LocalStrings.current
    var fullName by remember(user.id) { mutableStateOf(user.fullName) }
    var username by remember(user.id) { mutableStateOf(user.username) }
    var bio by remember(user.id) { mutableStateOf(user.bio) }
    var website by remember(user.id) { mutableStateOf(user.website) }
    var pronouns by remember(user.id) { mutableStateOf(user.pronouns) }
    var gender by remember(user.id) { mutableStateOf(user.gender) }
    var isPrivate by remember(user.id) { mutableStateOf(user.isPrivate) }
    var selectedLang by remember(currentLanguage) { mutableStateOf(currentLanguage) }
    var selectedAvatarUri by remember { mutableStateOf<Uri?>(null) }

    val cooldownMs = 14L * 86_400_000L
    val nowMs = remember { System.currentTimeMillis() }
    val daysRemaining = if (user.lastUsernameChangeAtMillis > 0L && nowMs - user.lastUsernameChangeAtMillis < cooldownMs) {
        ((cooldownMs - (nowMs - user.lastUsernameChangeAtMillis) + 86_399_999L) / 86_400_000L).coerceAtLeast(1L)
    } else {
        0L
    }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) selectedAvatarUri = uri
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(strings.editProfile, fontWeight = FontWeight.Bold) },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            navigationIcon = {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            UserAvatar(
                imageUrl = selectedAvatarUri?.toString() ?: resolveUrl(user.avatarUrl),
                fallbackName = fullName,
                size = 96.dp,
                showRing = true
            )

            TextButton(onClick = {
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Text(strings.changePhoto, fontWeight = FontWeight.SemiBold)
            }

            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text(strings.fullName) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = username,
                onValueChange = { raw ->
                    username = raw.lowercase().replace(Regex("[^a-z0-9_.]"), "").take(24)
                },
                label = { Text("Username") },
                prefix = { Text("@") },
                enabled = daysRemaining == 0L,
                supportingText = {
                    Text(
                        text = if (daysRemaining > 0L) {
                            "You can change your username again in $daysRemaining day(s) (14-day limit)."
                        } else {
                            "Customize your @username (changeable once every 14 days)."
                        }
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = bio,
                onValueChange = { bio = it },
                label = { Text(strings.bioLabel) },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = pronouns,
                onValueChange = { pronouns = it },
                label = { Text("Pronouns (e.g. he/him, she/her)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = gender,
                onValueChange = { gender = it },
                label = { Text("Gender (optional)") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = website,
                onValueChange = { website = it },
                label = { Text("Website / Link") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Private Account", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Only approved followers can view your posts and highlights",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(checked = isPrivate, onCheckedChange = { isPrivate = it })
                }
            }

            if (error != null) {
                Surface(
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            PicxoraGradientButton(
                text = strings.save,
                onClick = {
                    if (onSaveExtendedClick != null) {
                        onSaveExtendedClick(fullName, bio, website, pronouns, gender, isPrivate, selectedLang, selectedAvatarUri, username)
                    } else {
                        onSaveClick(fullName, bio, selectedLang, selectedAvatarUri)
                    }
                },
                enabled = !isSaving && fullName.isNotBlank() && username.trim().length >= 3,
                isLoading = isSaving,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
