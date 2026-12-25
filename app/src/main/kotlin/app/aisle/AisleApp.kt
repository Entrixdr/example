package app.aisle

import android.app.Application
import app.aisle.data.AppContainer

class AisleApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
