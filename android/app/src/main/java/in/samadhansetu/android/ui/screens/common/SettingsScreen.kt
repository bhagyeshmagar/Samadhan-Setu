package `in`.samadhansetu.android.ui.screens.common

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import `in`.samadhansetu.android.BuildConfig
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.ui.components.FlatGovCard
import `in`.samadhansetu.android.ui.components.SamadhanTopBar
import `in`.samadhansetu.android.ui.components.ZeroPillMetaLine
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.theme.TabularMonoStyle
import `in`.samadhansetu.android.ui.viewmodels.AuthViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    authViewModel: AuthViewModel,
    onLoggedOut: () -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val name by authViewModel.userName.collectAsState(initial = "")
    val email by authViewModel.userEmail.collectAsState(initial = "")
    val role by authViewModel.role.collectAsState(initial = "")
    val theme by authViewModel.theme.collectAsState(initial = "system")
    val lang by authViewModel.language.collectAsState(initial = "en")
    val baseUrl by authViewModel.baseUrl.collectAsState(initial = RetrofitClient.defaultBaseUrl())
    val serverMsg by authViewModel.serverTestMessage.collectAsState()

    var urlDraft by remember(baseUrl) { mutableStateOf(baseUrl) }

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar              = { SamadhanTopBar(title = s.settingsTitle) },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // ─── Profile Summary ──────────────────────────────────────────────
            FlatGovCard {
                Text(name ?: "User", style = MaterialTheme.typography.headlineMedium, color = c.textPrimary)
                Spacer(Modifier.height(4.dp))
                ZeroPillMetaLine(listOfNotNull(s.roleLabel(role), email))
            }

            // ─── Theme Selector ───────────────────────────────────────────────
            FlatGovCard {
                Text(s.themeMode, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("light" to s.themeLight, "dark" to s.themeDark, "system" to s.themeSystem).forEach { (key, lbl) ->
                        FilterChip(
                            selected = theme == key,
                            onClick  = { authViewModel.setTheme(key) },
                            label    = { Text(lbl, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
            }

            // ─── Trilingual Language Switcher ─────────────────────────────────
            FlatGovCard {
                Text(s.languageLabel, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("en" to "English", "hi" to "हिन्दी", "mr" to "मराठी").forEach { (code, lbl) ->
                        FilterChip(
                            selected = lang == code,
                            onClick  = { authViewModel.setLanguage(code) },
                            label    = { Text(lbl) },
                        )
                    }
                }
            }

            // ─── Backend Endpoint Configuration ───────────────────────────────
            FlatGovCard {
                Text(s.serverSettings, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value         = urlDraft,
                    onValueChange = { urlDraft = it },
                    label         = { Text(s.apiBaseUrl) },
                    singleLine    = true,
                    textStyle     = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
                    modifier      = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement   = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(
                        "Emulator 10.0.2.2" to "http://10.0.2.2:8000",
                        "USB 127.0.0.1"     to "http://127.0.0.1:8000",
                        "PC LAN"            to BuildConfig.LAN_API_BASE_URL,
                        "Cloud Default"     to BuildConfig.CLOUD_API_BASE_URL,
                    ).distinctBy { it.second }.forEach { (chipLabel, target) ->
                        AssistChip(
                            onClick = {
                                urlDraft = target
                                authViewModel.updateBaseUrl(target, testAfter = true)
                            },
                            label = { Text(chipLabel, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { authViewModel.updateBaseUrl(urlDraft, testAfter = true) }) {
                        Text(s.testConnection)
                    }
                    serverMsg?.let { msg ->
                        Text(
                            msg,
                            style    = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
                            color    = if (msg.startsWith("OK")) c.indiaGreen else c.textMuted,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }

            // ─── Sign Out ─────────────────────────────────────────────────────
            Button(
                onClick = {
                    authViewModel.logout()
                    onLoggedOut()
                },
                colors   = ButtonDefaults.buttonColors(containerColor = c.error, contentColor = c.primaryInk),
                shape    = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(s.signOut)
            }
        }
    }
}
