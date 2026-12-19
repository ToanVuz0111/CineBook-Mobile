package com.cinebook.mobile.data

import com.cinebook.mobile.data.model.ApiErrorDto
import com.cinebook.mobile.data.model.IdentityDto
import com.cinebook.mobile.data.model.PageDto
import com.cinebook.mobile.di.AppContainer
import com.squareup.moshi.Types
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedDtosTest {
    private val moshi = AppContainer.createMoshi()

    @Test
    fun errorsSupportBothBackendEnvelopes() {
        val adapter = moshi.adapter(ApiErrorDto::class.java)
        val auth = adapter.fromJson("""{"code":"ACCESS_DENIED","message":"Access denied."}""")
        val cinema = adapter.fromJson(
            """{"code":"VALIDATION_ERROR","message":"Invalid","fieldErrors":{"title":"required"}}"""
        )
        assertNull(requireNotNull(auth).fieldErrors)
        assertEquals("required", requireNotNull(cinema).fieldErrors?.get("title"))
    }

    @Test
    fun typedPagesPreserveLargeCountsAndItemTypes() {
        val type = Types.newParameterizedType(PageDto::class.java, IdentityDto::class.java)
        val page = moshi.adapter<PageDto<IdentityDto>>(type).fromJson(
            """{"items":[{"userId":7,"username":"customer","roles":["CUSTOMER"]}],
                "page":0,"size":1,"totalElements":3000000000,"totalPages":3000000000}"""
        )
        requireNotNull(page)
        assertEquals(3_000_000_000L, page.totalPages)
        assertEquals(3_000_000_000L, page.totalElements)
        assertEquals(IdentityDto(7, "customer", listOf("CUSTOMER")), page.items.single())
    }
}
