package dev.lekh.picodispatch

import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import dev.lekh.picodispatch.core.SpatialDispatchEngine
import dev.lekh.picodispatch.ui.DispatchCommandBoard

/** Must match `pico.spatial.windowcontainer.id` in AndroidManifest.xml. */
const val WINDOW_CONTAINER_DEFAULT_ID = "SpatialDispatchWindowContainer"

private val sharedEngine = SpatialDispatchEngine()

fun mainApp(scope: SpatialAppScope) = with(scope) {
    DefaultWindowContainer {
        PicoTheme {
            DispatchCommandBoard(
                engine = sharedEngine,
                modifier = Modifier.windowConstraints(
                    minWidth = 1024.dp,
                    minHeight = 640.dp,
                    maxWidth = 1920.dp,
                    maxHeight = 1080.dp,
                ),
            )
        }
    }
}
