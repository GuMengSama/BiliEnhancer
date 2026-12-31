package com.bilibili.pegasus.request

import com.bilibili.okretro.GeneralResponse
import com.bilibili.okretro.call.BiliCall
import com.bilibili.pegasus.data.base.PegasusResponse
import retrofit2.http.Query

/** The host's name for it is R8's. */
interface FeedApi {
    fun getSupplementIndexList(
        @Query("idx") idx: Long,
        @Query("pull") pull: Boolean,
        @Query("flush") flush: Int,
        @Query("banner_hash") bannerHash: String?,
        @Query("window_size_type") windowSizeType: Int,
        @Query("raw_window_size_type") rawWindowSizeType: Int,
        @Query("supplement_action") supplementAction: String,
    ): BiliCall<GeneralResponse<PegasusResponse>>
}
