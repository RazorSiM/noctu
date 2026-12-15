package wtf.raz.noctu

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import wtf.raz.noctu.ui.NoctuApp
import wtf.raz.noctu.ui.reader.LocalVolumeKeyDispatcher
import wtf.raz.noctu.ui.reader.VolumeKeyDispatcher

/** Single activity hosting Noctu's edge-to-edge OLED Compose root. */
class MainActivity : ComponentActivity() {
    private val volumeKeyDispatcher = VolumeKeyDispatcher()
    private val incomingEpubUri = MutableStateFlow<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        extractEpubUri(intent)?.let { incomingEpubUri.value = it }
        val container = (application as NoctuApplication).container
        setContent {
            val pendingUri by incomingEpubUri.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalVolumeKeyDispatcher provides volumeKeyDispatcher) {
                NoctuApp(
                    container = container,
                    incomingEpubUri = pendingUri,
                    onConsumeIncomingUri = { incomingEpubUri.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractEpubUri(intent)?.let { incomingEpubUri.value = it }
    }

    private fun extractEpubUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            else -> null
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
