package com.picxora.app.ui.screens

import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.picxora.app.data.local.AppLanguage
import com.picxora.app.data.local.BackendMode
import com.picxora.app.data.local.FirebaseConfig
import com.picxora.app.data.model.InsightsSummaryDto
import com.picxora.app.data.model.UserDto
import com.picxora.app.data.model.UserSummaryDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.ui.components.BackendConfigFields
import com.picxora.app.ui.components.UserAvatar
import com.picxora.app.ui.components.VerifiedBadge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    user: UserDto,
    currentLanguage: AppLanguage,
    backendMode: BackendMode,
    currentBaseUrl: String,
    firebaseConfig: FirebaseConfig,
    isFirebaseBundled: Boolean,
    onBackClick: () -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onBackendSave: (BackendMode, String, FirebaseConfig) -> Unit,
    onEditProfileClick: () -> Unit,
    onLogoutClick: () -> Unit,
    blockedUsers: List<UserSummaryDto> = emptyList(),
    insights: InsightsSummaryDto? = null,
    onLoadBlockedUsers: () -> Unit = {},
    onUnblockUser: (String, String) -> Unit = { _, _ -> },
    onLoadInsights: () -> Unit = {},
    onRequestVerification: (String, String) -> Unit = { _, _ -> },
    onDeactivateAccount: (String) -> Unit = {}
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val versionDisplay = remember(context) {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            "v${info.versionName ?: "1.0.0"} ($code)"
        }.getOrDefault("v1.0.0 (1)")
    }
    var legalDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showBlockedDialog by remember { mutableStateOf(false) }
    var showVerifyDialog by remember { mutableStateOf(false) }
    var showInsightsDialog by remember { mutableStateOf(false) }
    var showDeactivateDialog by remember { mutableStateOf(false) }
    var verifyTier by remember { mutableStateOf("starter_99") }
    var verifyNote by remember { mutableStateOf("") }
    var deactivateReason by remember { mutableStateOf("Just need a break") }

    if (showBlockedDialog) {
        AlertDialog(
            onDismissRequest = { showBlockedDialog = false },
            title = { Text("Blocked Accounts", fontWeight = FontWeight.Bold) },
            text = {
                if (blockedUsers.isEmpty()) {
                    Text("You haven't blocked anyone.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        blockedUsers.forEach { b ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    UserAvatar(imageUrl = b.avatarUrl, fallbackName = b.fullName, size = 34.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text("@${b.username}", fontWeight = FontWeight.SemiBold)
                                }
                                TextButton(onClick = { onUnblockUser(b.id, b.fullName) }) {
                                    Text("Unblock")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBlockedDialog = false }) { Text(strings.closeBtn) }
            }
        )
    }

    if (showInsightsDialog) {
        AlertDialog(
            onDismissRequest = { showInsightsDialog = false },
            title = { Text("Creator Insights", fontWeight = FontWeight.Bold) },
            text = {
                val ins = insights ?: InsightsSummaryDto()
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Estimated Reach: ${ins.estimatedReach} accounts", fontWeight = FontWeight.Bold)
                    Text("Total Posts: ${ins.postsCount}  ·  Reels: ${ins.reelsCount}")
                    Text("Total Likes: ${ins.totalLikes}  ·  Comments: ${ins.totalComments}")
                    Text("Followers: ${ins.followersCount}  ·  Close Friends: ${ins.closeFriendsCount}")
                    HorizontalDivider()
                    Text(
                        text = "Tip: Post 3 Reels per week during 7–9 PM IST for higher community reach.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showInsightsDialog = false }) { Text(strings.closeBtn) }
            }
        )
    }

    if (showVerifyDialog) {
        AlertDialog(
            onDismissRequest = { showVerifyDialog = false },
            title = { Text("Verification & Creator Pro", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Request a free creator review for Blue Checkmark or Pro Creator Badge:")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = verifyTier == "starter_99",
                            onClick = { verifyTier = "starter_99" },
                            label = { Text("Blue Tick") }
                        )
                        FilterChip(
                            selected = verifyTier == "creator_699",
                            onClick = { verifyTier = "creator_699" },
                            label = { Text("Creator PRO") }
                        )
                    }
                    OutlinedTextField(
                        value = verifyNote,
                        onValueChange = { verifyNote = it },
                        label = { Text("Why verify? (e.g. Creator / Brand)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onRequestVerification(verifyTier, verifyNote)
                    verifyNote = ""
                    showVerifyDialog = false
                }) { Text("Submit Request") }
            },
            dismissButton = {
                TextButton(onClick = { showVerifyDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showDeactivateDialog) {
        AlertDialog(
            onDismissRequest = { showDeactivateDialog = false },
            title = { Text("Temporarily Deactivate", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Your profile will pause until you log back in.")
                    OutlinedTextField(
                        value = deactivateReason,
                        onValueChange = { deactivateReason = it },
                        label = { Text("Reason") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        showDeactivateDialog = false
                        onDeactivateAccount(deactivateReason)
                    }
                ) { Text("Deactivate & Log Out") }
            },
            dismissButton = {
                TextButton(onClick = { showDeactivateDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    legalDialog?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { legalDialog = null },
            title = { Text(title, fontWeight = FontWeight.Bold) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(body, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                TextButton(onClick = { legalDialog = null }) {
                    Text(strings.closeBtn)
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(strings.settingsTitle, fontWeight = FontWeight.Bold) },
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Text(
                text = strings.preferencesSection,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )

            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Language, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(strings.languageLabel, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = currentLanguage == lang,
                                onClick = { onLanguageChange(lang) },
                                label = { Text(lang.displayName) }
                            )
                        }
                    }
                }
            }

            Text(
                text = "Creator & Privacy",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )

            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onLoadInsights()
                                showInsightsDialog = true
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.BarChart, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text("Creator Insights Dashboard", fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showVerifyDialog = true }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Verified, contentDescription = null)
                            Spacer(Modifier.width(12.dp))
                            Text("Verification & Pro Badge", fontWeight = FontWeight.SemiBold)
                        }
                        VerifiedBadge(isVerified = user.isVerified, verifiedTier = user.verifiedTier)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onLoadBlockedUsers()
                                showBlockedDialog = true
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Block, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text("Blocked Accounts", fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showDeactivateDialog = true }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PauseCircleOutline, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Privacy & Deactivation", fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (user.isPrivate) "Private Account ON" else "Public Account",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Text(
                text = strings.connectionSection,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )

            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Storage, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(strings.connectionSection, fontWeight = FontWeight.SemiBold)
                    }
                    BackendConfigFields(
                        backendMode = backendMode,
                        baseUrl = currentBaseUrl,
                        firebaseConfig = firebaseConfig,
                        isFirebaseBundled = isFirebaseBundled,
                        onSave = onBackendSave
                    )
                }
            }

            Text(
                text = strings.aboutSection,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold
            )

            ElevatedCard(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.elevatedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                legalDialog = strings.termsOfServiceTitle to strings.termsOfServiceContent
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Description, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text(strings.termsOfServiceTitle, fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                legalDialog = strings.privacyPolicyTitle to strings.privacyPolicyContent
                            }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.PrivacyTip, contentDescription = null)
                        Spacer(Modifier.width(12.dp))
                        Text(strings.privacyPolicyTitle, fontWeight = FontWeight.SemiBold)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Info, contentDescription = null)
                            Spacer(Modifier.width(12.dp))
                            Text(strings.appVersionLabel, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            text = versionDisplay,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            OutlinedButton(
                onClick = onLogoutClick,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(strings.logout, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}
