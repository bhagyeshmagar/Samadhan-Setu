package `in`.samadhansetu.android.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import `in`.samadhansetu.android.data.model.AppRoles
import `in`.samadhansetu.android.ui.i18n.AppStrings
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.nav.Screen
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors

data class BottomNavItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val badgeCount: Int = 0,
)

fun navItemsForRole(role: String?, s: AppStrings, unreadCount: Int): List<BottomNavItem> =
    when (AppRoles.normalize(role)) {
        AppRoles.CITIZEN -> listOf(
            BottomNavItem(Screen.LodgeGrievance.route, s.tabLodge,    Icons.Default.AddCircle),
            BottomNavItem(Screen.MyComplaints.route,   s.tabMyCases,  Icons.AutoMirrored.Filled.List),
            BottomNavItem(Screen.CommunityFeed.route,  s.tabFeed,     Icons.Default.Public),
            BottomNavItem(Screen.Notifications.route,  s.tabAlerts,   Icons.Default.Notifications, unreadCount),
            BottomNavItem(Screen.Settings.route,       s.tabSettings, Icons.Default.Settings),
        )
        AppRoles.NODAL_OFFICER, AppRoles.OFFICER -> listOf(
            BottomNavItem(Screen.NodalQueue.route,     s.tabQueue,    Icons.AutoMirrored.Filled.Assignment),
            BottomNavItem(Screen.Notifications.route,  s.tabAlerts,   Icons.Default.Notifications, unreadCount),
            BottomNavItem(Screen.Settings.route,       s.tabSettings, Icons.Default.Settings),
        )
        AppRoles.INSPECTION_OFFICER -> listOf(
            BottomNavItem(Screen.InspectorDesk.route,  s.tabInspect,  Icons.AutoMirrored.Filled.FactCheck),
            BottomNavItem(Screen.Notifications.route,  s.tabAlerts,   Icons.Default.Notifications, unreadCount),
            BottomNavItem(Screen.Settings.route,       s.tabSettings, Icons.Default.Settings),
        )
        AppRoles.TEAM_LEAD -> listOf(
            BottomNavItem(Screen.TeamDesk.route,       s.tabTasks,    Icons.Default.Build),
            BottomNavItem(Screen.Notifications.route,  s.tabAlerts,   Icons.Default.Notifications, unreadCount),
            BottomNavItem(Screen.Settings.route,       s.tabSettings, Icons.Default.Settings),
        )
        AppRoles.SUPERVISOR -> listOf(
            BottomNavItem(Screen.SupervisorDesk.route, s.tabAppeals,  Icons.Default.Gavel),
            BottomNavItem(Screen.Notifications.route,  s.tabAlerts,   Icons.Default.Notifications, unreadCount),
            BottomNavItem(Screen.Settings.route,       s.tabSettings, Icons.Default.Settings),
        )
        AppRoles.ADMIN, AppRoles.SUPER_ADMIN -> listOf(
            BottomNavItem(Screen.AdminDashboard.route, s.tabKpis,     Icons.Default.BarChart),
            BottomNavItem(Screen.AdminComplaints.route,s.tabIssues,   Icons.AutoMirrored.Filled.List),
            BottomNavItem(Screen.AdminDirectory.route, s.tabDirectory,Icons.Default.People),
            BottomNavItem(Screen.Notifications.route,  s.tabAlerts,   Icons.Default.Notifications, unreadCount),
            BottomNavItem(Screen.Settings.route,       s.tabSettings, Icons.Default.Settings),
        )
        else -> emptyList()
    }

@Composable
fun RoleBottomBar(
    navController: NavController,
    role: String?,
    unreadCount: Int = 0,
) {
    val s = LocalStrings.current
    val c = LocalSamadhanColors.current
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    if (currentRoute == Screen.Login.route) return
    val items = navItemsForRole(role, s, unreadCount)
    if (items.isEmpty()) return

    Column {
        HorizontalDivider(color = c.border, thickness = 1.dp)
        NavigationBar(
            containerColor = c.bgHeader,
            tonalElevation = 0.dp,
        ) {
            items.forEach { item ->
                val selected = currentRoute == item.route
                NavigationBarItem(
                    selected = selected,
                    colors   = NavigationBarItemDefaults.colors(
                        selectedIconColor   = c.primary,
                        selectedTextColor   = c.primary,
                        unselectedIconColor = c.textMuted,
                        unselectedTextColor = c.textMuted,
                        indicatorColor      = c.bgSection,
                    ),
                    onClick  = {
                        if (!selected) {
                            navController.navigate(item.route) {
                                popUpTo(navController.graph.startDestinationId) { saveState = true }
                                launchSingleTop = true
                                restoreState    = true
                            }
                        }
                    },
                    icon = {
                        if (item.badgeCount > 0) {
                            BadgedBox(badge = { Badge { Text(item.badgeCount.coerceAtMost(99).toString()) } }) {
                                Icon(item.icon, contentDescription = item.label)
                            }
                        } else {
                            Icon(item.icon, contentDescription = item.label)
                        }
                    },
                    label = {
                        Text(
                            item.label,
                            style    = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}
