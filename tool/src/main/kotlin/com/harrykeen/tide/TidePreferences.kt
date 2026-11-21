package com.harrykeen.tide

import androidx.datastore.preferences.core.stringPreferencesKey

internal object TidePreferences {
    /** "m" or "ft". */
    val HEIGHT_UNIT = stringPreferencesKey("height_unit")

    /** Id of the gauge last chosen from the phone's location (see [TideGauge.id]). */
    val GAUGE_ID = stringPreferencesKey("gauge_key")
}
