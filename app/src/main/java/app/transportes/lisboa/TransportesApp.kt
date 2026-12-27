package app.transportes.lisboa

import android.app.Application
import app.transportes.lisboa.data.LocationProvider
import app.transportes.lisboa.data.TransitousApi
import org.maplibre.android.MapLibre

class TransportesApp : Application() {
    val api by lazy { TransitousApi() }
    val location by lazy { LocationProvider(this) }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
    }
}
