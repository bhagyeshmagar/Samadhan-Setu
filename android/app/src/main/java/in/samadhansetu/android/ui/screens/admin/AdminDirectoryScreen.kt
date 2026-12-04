package `in`.samadhansetu.android.ui.screens.admin

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import `in`.samadhansetu.android.data.model.DepartmentResponse
import `in`.samadhansetu.android.ui.components.*
import `in`.samadhansetu.android.ui.i18n.LocalStrings
import `in`.samadhansetu.android.ui.theme.LocalSamadhanColors
import `in`.samadhansetu.android.ui.viewmodels.RoleWorkspacesViewModel
import `in`.samadhansetu.android.ui.viewmodels.UiResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminDirectoryScreen(vm: RoleWorkspacesViewModel) {
    val c = LocalSamadhanColors.current
    val s = LocalStrings.current
    val state by vm.adminDirectoryState.collectAsState()
    val busy by vm.busy.collectAsState()
    val feedback by vm.feedback.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    var tabIdx by remember { mutableIntStateOf(0) }
    var showCreateOfficer by remember { mutableStateOf(false) }
    var showCreateDepartment by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.loadAdminDirectory() }

    LaunchedEffect(feedback) {
        val msg = feedback ?: return@LaunchedEffect
        snackbar.showSnackbar(msg)
        vm.clearFeedback()
    }

    val departments = (state as? UiResource.Success)?.data?.departments.orEmpty()

    Scaffold(
        containerColor      = c.bgPage,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost        = { SnackbarHost(snackbar) },
        topBar = {
            SamadhanTopBar(
                title     = s.tabDirectory,
                onRefresh = { vm.loadAdminDirectory() },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    if (tabIdx == 0) showCreateOfficer = true else showCreateDepartment = true
                },
                containerColor = c.primary,
                contentColor   = c.primaryInk,
                icon           = { Icon(Icons.Default.Add, contentDescription = null) },
                text           = { Text(if (tabIdx == 0) s.addOfficer else s.addDepartment) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TabRow(selectedTabIndex = tabIdx, containerColor = c.bgHeader) {
                Tab(selected = tabIdx == 0, onClick = { tabIdx = 0 }, text = { Text(s.officers) })
                Tab(selected = tabIdx == 1, onClick = { tabIdx = 1 }, text = { Text(s.departments) })
            }

            PullToRefreshBox(
                isRefreshing = state is UiResource.Loading || busy,
                onRefresh    = { vm.loadAdminDirectory() },
                modifier     = Modifier.fillMaxSize(),
            ) {
                when (val res = state) {
                    is UiResource.Error -> ErrorBannerWithRetry(res.message) { vm.loadAdminDirectory() }
                    is UiResource.Success -> {
                        if (tabIdx == 0) {
                            LazyColumn(
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 84.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(res.data.officers, key = { it.id }) { off ->
                                    FlatGovCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(off.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                            StatusPill(if (off.isActive) "active" else "inactive")
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        ZeroPillMetaLine(
                                            listOfNotNull(
                                                off.employeeId,
                                                off.departmentName,
                                                off.designation,
                                                "Resolved ${off.totalResolved}",
                                            )
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 84.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(res.data.departments, key = { it.id }) { dept ->
                                    FlatGovCard {
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(dept.name, style = MaterialTheme.typography.titleMedium, color = c.textPrimary)
                                            StatusPill(if (dept.isActive) "active" else "inactive")
                                        }
                                        Spacer(Modifier.height(4.dp))
                                        ZeroPillMetaLine(listOfNotNull(dept.code, dept.contactEmail, dept.contactPhone))
                                    }
                                }
                            }
                        }
                    }
                    else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }

    if (showCreateDepartment) {
        CreateDepartmentDialog(
            onDismiss = { showCreateDepartment = false },
            onCreate  = { name, code, desc, email, phone ->
                vm.createDepartment(name, code, desc, email, phone)
                showCreateDepartment = false
            },
        )
    }

    if (showCreateOfficer) {
        CreateOfficerDialog(
            departments = departments,
            onDismiss   = { showCreateOfficer = false },
            onCreate    = { name, email, password, phone, deptId, empId, desig ->
                vm.createOfficer(name, email, password, phone, deptId, empId, desig)
                showCreateOfficer = false
            },
        )
    }
}

@Composable
private fun CreateDepartmentDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, code: String, description: String?, email: String?, phone: String?) -> Unit,
) {
    val s = LocalStrings.current
    var name  by remember { mutableStateOf("") }
    var code  by remember { mutableStateOf("") }
    var desc  by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.addDepartment) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Department Name") }, singleLine = true)
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Code (e.g. WATER)") }, singleLine = true)
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text(s.description) }, maxLines = 2)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(s.email) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(s.phoneOptional) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && code.isNotBlank(),
                onClick = { onCreate(name, code, desc, email, phone) },
            ) { Text(s.addDepartment) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        },
    )
}

@Composable
private fun CreateOfficerDialog(
    departments: List<DepartmentResponse>,
    onDismiss: () -> Unit,
    onCreate: (name: String, email: String, password: String, phone: String?, deptId: String, empId: String, desig: String?) -> Unit,
) {
    val s = LocalStrings.current
    var name     by remember { mutableStateOf("") }
    var email    by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var phone    by remember { mutableStateOf("") }
    var empId    by remember { mutableStateOf("") }
    var desig    by remember { mutableStateOf("") }
    var deptId   by remember(departments) { mutableStateOf(departments.firstOrNull()?.id.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.addOfficer) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(s.fullName) }, singleLine = true)
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text(s.email) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("${s.password} (min 8)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                OutlinedTextField(value = empId, onValueChange = { empId = it }, label = { Text("Employee ID") }, singleLine = true)
                OutlinedTextField(value = desig, onValueChange = { desig = it }, label = { Text("Designation") }, singleLine = true)
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text(s.phoneOptional) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
                if (departments.isNotEmpty()) {
                    Text(s.departments, style = MaterialTheme.typography.labelSmall)
                    departments.forEach { d ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = deptId == d.id, onClick = { deptId = d.id })
                            Text("${d.name} (${d.code})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && email.isNotBlank() && password.length >= 8 && empId.isNotBlank() && deptId.isNotBlank(),
                onClick = { onCreate(name, email, password, phone, deptId, empId, desig) },
            ) { Text(s.addOfficer) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        },
    )
}
