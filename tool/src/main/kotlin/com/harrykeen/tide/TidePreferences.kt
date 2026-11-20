package com.harrykeen.tide

import androidx.datastore.preferences.core.stringPreferencesKey

internal object TidePreferences {
    /** "m" or "ft". */
    val HEIGHT_UNIT = stringPreferencesKey("height_unit")
}
