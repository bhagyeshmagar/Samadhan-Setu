package `in`.samadhansetu.android

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.rememberNavController
import `in`.samadhansetu.android.data.api.RetrofitClient
import `in`.samadhansetu.android.data.prefs.AppPreferences
import `in`.samadhansetu.android.ui.components.OfflineBanner
import `in`.samadhansetu.android.ui.components.RoleBottomBar
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.i18n.stringsForLanguage
import `in`.samadhansetu.android.ui.nav.AppNavGraph
import `in`.samadhansetu.android.ui.nav.Screen
import `in`.samadhansetu.android.ui.nav.roleStartDestination
import `in`.samadhansetu.android.ui.theme.SamadhanSetuTheme
import `in`.samadhansetu.android.ui.viewmodels.AuthViewModel
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.LocationViewModel
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.runBlocking

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = AppPreferences(applicationContext)

        // Hydrate base URL, JWT, and role synchronously on cold launch so initial
        // network requests carry the saved token and target the configured server.
        val (savedRole, savedToken, savedBaseUrl, savedLang, savedTheme) = runBlocking {
            val r = prefs.role.firstOrNull()
            val t = prefs.token.firstOrNull()
            val u = prefs.baseUrl.first()
            val l = prefs.language.first()
            val th = prefs.theme.first()
            Tuple5(r, t, u, l, th)
        }
        RetrofitClient.configure(newBaseUrl = savedBaseUrl, token = savedToken)

        val startDest = if (!savedToken.isNullOrBlank() && !savedRole.isNullOrBlank()) {
            roleStartDestination(savedRole)
        } else {
            Screen.Login.route
        }

        setContent {
            val themePref by prefs.theme.collectAsState(initial = savedTheme)
            val langPref  by prefs.language.collectAsState(initial = savedLang)
            val role      by prefs.role.collectAsState(initial = savedRole)
            val isOnline  = rememberNetworkOnlineState()

            val darkTheme = when (themePref) {
                "dark"  -> true
                "light" -> false
                else    -> isSystemInDarkTheme()
            }

            CompositionLocalProvider(LocalStrings provides stringsForLanguage(langPref)) {
                SamadhanSetuTheme(darkTheme = darkTheme) {
                    val navController       = rememberNavController()
                    val authViewModel       : AuthViewModel = viewModel(factory = AuthViewModel.Factory(prefs))
                    val complaintViewModel  : ComplaintViewModel = viewModel()
                    val locationViewModel   : LocationViewModel = viewModel()
                    val workspacesViewModel : RoleWorkspacesViewModel = viewModel()
                    val unreadCount by complaintViewModel.unreadCount.collectAsState()

                    // Redirect back to Login automatically on 401 session expiry
                    LaunchedEffect(Unit) {
                        RetrofitClient.unauthorizedEvents.collect {
                            authViewModel.clearLocalSession()
                            navController.navigate(Screen.Login.route) {
                                popUpTo(0) { inclusive = true }
                            }
                        }
                    }

                    // Poll unread badge when signed in
                    LaunchedEffect(role) {
                        if (!role.isNullOrBlank()) {
                            complaintViewModel.refreshUnreadCount()
                        }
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

private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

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
