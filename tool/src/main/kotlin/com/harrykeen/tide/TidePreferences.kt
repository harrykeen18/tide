package com.harrykeen.tide

import androidx.datastore.preferences.core.stringPreferencesKey

internal object TidePreferences {
    /** Full StoredTides window, serialized as JSON. */
    val TIDES_JSON = stringPreferencesKey("tides_json")

    /** "m" or "ft". */
    val HEIGHT_UNIT = stringPreferencesKey("height_unit")
}
