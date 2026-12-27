package app.transportes.lisboa.data

import android.content.SharedPreferences
import androidx.core.content.edit

/** Escolhas que valem para todas as pesquisas de trajeto. Sem [operators], entram todos. */
data class SearchOptions(val operators: Set<Operator> = emptySet(), val lessWalking: Boolean = false) {
    fun allows(feed: String?): Boolean {
        val operator = Operator.entries.find { feed in it.feeds } ?: return false
        return operators.isEmpty() || operator in operators
    }

    /**
     * Alguém que ficou de fora usa os mesmos modos que os escolhidos (p. ex. Carris e Carris
     * Metropolitana). O Transitous só filtra por modo, por isso aí é preciso filtrar a resposta.
     */
    val sharesModes: Boolean
        get() = operators.isNotEmpty() && Operator.entries.any { other ->
            other !in operators && operators.any { it.modes.intersect(other.modes).isNotEmpty() }
        }
}

/** Fica à parte do que a pessoa guardou: são preferências deste telemóvel. */
class SearchOptionsStore(private val preferences: SharedPreferences) {
    fun load(): SearchOptions {
        val names = preferences.getStringSet(OPERATORS, null).orEmpty()
        return SearchOptions(
            operators = Operator.entries.filter { it.name in names }.toSet(),
            lessWalking = preferences.getBoolean(LESS_WALKING, false),
        )
    }

    fun save(options: SearchOptions) = preferences.edit {
        putStringSet(OPERATORS, options.operators.map { it.name }.toSet())
        putBoolean(LESS_WALKING, options.lessWalking)
    }

    private companion object {
        const val OPERATORS = "operadores"
        const val LESS_WALKING = "andar_menos"
    }
}
