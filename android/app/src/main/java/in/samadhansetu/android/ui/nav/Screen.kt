package `in`.samadhansetu.android.ui.nav

/** All Compose Navigation destinations (all referenced routes are registered in AppNavGraph). */
sealed class Screen(val route: String) {
    object Login               : Screen("login")
    object LodgeGrievance      : Screen("lodge")
    object MyComplaints        : Screen("my_complaints")
    object ComplaintDetail     : Screen("complaint/{id}") {
        fun withId(id: String) = "complaint/$id"
    }
    object CommunityFeed       : Screen("feed")
    object NodalQueue          : Screen("nodal_queue")
    object InspectorDesk       : Screen("inspector_desk")
    object TeamDesk            : Screen("team_desk")
    object SupervisorDesk      : Screen("supervisor_desk")
    object AdminDashboard      : Screen("admin_dashboard")
    object AdminComplaints     : Screen("admin_complaints")
    object AdminDirectory      : Screen("admin_directory")
    object Notifications       : Screen("notifications")
    object Settings            : Screen("settings")
}
