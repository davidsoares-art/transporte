package app.transportes.lisboa.data

data class PlanRequest(
    val from: Place,
    val to: Place,
    val time: TripTime,
    val options: SearchOptions,
    /** Máximo a pé até à primeira paragem e desde a última; nulo é o normal do serviço (15 min). */
    val walkLimitSeconds: Int? = null,
    val cursor: String? = null,
)

/** Pesquisa de trajetos com as opções da pessoa, repetindo o pedido quando a primeira resposta não serve. */
class TripSearch(private val fetch: suspend (PlanRequest) -> PlanPage) {
    suspend fun first(from: Place, to: Place, time: TripTime, options: SearchOptions): PlanPage {
        val request = PlanRequest(from, to, time, options)
        if (options.lessWalking) {
            // Sem paragens tão perto não vem nada; nesse caso serve a pesquisa normal.
            val near = fetch(request.copy(walkLimitSeconds = SHORT_WALK_SECONDS))
            if (near.itineraries.isNotEmpty()) return near
        }
        return follow(request, later = true)
    }

    /** A página seguinte (ou anterior) a [current], com o mesmo limite a pé: o cursor só vale para o mesmo pedido. */
    suspend fun more(
        from: Place, to: Place, time: TripTime, options: SearchOptions, current: PlanPage, later: Boolean,
    ): PlanPage {
        val cursor = current.cursor(later) ?: return current.copy(itineraries = emptyList())
        return follow(PlanRequest(from, to, time, options, current.walkLimitSeconds, cursor), later)
    }

    /** Se os operadores escolhidos não aparecem numa página, procura nas seguintes antes de desistir. */
    private suspend fun follow(request: PlanRequest, later: Boolean): PlanPage {
        val first = fetch(request)
        var page = first
        var extra = if (request.options.sharesModes) EXTRA_PAGES else 0
        while (page.itineraries.isEmpty() && extra-- > 0) {
            page = fetch(request.copy(cursor = page.cursor(later) ?: break))
        }
        // As páginas saltadas estavam vazias: para o outro lado continua-se a partir da primeira.
        return if (later) page.copy(direct = first.direct, previousCursor = first.previousCursor)
        else page.copy(direct = first.direct, nextCursor = first.nextCursor)
    }

    private fun PlanPage.cursor(later: Boolean) = if (later) nextCursor else previousCursor

    private companion object {
        const val SHORT_WALK_SECONDS = 300
        const val EXTRA_PAGES = 2
    }
}

/** A ordem da lista: a melhor hora ou, se a pessoa quer andar menos, o menor esforço. */
fun itineraryOrder(time: TripTime, options: SearchOptions): Comparator<Itinerary> {
    val byTime = if (time.arriveBy) {
        compareByDescending<Itinerary> { it.start }.thenBy { it.transfers }
    } else {
        compareBy({ it.end }, { it.transfers })
    }
    return if (options.lessWalking) compareBy<Itinerary> { it.effort(time) }.then(byTime) else byTime
}

/**
 * Em minutos: andar 1 minuto custa tanto como viajar 10, e esperar custa metade de viajar. Só com os
 * minutos a pé, um trajeto de 5 horas ficava à frente de outro de 50 minutos por 1 minuto a menos.
 */
private fun Itinerary.effort(time: TripTime): Double {
    val waiting = if (time.arriveBy) -end.epochSecond / 60.0 else start.epochSecond / 60.0
    return walkMinutes * 10 + durationMinutes + waiting / 2
}
