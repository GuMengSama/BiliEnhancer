package com.bilibili.ad.comm.utils

import android.content.SharedPreferences

/** The host's ad location, with no coordinates when all three are null. */
class AdLocation(val lng: String?, val lat: String?, val ts: String?)

/** The ad module's location singleton: a location held in memory and coordinates saved in [prefs]. */
class LocationUtil(@JvmField val prefs: SharedPreferences?, @JvmField var held: AdLocation?) {
    fun getCacheLocation(): AdLocation = held ?: AdLocation(null, null, null)

    companion object {
        @JvmField var instance: LocationUtil? = null

        /** The host takes a Context; the module only needs it to be what was passed to `install`. */
        @JvmStatic fun getInstance(context: Any): LocationUtil = checkNotNull(instance)
    }
}
