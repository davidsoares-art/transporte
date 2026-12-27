package app.transportes.lisboa

import android.app.Application
import app.transportes.lisboa.data.LocationProvider
import app.transportes.lisboa.data.SavedStore
import app.transportes.lisboa.data.SearchOptionsStore
import app.transportes.lisboa.data.TransitousApi
import java.io.File
import org.maplibre.android.MapLibre

class TransportesApp : Application() {
    val api by lazy { TransitousApi() }
    val location by lazy { LocationProvider(this) }
    val saved by lazy { SavedStore(File(filesDir, "guardados.json")) }
    val searchOptions by lazy { SearchOptionsStore(getSharedPreferences("pesquisa", MODE_PRIVATE)) }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
    }
}
