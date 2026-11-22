package com.harrykeen.tide

import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

internal object TidePreferences {
    /** "m" or "ft". */
    val HEIGHT_UNIT = stringPreferencesKey("height_unit")

    /** Id of the gauge last chosen from the phone's location (see [TideGauge.id]). */
    val GAUGE_ID = stringPreferencesKey("gauge_key")

    /** Set when the user pinned a gauge in the picker; location then doesn't switch it. */
    val PINNED_GAUGE_ID = stringPreferencesKey("pinned_gauge_key")

    /** The phone's last reported position, for listing nearby gauges. */
    val LAST_LATITUDE = doublePreferencesKey("last_latitude")
    val LAST_LONGITUDE = doublePreferencesKey("last_longitude")
}
