package com.harrykeen.tide

import java.io.File

/** The bundled gauge catalogue, read from the module's assets (unit tests run from tool/). */
internal object TestCatalog {
    val gauges: List<TideGauge> by lazy {
        TideStations.parse(File("src/main/assets/${TideStations.ASSET}").readText())
    }
    val cascais: TideGauge get() = TideStations.default(gauges)
}
