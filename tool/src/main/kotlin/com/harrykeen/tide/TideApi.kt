package com.harrykeen.tide

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

private const val WORLD_TIDES_BASE = "https://www.worldtides.info/api/v3"

/** Curve resolution: one sample every 30 minutes (48 points/day). */
private const val STEP_SECONDS = 1800

@Serializable
internal data class WorldTidesResponse(
    val status: Int = 200,
    val error: String? = null,
    val extremes: List<WtExtreme> = emptyList(),
    val heights: List<WtHeight> = emptyList(),
)

@Serializable
internal data class WtExtreme(
    val dt: Long,
    val height: Double,
    val type: String = "",
)

@Serializable
internal data class WtHeight(
    val dt: Long,
    val height: Double,
)

internal class WorldTidesException(message: String) : Exception(message)

internal class TideApi {
    private val json = Json { ignoreUnknownKeys = true }

    private val client = HttpClient(OkHttp) {
        install(ContentNegotiation) {
            json(json)
        }
    }

    /**
     * Fetch one window of tide data. A single call returns both the dense
     * height series (the curve) and the high/low extremes (the labels), which
     * is why WorldTides suits this tool — one request covers the whole day.
     *
     * [windowStartEpoch] is the unix timestamp of local midnight; the window
     * runs for [windowLengthSeconds] (86,400 for a midnight-to-midnight day).
     */
    suspend fun fetchTides(
        stationName: String,
        latitude: Double,
        longitude: Double,
        windowStartEpoch: Long,
        windowLengthSeconds: Long,
    ): Result<StoredTides> = runCatching {
        val url = buildString {
            append(WORLD_TIDES_BASE)
            append("?heights&extremes")
            append("&lat=").append(latitude)
            append("&lon=").append(longitude)
            append("&start=").append(windowStartEpoch)
            // Fetch one extra step so the series reaches the window's end edge.
            append("&length=").append(windowLengthSeconds + STEP_SECONDS)
            append("&step=").append(STEP_SECONDS)
            append("&datum=LAT")
            append("&key=").append(TideSecrets.WORLD_TIDES_API_KEY)
        }

        val response = client.get(url)
        if (!response.status.isSuccess()) {
            val body = response.bodyAsText().take(500)
            throw WorldTidesException("Tide HTTP ${response.status.value}: $body")
        }

        val payload: WorldTidesResponse = response.body()
        if (payload.status != 200) {
            throw WorldTidesException(payload.error ?: "WorldTides status ${payload.status}")
        }

        val windowEnd = windowStartEpoch + windowLengthSeconds
        val extremes = payload.extremes
            .filter { it.dt in windowStartEpoch..windowEnd }
            .map { TideExtreme(it.dt, it.height, it.type.toTideType()) }
        val points = payload.heights
            .filter { it.dt in windowStartEpoch..windowEnd }
            .map { TidePoint(it.dt, it.height) }
            .sortedBy { it.epochSeconds }

        if (points.isEmpty() && extremes.isEmpty()) {
            throw WorldTidesException("No tide data for this location.")
        }

        StoredTides(
            stationName = stationName,
            latitude = latitude,
            longitude = longitude,
            fetchedAtEpoch = System.currentTimeMillis() / 1000,
            windowStartEpoch = windowStartEpoch,
            windowEndEpoch = windowEnd,
            extremes = extremes,
            points = points,
        )
    }

    fun close() {
        client.close()
    }
}

private fun String.toTideType(): TideType =
    if (equals("High", ignoreCase = true)) TideType.High else TideType.Low
