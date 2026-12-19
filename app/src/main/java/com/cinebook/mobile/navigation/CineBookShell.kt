package com.cinebook.mobile.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.cinebook.mobile.R
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.di.AppContainer
import com.cinebook.mobile.ui.components.*
import com.cinebook.mobile.ui.auth.*
import com.cinebook.mobile.ui.profile.*
import com.cinebook.mobile.ui.theme.CinemaSpacing
import kotlinx.coroutines.launch
import java.io.IOException

private val tabs = mapOf(Destination.Home to R.drawable.ic_home, Destination.Tickets to R.drawable.ic_ticket,
    Destination.Profile to R.drawable.ic_profile)
private fun idArgument(name: String) = listOf(navArgument(name) { type = NavType.IntType })

@Composable
fun CineBookShell(container: AppContainer, mode: ThemeMode) {
    val identity by container.auth.identity.collectAsStateWithLifecycle()
    val customer = identity?.takeIf { "CUSTOMER" in it.roles }
    // A different actor gets a new controller and new graph-scoped state.
    key(customer?.userId) {
        val nav = rememberNavController()
        val entry by nav.currentBackStackEntryAsState()
        val current = Destination.entries.find { it.route == entry?.destination?.route }
        var showModes by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
            CineBookTopAppBar(current?.title ?: "CineBook",
                onBack = if (current != null && current !in tabs) ({ nav.navigateUp(); Unit }) else null) {
                Box {
                    TextButton(onClick = { showModes = true }) { Text("Appearance") }
                    DropdownMenu(showModes, onDismissRequest = { showModes = false }) {
                        ThemeMode.entries.forEach { choice ->
                            DropdownMenuItem(text = { Text(choice.name) },
                                trailingIcon = { if (choice == mode) Text("✓") }, onClick = {
                                    showModes = false
                                    scope.launch {
                                        try { container.preferences.setTheme(choice) } catch (e: IOException) {
                                            snackbar.showSnackbar("Could not save appearance")
                                        }
                                    }
                                })
                        }
                    }
                }
            }
        }, bottomBar = {
            if (current in tabs) NavigationBar {
                tabs.forEach { (tab, icon) ->
                    NavigationBarItem(selected = tab == current, label = { Text(tab.title) },
                        icon = { Icon(painterResource(icon), contentDescription = null) },
                        onClick = {
                            if (tab.customerOnly && customer == null) {
                                nav.navigate(Destination.Login.route) { launchSingleTop = true }
                            } else nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        })
                }
            }
        }) { insets ->
            NavHost(nav, startDestination = Destination.Home.route, modifier = Modifier.padding(insets)) {
                Destination.entries.filter { it != Destination.Seats && it != Destination.Checkout }.forEach { dest ->
                    val args = when (dest) {
                        Destination.Movie, Destination.Showtimes -> idArgument("movieId")
                        Destination.Success, Destination.Ticket -> idArgument("bookingId")
                        else -> emptyList()
                    }
                    composable(dest.route, arguments = args) { destinationEntry ->
                        Gate(dest, customer != null, onLogin = {
                            nav.navigate(Destination.Login.route) { popUpTo(Destination.Home.route); launchSingleTop = true }
                        }) {
                            when (dest) {
                                Destination.Login -> {
                                    val model = viewModel<LoginViewModel>(factory = viewModelFactory {
                                        initializer { LoginViewModel(container.auth) }
                                    })
                                    val state by model.state.collectAsStateWithLifecycle()
                                    val registered by destinationEntry.savedStateHandle
                                        .getStateFlow("registered", false).collectAsStateWithLifecycle()
                                    LoginScreen(state, registered, model::login) {
                                        nav.navigate(Destination.Register.route) { launchSingleTop = true }
                                    }
                                }
                                Destination.Register -> {
                                    val model = viewModel<RegisterViewModel>(factory = viewModelFactory {
                                        initializer { RegisterViewModel(container.auth) }
                                    })
                                    val state by model.state.collectAsStateWithLifecycle()
                                    LaunchedEffect(state.complete) {
                                        if (state.complete) {
                                            nav.navigate(Destination.Login.route) {
                                                popUpTo(Destination.Home.route)
                                                launchSingleTop = true
                                            }
                                            nav.currentBackStackEntry?.savedStateHandle?.set("registered", true)
                                        }
                                    }
                                    RegisterScreen(state, model::register)
                                }
                                Destination.Profile -> {
                                    val model = viewModel<ProfileViewModel>(factory = viewModelFactory {
                                        initializer { ProfileViewModel(container.auth, container.preferences) }
                                    })
                                    val state by model.state.collectAsStateWithLifecycle()
                                    val actor by model.identity.collectAsStateWithLifecycle()
                                    ProfileScreen(state, actor, mode, model::appearance, model::refresh, model::logout)
                                }
                                else -> Placeholder(dest)
                            }
                        }
                    }
                }
                navigation(startDestination = Destination.Seats.route, route = BookingFlow.route,
                    arguments = idArgument("showtimeId")) {
                    listOf(Destination.Seats, Destination.Checkout).forEach { dest ->
                        composable(dest.route) {
                            Gate(dest, customer != null, onLogin = {
                                nav.navigate(Destination.Login.route) { popUpTo(Destination.Home.route); launchSingleTop = true }
                            }) { Placeholder(dest) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Gate(dest: Destination, customer: Boolean, onLogin: () -> Unit, content: @Composable () -> Unit) {
    if (dest.customerOnly && !customer) LaunchedEffect(Unit) { onLogin() } else content()
}

@Composable
private fun Placeholder(destination: Destination, actions: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(CinemaSpacing.screen),
        verticalArrangement = Arrangement.spacedBy(CinemaSpacing.group)) {
        EmptyContent(destination.title, "Development placeholder")
        actions()
    }
}
