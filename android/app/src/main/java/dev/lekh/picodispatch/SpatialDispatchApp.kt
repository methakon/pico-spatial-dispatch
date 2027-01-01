package dev.lekh.picodispatch

import android.app.Application
import com.pico.spatial.core.SpatialApp
import dev.lekh.picodispatch.core.SpatialDispatchEngine

/**
 * Application entry point for the PICO OS 6 Spatial SDK module.
 *
 * NOTE: This module is excluded from default JVM/CI builds because the
 * `com.pico.spatial:*` artifacts live in PICO's vendor Maven repositories
 * provisioned by `pico-cli project configure`.
 */
class SpatialDispatchApp : Application() {
    val engine: SpatialDispatchEngine by lazy { SpatialDispatchEngine() }

    override fun onCreate() {
        super.onCreate()
        SpatialApp.init(this)
    }
}
