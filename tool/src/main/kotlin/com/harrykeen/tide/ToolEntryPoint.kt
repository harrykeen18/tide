package com.harrykeen.tide

import android.util.Log
import com.thelightphone.sdk.EntryPoint
import com.thelightphone.sdk.LightEntryPoint
import com.thelightphone.sdk.shared.LightServerData
import kotlinx.coroutines.flow.StateFlow

/**
 * The Tides tool is entirely screen-driven and doesn't use push notifications,
 * so this entry point just exists to satisfy the SDK and log registration.
 */
@EntryPoint
object ToolEntryPoint : LightEntryPoint {
    override suspend fun onToolCreate(serverData: StateFlow<LightServerData?>) {
        serverData.collect {
            Log.d("Tides", "LightOS registration data: $it")
        }
    }

    override suspend fun onPushNotification(data: ByteArray) {
        // No push notifications in this tool.
    }
}
