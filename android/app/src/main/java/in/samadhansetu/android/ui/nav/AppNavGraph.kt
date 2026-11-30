package `in`.samadhansetu.android.ui.nav

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import `in`.samadhansetu.android.data.model.AppRoles
import `in`.samadhansetu.android.ui.screens.admin.AdminComplaintsScreen
import `in`.samadhansetu.android.ui.screens.admin.AdminDashboardScreen
import `in`.samadhansetu.android.ui.screens.admin.AdminDirectoryScreen
import `in`.samadhansetu.android.ui.screens.auth.LoginScreen
import `in`.samadhansetu.android.ui.screens.citizen.CommunityFeedScreen
import `in`.samadhansetu.android.ui.screens.citizen.ComplaintDetailScreen
import `in`.samadhansetu.android.ui.screens.citizen.LodgeGrievanceScreen
import `in`.samadhansetu.android.ui.screens.citizen.MyComplaintsScreen
import `in`.samadhansetu.android.ui.screens.common.NotificationsScreen
import `in`.samadhansetu.android.ui.screens.common.SettingsScreen
import `in`.samadhansetu.android.ui.screens.workflow.InspectorWorkspaceScreen
import `in`.samadhansetu.android.ui.screens.workflow.NodalQueueScreen
import `in`.samadhansetu.android.ui.screens.workflow.SupervisorWorkspaceScreen
import `in`.samadhansetu.android.ui.screens.workflow.TeamWorkspaceScreen
import `in`.samadhansetu.android.ui.viewmodels.AuthViewModel
import `in`.samadhansetu.android.ui.viewmodels.ComplaintViewModel
import `in`.samadhansetu.android.ui.viewmodels.LocationViewModel
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel

@Composable
fun AppNavGraph(
    navController: NavHostController,
    startDestination: String,
    activeRole: String?,
    authViewModel: AuthViewModel,
    complaintViewModel: ComplaintViewModel,
    locationViewModel: LocationViewModel,
    workspacesViewModel: RoleWorkspacesViewModel,
) {
    val openDetail: (String) -> Unit = { id ->
        navController.navigate(Screen.ComplaintDetail.withId(id))
    }

    NavHost(
        navController    = navController,
        startDestination = startDestination,
    ) {
        composable(Screen.Login.route) {
            LoginScreen(
                authViewModel  = authViewModel,
                onLoginSuccess = { role ->
                    val dest = roleStartDestination(role)
                    navController.navigate(dest) {
                        popUpTo(Screen.Login.route) { inclusive = true }
                    }
                },
            )
        }

        // ─── Citizen ──────────────────────────────────────────────────────────
        composable(Screen.LodgeGrievance.route) {
            LodgeGrievanceScreen(
                complaintViewModel = complaintViewModel,
                locationViewModel  = locationViewModel,
                onSubmitted        = { createdId ->
                    navController.navigate(Screen.MyComplaints.route) {
                        launchSingleTop = true
                    }
                    navController.navigate(Screen.ComplaintDetail.withId(createdId))
                },
            )
        }

        composable(Screen.MyComplaints.route) {
            MyComplaintsScreen(
                complaintViewModel = complaintViewModel,
                onComplaintClick   = openDetail,
            )
        }

        composable(Screen.CommunityFeed.route) {
            CommunityFeedScreen(
                complaintViewModel = complaintViewModel,
                onComplaintClick   = openDetail,
            )
        }

        composable(
            route     = Screen.ComplaintDetail.route,
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { backStack ->
            val id = backStack.arguments?.getString("id") ?: return@composable
            ComplaintDetailScreen(
                complaintId        = id,
                complaintViewModel = complaintViewModel,
                onBack             = { navController.popBackStack() },
            )
        }

        // ─── Officer / Nodal / Inspector / Team / Supervisor ──────────────────
        composable(Screen.NodalQueue.route) {
            NodalQueueScreen(
                role             = activeRole ?: AppRoles.NODAL_OFFICER,
                vm               = workspacesViewModel,
                onComplaintClick = openDetail,
            )
        }

        composable(Screen.InspectorDesk.route) {
            InspectorWorkspaceScreen(
                vm                = workspacesViewModel,
                locationViewModel = locationViewModel,
            )
        }

        composable(Screen.TeamDesk.route) {
            TeamWorkspaceScreen(
                vm                = workspacesViewModel,
                locationViewModel = locationViewModel,
            )
        }

        composable(Screen.SupervisorDesk.route) {
            SupervisorWorkspaceScreen(
                vm               = workspacesViewModel,
                onComplaintClick = openDetail,
            )
        }

        // ─── Admin ────────────────────────────────────────────────────────────
        composable(Screen.AdminDashboard.route) {
            AdminDashboardScreen(vm = workspacesViewModel)
        }

        composable(Screen.AdminComplaints.route) {
            AdminComplaintsScreen(
                vm               = workspacesViewModel,
                onComplaintClick = openDetail,
            )
        }

        composable(Screen.AdminDirectory.route) {
            AdminDirectoryScreen(vm = workspacesViewModel)
        }

        // ─── Common: Notifications & Settings ─────────────────────────────────
        composable(Screen.Notifications.route) {
            NotificationsScreen(
                complaintViewModel = complaintViewModel,
                onComplaintClick   = openDetail,
            )
        }

        composable(Screen.Settings.route) {
            SettingsScreen(
                authViewModel = authViewModel,
                onLoggedOut   = {
                    navController.navigate(Screen.Login.route) {
                        popUpTo(0) { inclusive = true }
                    }
                },
            )
        }
    }
}

/** Map all 8 backend roles to their landing workspace (matches frontend/src/lib/roleRouting.js). */
fun roleStartDestination(role: String?): String = when (AppRoles.normalize(role)) {
    AppRoles.CITIZEN            -> Screen.LodgeGrievance.route
    AppRoles.NODAL_OFFICER,
    AppRoles.OFFICER            -> Screen.NodalQueue.route
    AppRoles.INSPECTION_OFFICER -> Screen.InspectorDesk.route
    AppRoles.TEAM_LEAD          -> Screen.TeamDesk.route
    AppRoles.SUPERVISOR         -> Screen.SupervisorDesk.route
    AppRoles.ADMIN,
    AppRoles.SUPER_ADMIN        -> Screen.AdminDashboard.route
    else                        -> Screen.Login.route
}
