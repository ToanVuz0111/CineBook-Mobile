package com.cinebook.mobile.data.remote

import com.cinebook.mobile.data.model.ApiErrorDto

sealed interface NetworkError {
    data class Http(val status: Int, val body: ApiErrorDto?) : NetworkError
    data object Connection : NetworkError
    data object Timeout : NetworkError
    data object Unconfigured : NetworkError
    data object InvalidResponse : NetworkError
}
