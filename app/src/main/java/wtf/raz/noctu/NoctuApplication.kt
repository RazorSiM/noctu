package wtf.raz.noctu

import android.app.Application

/** Application entrypoint holding the root manual dependency container. */
class NoctuApplication : Application() {
    val container: AppContainer by lazy { AppContainer(applicationContext) }
}
