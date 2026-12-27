package app.transportes.lisboa

import android.app.Application
import app.transportes.lisboa.data.LineCatalog
import app.transportes.lisboa.data.LocationProvider
import app.transportes.lisboa.data.SavedStore
import app.transportes.lisboa.data.SavedSync
import app.transportes.lisboa.data.SearchOptionsStore
import app.transportes.lisboa.data.TimetableStore
import app.transportes.lisboa.data.TransitousApi
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.maplibre.android.MapLibre

class TransportesApp : Application() {
    val api by lazy { TransitousApi() }
    val location by lazy { LocationProvider(this) }
    val saved by lazy { SavedStore(File(filesDir, "guardados.json")) }
    val sync by lazy { SavedSync(this, saved, CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
    val timetables by lazy { TimetableStore(File(filesDir, "horarios")) }
    val lines by lazy { LineCatalog { assets.open("linhas.json").use { it.readBytes().decodeToString() } } }
    val searchOptions by lazy { SearchOptionsStore(getSharedPreferences("pesquisa", MODE_PRIVATE)) }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
    }
}
