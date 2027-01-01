package dev.lekh.picodispatch.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import dev.lekh.picodispatch.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
