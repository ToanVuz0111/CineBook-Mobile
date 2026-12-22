package com.cinebook.mobile.navigation

import androidx.compose.foundation.layout.*
import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.cinebook.mobile.R
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.di.AppContainer
import com.cinebook.mobile.ui.components.*
import com.cinebook.mobile.ui.auth.*
import com.cinebook.mobile.ui.profile.*
import com.cinebook.mobile.ui.home.HomeRoute
import com.cinebook.mobile.ui.movie.MovieDetailRoute
import com.cinebook.mobile.ui.showtime.ShowtimeRoute
import com.cinebook.mobile.ui.booking.*
import com.cinebook.mobile.ui.tickets.MyTicketsScreen
import com.cinebook.mobile.ui.tickets.TicketsViewModel
import com.cinebook.mobile.ui.tickets.TicketDetailScreen
import com.cinebook.mobile.ui.tickets.TicketDetailViewModel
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
        val entry = nav.currentBackStackEntryAsState().value
        val current = Destination.entries.find { it.route == entry?.destination?.route }
        val checkoutModel = if (current == Destination.Checkout && customer != null) {
            bookingModel(nav, requireNotNull(entry), container)
        } else null
        val ticketModel = if (current == Destination.Ticket && customer != null &&
            (entry?.arguments?.getInt("bookingId") ?: 0) > 0) {
            ticketDetailModel(requireNotNull(entry), container)
        } else null
        val back: () -> Unit = {
            if (entry == nav.currentBackStackEntry &&
                ticketModel?.state?.value?.canNavigateBack != false &&
                checkoutModel?.state?.value?.submission?.allowsBack() != false) {
                nav.navigateUp()
            }
        }
        DisposableEffect(nav) {
            onDispose {
                if (container.auth.identity.value?.userId != customer?.userId) {
                    tabs.keys.forEach { nav.clearBackStack(it.route) }
                    nav.popBackStack(nav.graph.id, inclusive = true)
                }
            }
        }
        var showModes by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val snackbar = remember { SnackbarHostState() }
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
            CineBookTopAppBar(current?.title ?: "CineBook",
                backEnabled = ticketModel?.state?.collectAsStateWithLifecycle()?.value?.canNavigateBack != false &&
                    checkoutModel?.state?.collectAsStateWithLifecycle()?.value?.submission?.allowsBack() != false,
                onBack = if (current != null && current !in tabs) back else null) {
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
                            if (entry != nav.currentBackStackEntry) return@NavigationBarItem
                            if (tab.customerOnly && customer == null) {
                                nav.navigate(Destination.Login.route) { launchSingleTop = true }
                            } else if (tab == Destination.Home) {
                                nav.popBackStack(Destination.Home.route, inclusive = false, saveState = true)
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
                            val argument = args.firstOrNull()?.name
                            val id = argument?.let { destinationEntry.arguments?.getInt(it) } ?: 0
                            if (argument != null && id <= 0) {
                                InvalidLink()
                                return@Gate
                            }
                            fun open(target: Destination, selected: Int) {
                                if (selected > 0 && nav.currentBackStackEntry == destinationEntry) {
                                    nav.navigate(target.withId(selected)) { launchSingleTop = true }
                                }
                            }
                            when (dest) {
                                Destination.Home -> HomeRoute(container.movieRepository,
                                    onMovieSelected = { open(Destination.Movie, it) })
                                Destination.Movie -> MovieDetailRoute(id, container.movieRepository,
                                    onShowtimes = { open(Destination.Showtimes, it) }, onBack = back)
                                Destination.Showtimes -> ShowtimeRoute(id, container.movieRepository,
                                    container.showtimeRepository, onSelectShowtime = { selected ->
                                        if (selected > 0 && nav.currentBackStackEntry == destinationEntry) {
                                            nav.navigate(BookingFlow.start(selected)) { launchSingleTop = true }
                                        }
                                    }, onBack = back)
                                Destination.Success -> {
                                    val model = viewModel<BookingSuccessViewModel>(factory = viewModelFactory {
                                        initializer { BookingSuccessViewModel(destinationEntry.savedStateHandle, container.bookingRepository) }
                                    })
                                    val state by model.state.collectAsStateWithLifecycle()
                                    BookingSuccessScreen(state, model::retry, { open(Destination.Ticket, it) }) {
                                        nav.navigate(Destination.Tickets.route) {
                                            popUpTo(Destination.Home.route)
                                            launchSingleTop = true
                                        }
                                    }
                                }
                                Destination.Tickets -> {
                                    val model = viewModel<TicketsViewModel>(factory = viewModelFactory {
                                        initializer { TicketsViewModel(destinationEntry.savedStateHandle, container.bookingRepository) }
                                    })
                                    val state by model.state.collectAsStateWithLifecycle()
                                    // The first load belongs to the ViewModel. Re-read even a restored tab.
                                    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                                        val handle = destinationEntry.savedStateHandle
                                        if (handle.get<Boolean>("historyVisited") == true) model.refresh()
                                        handle["historyVisited"] = true
                                    }
                                    MyTicketsScreen(state, model::setQuery, model::submitSearch, model::loadMore,
                                        model::refresh) { open(Destination.Ticket, it) }
                                }
                                Destination.Ticket -> {
                                    val model = ticketDetailModel(destinationEntry, container)
                                    val state by model.state.collectAsStateWithLifecycle()
                                    val leave = { if (destinationEntry == nav.currentBackStackEntry) back() }
                                    BackHandler(onBack = leave)
                                    TicketDetailScreen(state, leave, model::retryDetail, model::promptCancel,
                                        model::dismissCancel, model::confirmCancel, model::reconcileUnknownCancel)
                                }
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
                                Destination.Seats, Destination.Checkout -> error("Registered in BookingFlow")
                            }
                        }
                    }
                }
                navigation(startDestination = Destination.Seats.route, route = BookingFlow.route,
                    arguments = idArgument("showtimeId")) {
                    listOf(Destination.Seats, Destination.Checkout).forEach { dest ->
                        composable(dest.route) { child ->
                            Gate(dest, customer != null, onLogin = {
                                nav.navigate(Destination.Login.route) { popUpTo(Destination.Home.route); launchSingleTop = true }
                            }) {
                                val model = bookingModel(nav, child, container)
                                if (model == null) {
                                    InvalidLink()
                                    return@Gate
                                }
                                val state by model.state.collectAsStateWithLifecycle()
                                if (dest == Destination.Seats) {
                                    SeatSelectionScreen(state, model::toggleSeat, model::refreshInventory) {
                                        if (nav.currentBackStackEntry == child) nav.navigate(Destination.Checkout.route)
                                    }
                                } else {
                                    val backToSeats: () -> Unit = {
                                        if (nav.currentBackStackEntry == child && model.state.value.submission.allowsBack()) nav.popBackStack()
                                    }
                                    BackHandler(onBack = backToSeats)
                                    CheckoutScreen(state, model::setPaymentOutcome, model::submitBooking,
                                        model::reconcileUnknownOutcome, backToSeats) { bookingId ->
                                        if (bookingId > 0 && nav.currentBackStackEntry == child) {
                                            nav.navigate(Destination.Success.withId(bookingId)) {
                                                popUpTo(BookingFlow.route) { inclusive = true }
                                                launchSingleTop = true
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ticketDetailModel(entry: NavBackStackEntry, container: AppContainer): TicketDetailViewModel =
    viewModel(viewModelStoreOwner = entry, factory = viewModelFactory {
        initializer { TicketDetailViewModel(entry.savedStateHandle, container.bookingRepository) }
    })

@Composable
private fun Gate(dest: Destination, customer: Boolean, onLogin: () -> Unit, content: @Composable () -> Unit) {
    if (dest.customerOnly && !customer) LaunchedEffect(Unit) { onLogin() } else content()
}

@Composable
private fun InvalidLink() = EmptyContent("Invalid link", "Go back and select an item again.")

@Composable
private fun bookingModel(nav: NavHostController, child: NavBackStackEntry, container: AppContainer): BookingViewModel? {
    val parent = remember(child) { nav.getBackStackEntry(BookingFlow.route) }
    if ((parent.arguments?.getInt("showtimeId") ?: 0) <= 0) return null
    return viewModel(viewModelStoreOwner = parent, factory = viewModelFactory {
        initializer { BookingViewModel(parent.savedStateHandle, container.bookingRepository) }
    })
}

private fun BookingSubmissionState.allowsBack() = when (this) {
    BookingSubmissionState.Ready, is BookingSubmissionState.Rejected -> true
    else -> false
}
