package com.cinebook.mobile.data.model

data class ApiErrorDto(
    val code: String,
    val message: String,
    val fieldErrors: Map<String, String>? = null,
)

data class PageDto<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Long,
)

data class IdentityDto(
    val userId: Int,
    val username: String,
    val roles: List<String>,
)

data class CsrfDto(val headerName: String, val token: String) {
    override fun toString() = "CsrfDto(headerName=$headerName, token=[redacted])"
}
