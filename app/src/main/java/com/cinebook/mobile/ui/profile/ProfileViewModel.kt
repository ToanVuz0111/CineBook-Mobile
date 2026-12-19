package com.cinebook.mobile.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.cinebook.mobile.data.local.PreferencesRepository
import com.cinebook.mobile.data.local.ThemeMode
import com.cinebook.mobile.data.remote.NetworkFailure
import com.cinebook.mobile.data.remote.WebOnlyAccount
import com.cinebook.mobile.data.repository.AuthRepository
import com.cinebook.mobile.ui.auth.userMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

data class ProfileState(val loading: Boolean = false, val error: String? = null)

class ProfileViewModel(private val auth: AuthRepository, private val preferences: PreferencesRepository) : ViewModel() {
    private val mutable = MutableStateFlow(ProfileState())
    val state = mutable.asStateFlow()
    val identity = auth.identity

    init { refresh() }

    fun refresh() = request(false)
    fun logout() = request(true)

    private fun request(signOut: Boolean) = viewModelScope.launch {
        if (mutable.value.loading) return@launch
        mutable.value = ProfileState(loading = true)
        try {
            if (signOut) auth.logout() else auth.me()
            mutable.value = ProfileState()
        } catch (failure: NetworkFailure) {
            val message = failure.error.userMessage()
            mutable.value = ProfileState(error = if (signOut)
                "Sign-out was not confirmed. $message Retry to check your session." else message)
        } catch (failure: WebOnlyAccount) {
            mutable.value = ProfileState(error = "This account uses CineBook on the web.")
        }
    }

    fun appearance(mode: ThemeMode) = viewModelScope.launch {
        try { preferences.setTheme(mode) } catch (failure: IOException) {
            mutable.value = ProfileState(error = "Could not save appearance.")
        }
    }
}
