package `in`.samadhansetu.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.data.prefs.AppPreferences
import `in`.samadhansetu.android.ui.components.CivicBridgeEmblem
import `in`.samadhansetu.android.ui.components.OfflineBanner
import `in`.samadhansetu.android.ui.components.RoleBottomBar
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.i18n.stringsForLanguage
import `in`.samadhansetu.android.ui.nav.AppNavGraph
import `in`.samadhansetu.android.ui.nav.Screen
import `in`.samadhansetu.android.ui.nav.roleStartDestination
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.theme.SamadhanSetuTheme
import `in`.samadhansetu.android.ui.viewmodels.AuthViewModel
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.LocationViewModel
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import `in`.samadhansetu.android.util.NotificationHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull

private data class HydratedLaunchConfig(
    val role: String?,
    val token: String?,
    val baseUrl: String,
    val language: String,
    val theme: String,
)

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = AppPreferences(applicationContext)

        setContent {
            // Asynchronous non-blocking hydration eliminates main-thread disk I/O jank on cold launch
            var launchConfig by remember { mutableStateOf<HydratedLaunchConfig?>(null) }

            LaunchedEffect(Unit) {
                val r = prefs.role.firstOrNull()
                val t = prefs.token.firstOrNull()
                val u = prefs.baseUrl.first()
                val l = prefs.language.first()
                val th = prefs.theme.first()
                RetrofitClient.configure(newBaseUrl = u, token = t)
                launchConfig = HydratedLaunchConfig(r, t, u, l, th)
            }

            val hydrated = launchConfig
            if (hydrated == null) {
                SamadhanSetuTheme(darkTheme = isSystemInDarkTheme()) {
                    val c = LocalSamadhanColors.current
                    Box(
                        modifier = Modifier.fillMaxSize().background(c.bgPage),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            CivicBridgeEmblem(size = 64.dp)
                            CircularProgressIndicator(strokeWidth = 2.dp, color = c.primary)
                        }
                    }
                }
                return@setContent
            }

            val startDest = remember(hydrated) {
                if (!hydrated.token.isNullOrBlank() && !hydrated.role.isNullOrBlank()) {
                    roleStartDestination(hydrated.role)
                } else {
                    Screen.Login.route
                }
            }

            val themePref by prefs.theme.collectAsState(initial = hydrated.theme)
            val langPref  by prefs.language.collectAsState(initial = hydrated.language)
            val role      by prefs.role.collectAsState(initial = hydrated.role)
            val isOnline  = rememberNetworkOnlineState()

            val darkTheme = when (themePref) {
                "dark"  -> true
                "light" -> false
                else    -> isSystemInDarkTheme()
            }

            CompositionLocalProvider(LocalStrings provides stringsForLanguage(langPref)) {
                SamadhanSetuTheme(darkTheme = darkTheme) {
                    val appContext          = LocalContext.current.applicationContext
                    val lifecycleOwner      = LocalLifecycleOwner.current
                    val navController       = rememberNavController()
                    val authViewModel       : AuthViewModel = viewModel(factory = AuthViewModel.Factory(prefs))
                    val complaintViewModel  : ComplaintViewModel = viewModel()
                    val locationViewModel   : LocationViewModel = viewModel()
                    val workspacesViewModel : RoleWorkspacesViewModel = viewModel()
                    val unreadCount by complaintViewModel.unreadCount.collectAsState()
                    var previousUnread by remember { mutableIntStateOf(-1) }

                    // Redirect back to Login automatically on 401 session expiry
                    LaunchedEffect(Unit) {
                        RetrofitClient.unauthorizedEvents.collect {
                            authViewModel.clearLocalSession()
                            navController.navigate(Screen.Login.route) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }

                    // Battery-friendly lifecycle-aware notification sync (no background polling loops)
                    DisposableEffect(lifecycleOwner, role) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME && !role.isNullOrBlank()) {
                                complaintViewModel.refreshUnreadCount()
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }

                    // Post lightweight local Android alert when new stage notifications arrive
                    LaunchedEffect(unreadCount, role) {
                        if (role.isNullOrBlank()) {
                            previousUnread = -1
                            return@LaunchedEffect
                        }
                        if (previousUnread >= 0 && unreadCount > previousUnread) {
                            val diff = unreadCount - previousUnread
                            NotificationHelper.showStageUpdateAlert(
                                context = appContext,
                                title   = "Samadhan Setu — Grievance Update",
                                body    = if (diff == 1) {
                                    "You have 1 new stage update on your grievance. Tap to view details."
                                } else {
                                    "You have $diff new grievance stage updates. Tap to view details."
                                },
                            )
                        }
                        previousUnread = unreadCount
                    }

                    Scaffold(
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        bottomBar = {
                            RoleBottomBar(
                                navController = navController,
                                role          = role,
                                unreadCount   = unreadCount,
                            )
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(bottom = innerPadding.calculateBottomPadding())
                        ) {
                            if (!isOnline) {
                                OfflineBanner()
                            }
                            AppNavGraph(
                                navController       = navController,
                                startDestination    = startDest,
                                activeRole          = role,
                                authViewModel       = authViewModel,
                                complaintViewModel  = complaintViewModel,
                                locationViewModel   = locationViewModel,
                                workspacesViewModel = workspacesViewModel,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberNetworkOnlineState(): Boolean {
    val context = LocalContext.current
    val cm = remember(context) {
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    }

    fun checkConnected(): Boolean {
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    var isOnline by remember { mutableStateOf(checkConnected()) }

    DisposableEffect(cm) {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { isOnline = true }
            override fun onLost(network: Network) { isOnline = checkConnected() }
        }
        runCatching { cm.registerDefaultNetworkCallback(callback) }
        onDispose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }

    return isOnline
}
