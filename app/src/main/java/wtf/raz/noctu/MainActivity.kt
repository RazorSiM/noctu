package wtf.raz.noctu

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import wtf.raz.noctu.ui.NoctuApp
import wtf.raz.noctu.ui.reader.LocalVolumeKeyDispatcher
import wtf.raz.noctu.ui.reader.VolumeKeyDispatcher

/** Single portrait activity hosting Noctu's edge-to-edge OLED Compose root. */
class MainActivity : ComponentActivity() {
    private val volumeKeyDispatcher = VolumeKeyDispatcher()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        val container = (application as NoctuApplication).container
        setContent {
            CompositionLocalProvider(LocalVolumeKeyDispatcher provides volumeKeyDispatcher) {
                NoctuApp(container = container)
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> if (volumeKeyDispatcher.dispatch(isVolumeDown = true)) return true
            KeyEvent.KEYCODE_VOLUME_UP -> if (volumeKeyDispatcher.dispatch(isVolumeDown = false)) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) &&
            volumeKeyDispatcher.isActive
        ) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }
}
