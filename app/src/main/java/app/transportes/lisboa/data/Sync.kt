package app.transportes.lisboa.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

enum class SyncError { UNREADABLE, NO_ACCESS, FAILED }

data class SyncState(
    /** Nome do ficheiro ligado; nulo quando não há sincronização. */
    val file: String? = null,
    val running: Boolean = false,
    val last: Instant? = null,
    val error: SyncError? = null,
)

/**
 * Mantém os guardados iguais aos de um ficheiro escolhido pela pessoa, por exemplo no Google Drive.
 * Quem leva o ficheiro de um telemóvel para o outro é a app da nuvem; aqui só se lê, junta e escreve.
 */
class SavedSync(private val context: Context, private val store: SavedStore, private val scope: CoroutineScope) {
    private val preferences = context.getSharedPreferences("sincronizacao", Context.MODE_PRIVATE)
    private val resolver = context.contentResolver
    private val mutex = Mutex()
    private var waiting: Job? = null

    private var uri: Uri? = preferences.getString("uri", null)?.let(Uri::parse)

    private val _state = MutableStateFlow(
        SyncState(
            file = uri?.let { preferences.getString("nome", null) ?: "" },
            last = preferences.getLong("ultima", 0).takeIf { it > 0 }?.let(Instant::ofEpochMilli),
        ),
    )
    val state: StateFlow<SyncState> = _state.asStateFlow()

    /** Liga a [chosen]. O que lá estiver junta-se ao que já está no telemóvel. */
    fun link(chosen: Uri) {
        scope.launch {
            mutex.withLock {
                release()
                try {
                    resolver.takePersistableUriPermission(chosen, ACCESS)
                } catch (_: SecurityException) {
                    // Há apps de ficheiros que não dão acesso permanente; mais vale dizê-lo já.
                    _state.value = SyncState(error = SyncError.NO_ACCESS)
                    return@launch
                }
                uri = chosen
                val name = withContext(Dispatchers.IO) { nameOf(chosen) }
                preferences.edit().putString("uri", chosen.toString()).putString("nome", name).remove("ultima").apply()
                _state.value = SyncState(file = name)
            }
            sync()
        }
    }

    /** Deixa de sincronizar. Não apaga nada, nem no telemóvel nem no ficheiro. */
    fun unlink() {
        scope.launch {
            mutex.withLock {
                release()
                _state.value = SyncState()
            }
        }
    }

    private fun release() {
        waiting?.cancel()
        uri?.let {
            try {
                resolver.releasePersistableUriPermission(it, ACCESS)
            } catch (_: SecurityException) {
                // Já não havia acesso.
            }
        }
        uri = null
        preferences.edit().clear().apply()
    }

    /** Ao abrir a app: só se já passou um bocado desde a última vez. */
    fun syncIfStale() {
        val last = _state.value.last
        if (last == null || last.plusSeconds(60) < Instant.now()) syncSoon(0)
    }

    /** Espera um pouco, para juntar várias alterações seguidas num só envio. */
    fun syncSoon(milliseconds: Long = 2_000) {
        if (uri == null) return
        waiting?.cancel()
        waiting = scope.launch {
            delay(milliseconds)
            // Noutra tarefa, para uma alteração seguinte não cancelar uma escrita a meio.
            scope.launch { sync() }
        }
    }

    private suspend fun sync() = mutex.withLock {
        val target = uri ?: return@withLock
        _state.update { it.copy(running = true) }
        val error = try {
            val remote = withContext(Dispatchers.IO) { read(target) }
            val merged = store.mergeWith(remote ?: SavedContents())
            if (merged != remote) withContext(Dispatchers.IO) { write(target, merged.toJson()) }
            null
        } catch (_: SerializationException) {
            SyncError.UNREADABLE
        } catch (_: SecurityException) {
            SyncError.NO_ACCESS
        } catch (_: FileNotFoundException) {
            SyncError.NO_ACCESS
        } catch (_: IOException) {
            SyncError.FAILED
        } catch (_: RuntimeException) {
            // As apps de nuvem passam os seus próprios erros através do Android.
            SyncError.FAILED
        }
        val now = Instant.now()
        if (error == null) preferences.edit().putLong("ultima", now.toEpochMilli()).apply()
        _state.update { it.copy(running = false, error = error, last = if (error == null) now else it.last) }
    }

    /** Nulo se o ficheiro estiver vazio, como acabado de criar. */
    private fun read(source: Uri): SavedContents? {
        // Pede à app da nuvem a versão mais recente; as que não sabem fazê-lo ignoram o pedido.
        resolver.refresh(source, null, null)
        val stream = resolver.openInputStream(source) ?: throw IOException("Sem conteúdo")
        val text = stream.use { it.readBytes().decodeToString() }
        return if (text.isBlank()) null else parseSaved(text)
    }

    private fun write(target: Uri, text: String) {
        val stream = resolver.openOutputStream(target, "wt") ?: throw IOException("Não aceita escrita")
        stream.use { it.write(text.encodeToByteArray()) }
    }

    private fun nameOf(file: Uri): String = try {
        resolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    } catch (_: RuntimeException) {
        null
    }.orEmpty()

    companion object {
        const val FILE_NAME = "transportes-guardados.json"
        private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    }
}
