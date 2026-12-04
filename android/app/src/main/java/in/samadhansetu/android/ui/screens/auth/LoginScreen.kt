package `in`.samadhansetu.android.ui.screens.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import `in`.samadhansetu.android.BuildConfig
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.ui.components.CivicBridgeEmblem
import `in`.samadhansetu.android.ui.components.FlatGovCard
import `in`.samadhansetu.android.ui.components.TricolorTopAccent
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.theme.TabularMonoStyle
import `in`.samadhansetu.android.ui.viewmodels.AuthState
import `in`.samadhansetu.android.ui.viewmodels.AuthViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LoginScreen(
    authViewModel: AuthViewModel,
    onLoginSuccess: (role: String) -> Unit,
) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by authViewModel.state.collectAsState()
    val currentLang by authViewModel.language.collectAsState(initial = "en")
    val currentTheme by authViewModel.theme.collectAsState(initial = "system")
    val savedBaseUrl by authViewModel.baseUrl.collectAsState(initial = RetrofitClient.defaultBaseUrl())
    val serverTestMsg by authViewModel.serverTestMessage.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isRegisterMode by remember { mutableStateOf(false) }
    var name           by remember { mutableStateOf("") }
    var email          by remember { mutableStateOf("") }
    var phone          by remember { mutableStateOf("") }
    var password       by remember { mutableStateOf("") }
    var showPw         by remember { mutableStateOf(false) }
    var showServerBox  by remember { mutableStateOf(false) }
    var urlInput       by remember(savedBaseUrl) { mutableStateOf(savedBaseUrl) }
    var googleError    by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state) {
        if (state is AuthState.Success) {
            onLoginSuccess((state as AuthState.Success).role)
            authViewModel.resetState()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.bgPage)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        TricolorTopAccent()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ─── Quick Language & Theme Controls ──────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("en" to "EN", "hi" to "हिं", "mr" to "मरा").forEach { (code, label) ->
                        FilterChip(
                            selected = currentLang == code,
                            onClick  = { authViewModel.setLanguage(code) },
                            label    = { Text(label, style = MaterialTheme.typography.labelSmall) },
                        )
                    }
                }
                IconButton(
                    onClick = {
                        val next = if (c.isDark) "light" else "dark"
                        authViewModel.setTheme(next)
                    },
                    modifier = Modifier.defaultMinSize(44.dp, 44.dp),
                ) {
                    Icon(
                        if (c.isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                        contentDescription = s.themeMode,
                        tint = c.primary,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            CivicBridgeEmblem(size = 64.dp)
            Spacer(Modifier.height(12.dp))
            Text(
                text  = s.appTitle,
                style = MaterialTheme.typography.headlineLarge,
                color = c.primary,
            )
            Text(
                text  = s.appSubtitle,
                style = MaterialTheme.typography.bodySmall,
                color = c.textMuted,
            )
            Spacer(Modifier.height(22.dp))

            // ─── Sign In / Register Mode Switch ───────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(false to s.signIn, true to s.register).forEach { (reg, label) ->
                    val selected = isRegisterMode == reg
                    Surface(
                        onClick = { isRegisterMode = reg; authViewModel.resetState() },
                        shape   = RoundedCornerShape(8.dp),
                        color   = if (selected) c.primary else c.bgCard,
                        border  = BorderStroke(1.dp, if (selected) c.primary else c.border),
                        modifier = Modifier.weight(1f).height(44.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text       = label,
                                style      = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color      = if (selected) c.primaryInk else c.textSecondary,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            FlatGovCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (isRegisterMode) {
                        OutlinedTextField(
                            value         = name,
                            onValueChange = { name = it },
                            label         = { Text(s.fullName) },
                            singleLine    = true,
                            modifier      = Modifier.fillMaxWidth(),
                        )
                    }

                    OutlinedTextField(
                        value           = email,
                        onValueChange   = { email = it },
                        label           = { Text(s.email) },
                        singleLine      = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier        = Modifier.fillMaxWidth(),
                    )

                    if (isRegisterMode) {
                        OutlinedTextField(
                            value           = phone,
                            onValueChange   = { phone = it },
                            label           = { Text(s.phoneOptional) },
                            singleLine      = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            modifier        = Modifier.fillMaxWidth(),
                        )
                    }

                    OutlinedTextField(
                        value                = password,
                        onValueChange        = { password = it },
                        label                = { Text(s.password) },
                        supportingText       = if (isRegisterMode) {{ Text(s.passwordMinHint) }} else null,
                        singleLine           = true,
                        visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions      = KeyboardOptions(keyboardType = KeyboardType.Password),
                        trailingIcon         = {
                            IconButton(onClick = { showPw = !showPw }) {
                                Icon(
                                    if (showPw) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (state is AuthState.Error) {
                        Text(
                            text  = (state as AuthState.Error).message,
                            color = c.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    val canSubmit = email.isNotBlank() && password.isNotBlank() &&
                        (!isRegisterMode || (name.isNotBlank() && password.length >= 8))

                    Button(
                        onClick = {
                            if (showServerBox && urlInput.isNotBlank() &&
                                urlInput.trim().trimEnd('/') != savedBaseUrl.trim().trimEnd('/')
                            ) {
                                authViewModel.updateBaseUrl(urlInput, testAfter = false)
                            }
                            if (isRegisterMode) authViewModel.register(name, email, phone, password)
                            else authViewModel.login(email, password)
                        },
                        enabled  = canSubmit && state !is AuthState.Loading,
                        shape    = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        if (state is AuthState.Loading) {
                            CircularProgressIndicator(
                                modifier    = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color       = c.primaryInk,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(if (isRegisterMode) s.registering else s.signingIn)
                        } else {
                            Text(if (isRegisterMode) s.register else s.signIn)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HorizontalDivider(Modifier.weight(1f), color = c.border)
                        Text("OR", style = MaterialTheme.typography.labelSmall, color = c.textMuted)
                        HorizontalDivider(Modifier.weight(1f), color = c.border)
                    }

                    OutlinedButton(
                        onClick = {
                            googleError = null
                            val webClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID
                            if (webClientId.isBlank()) {
                                googleError = "Set GOOGLE_WEB_CLIENT_ID in gradle.properties (or GOOGLE_CLIENT_ID env) to enable Google Sign-In."
                                return@OutlinedButton
                            }
                            scope.launch {
                                try {
                                    val googleIdOption = GetGoogleIdOption.Builder()
                                        .setFilterByAuthorizedAccounts(false)
                                        .setServerClientId(webClientId)
                                        .build()
                                    val req = GetCredentialRequest.Builder()
                                        .addCredentialOption(googleIdOption)
                                        .build()
                                    val result = CredentialManager.create(context).getCredential(context, req)
                                    val cred = result.credential
                                    if (cred is CustomCredential &&
                                        cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                    ) {
                                        val tokenCred = GoogleIdTokenCredential.createFrom(cred.data)
                                        authViewModel.loginWithGoogle(tokenCred.idToken)
                                    } else {
                                        googleError = "Unexpected Google credential type."
                                    }
                                } catch (e: Exception) {
                                    googleError = e.localizedMessage ?: "Google Sign-In cancelled."
                                }
                            }
                        },
                        enabled  = state !is AuthState.Loading,
                        shape    = RoundedCornerShape(8.dp),
                        border   = BorderStroke(1.dp, c.borderMid),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp), tint = c.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(s.continueWithGoogle, color = c.textPrimary)
                    }

                    googleError?.let { msg ->
                        Text(text = msg, color = c.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // ─── Optional Server Endpoint Configurator ────────────────────────
            TextButton(onClick = { showServerBox = !showServerBox }) {
                Icon(Icons.Default.Dns, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(s.serverSettings, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(4.dp))
                Icon(
                    if (showServerBox) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
            }

            AnimatedVisibility(visible = showServerBox) {
                FlatGovCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value         = urlInput,
                            onValueChange = { urlInput = it },
                            label         = { Text(s.apiBaseUrl) },
                            singleLine    = true,
                            textStyle     = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
                            modifier      = Modifier.fillMaxWidth(),
                        )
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
                                        urlInput = target
                                        authViewModel.updateBaseUrl(target, testAfter = true)
                                    },
                                    label = { Text(chipLabel, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = { authViewModel.updateBaseUrl(urlInput, testAfter = true) },
                                shape   = RoundedCornerShape(8.dp),
                            ) {
                                Text(s.testConnection)
                            }
                            if (!serverTestMsg.isNullOrBlank()) {
                                Text(
                                    text  = serverTestMsg!!,
                                    style = MaterialTheme.typography.bodySmall.merge(TabularMonoStyle),
                                    color = if (serverTestMsg!!.startsWith("OK")) c.indiaGreen else c.textMuted,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
