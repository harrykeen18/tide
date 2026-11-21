package com.harrykeen.tide

import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

internal object TidePreferences {
    /** "m" or "ft". */
    val HEIGHT_UNIT = stringPreferencesKey("height_unit")

    /** UHSLC id of the gauge last chosen from the phone's location. */
    val GAUGE_ID = intPreferencesKey("gauge_id")
}
