package app.transportes.lisboa.map

import android.graphics.PointF
import android.graphics.RectF
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.transportes.lisboa.data.Bounds
import app.transportes.lisboa.data.Itinerary
import app.transportes.lisboa.data.LatLon
import app.transportes.lisboa.data.REGION
import app.transportes.lisboa.data.Stop
import app.transportes.lisboa.data.TransitMode
import app.transportes.lisboa.ui.Camera
import app.transportes.lisboa.ui.Focus
import app.transportes.lisboa.ui.MainViewModel.Companion.STOPS_MIN_ZOOM
import app.transportes.lisboa.ui.hex
import app.transportes.lisboa.ui.lineHex
import com.google.gson.JsonObject
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.interpolate
import org.maplibre.android.style.expressions.Expression.linear
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.neq
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.zoom
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import org.maplibre.android.geometry.LatLng as MapLatLng

private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

private const val STATIONS = "stations"
private const val STOPS = "stops"
private const val ROUTE = "route"
private const val ROUTE_STOPS = "route-stops"
private const val PINS = "pins"

data class Pin(val position: LatLon, val color: String)

/** Zona do ecrã tapada por outros elementos, em pixels, para enquadrar o trajeto no que sobra. */
data class Covered(val top: Int, val bottom: Int)

@Composable
fun TransitMap(
    initialCamera: Camera,
    stations: List<Stop>,
    stops: List<Stop>,
    pins: List<Pin>,
    itinerary: Itinerary?,
    focus: Focus?,
    covered: Covered,
    reloadKey: Int,
    onCameraIdle: (Camera, Bounds) -> Unit,
    onStopTap: (Stop) -> Unit,
    onLongPress: (LatLon) -> Unit,
    onLoadFailed: () -> Unit,
    onLoaded: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }

    val currentStations by rememberUpdatedState(stations)
    val currentStops by rememberUpdatedState(stops)
    val currentOnIdle by rememberUpdatedState(onCameraIdle)
    val currentOnStopTap by rememberUpdatedState(onStopTap)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    val currentOnFailed by rememberUpdatedState(onLoadFailed)
    val currentOnLoaded by rememberUpdatedState(onLoaded)

    val mapView = remember {
        val options = MapLibreMapOptions.createFromAttributes(context)
            .camera(
                CameraPosition.Builder()
                    .target(initialCamera.center.toMap())
                    .zoom(initialCamera.zoom)
                    .build(),
            )
            .compassEnabled(false)
            .logoEnabled(false)
            .attributionGravity(Gravity.BOTTOM or Gravity.END)
        MapView(context, options).apply {
            onCreate(null)
            addOnDidFailLoadingMapListener { currentOnFailed() }
            getMapAsync { ready ->
                ready.setMinZoomPreference(8.5)
                ready.setLatLngBoundsForCameraTarget(REGION.toMap())
                ready.uiSettings.isRotateGesturesEnabled = false
                ready.uiSettings.isTiltGesturesEnabled = false
                ready.addOnCameraIdleListener { ready.reportIdle(currentOnIdle) }
                ready.addOnMapClickListener { point ->
                    val id = ready.stopIdAt(ready.projection.toScreenLocation(point), density.density * 18)
                    val tapped = currentStops.find { it.id == id } ?: currentStations.find { it.id == id }
                    tapped?.let { currentOnStopTap(it) }
                    tapped != null
                }
                ready.addOnMapLongClickListener { point ->
                    val position = LatLon(point.latitude, point.longitude)
                    if (position in REGION) currentOnLongPress(position)
                    true
                }
                map = ready
            }
        }
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, mapView) {
        var started = false
        var resumed = false
        fun pause() { if (resumed) { mapView.onPause(); resumed = false } }
        fun stop() { if (started) { mapView.onStop(); started = false } }
        // O observador recebe logo os eventos já passados, por isso apanha sempre START e RESUME.
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { mapView.onStart(); started = true }
                Lifecycle.Event.ON_RESUME -> { mapView.onResume(); resumed = true }
                Lifecycle.Event.ON_PAUSE -> pause()
                Lifecycle.Event.ON_STOP -> stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            pause()
            stop()
            mapView.onDestroy()
        }
    }

    AndroidView(factory = { mapView }, modifier = modifier)

    LaunchedEffect(map, reloadKey) {
        map?.setStyle(Style.Builder().fromUri(STYLE_URL)) { loaded ->
            loaded.addAppLayers()
            style = loaded
            currentOnLoaded()
            map?.reportIdle(currentOnIdle)
        }
    }

    LaunchedEffect(style, stations) { style?.setFeatures(STATIONS, stations.map { it.toFeature() }) }
    LaunchedEffect(style, stops) {
        // As estações já vêm agrupadas na outra camada; repetidas, davam dois pontos quase no mesmo sítio.
        style?.setFeatures(STOPS, stops.filter { it.mainMode == TransitMode.BUS }.map { it.toFeature() })
    }
    LaunchedEffect(style, pins) {
        style?.setFeatures(
            PINS,
            pins.map { pin -> pointFeature(pin.position) { addProperty("color", pin.color) } },
        )
    }
    LaunchedEffect(style, itinerary) {
        val s = style ?: return@LaunchedEffect
        s.setFeatures(ROUTE, itinerary?.lineFeatures().orEmpty())
        s.setFeatures(ROUTE_STOPS, itinerary?.stopFeatures().orEmpty())
        // As outras paragens só distraem enquanto se segue um trajeto.
        val visibility = if (itinerary == null) Property.VISIBLE else Property.NONE
        listOf(STATIONS, "$STATIONS-names", STOPS, "$STOPS-names").forEach {
            s.getLayer(it)?.setProperties(visibility(visibility))
        }
    }

    // Uma margem à volta do botão de atribuição, que tem de continuar visível por cima do painel.
    LaunchedEffect(map, covered) {
        val margin = with(density) { 8.dp.roundToPx() }
        map?.uiSettings?.setAttributionMargins(margin, margin, margin, covered.bottom + margin)
    }

    LaunchedEffect(map, itinerary, covered) {
        val m = map ?: return@LaunchedEffect
        val points = itinerary?.legs?.flatMap { it.path }.orEmpty()
        if (points.size < 2) return@LaunchedEffect
        val bounds = LatLngBounds.Builder().includes(points.map { it.toMap() }).build()
        val margin = with(density) { 36.dp.roundToPx() }
        m.animateCamera(
            CameraUpdateFactory.newLatLngBounds(
                bounds, margin, covered.top + margin, margin, covered.bottom + margin,
            ),
        )
    }

    LaunchedEffect(map, focus) {
        val target = focus ?: return@LaunchedEffect
        val m = map ?: return@LaunchedEffect
        val position = target.position.toMap()
        if (!target.abovePanel) {
            m.animateCamera(CameraUpdateFactory.newLatLngZoom(position, maxOf(m.cameraPosition.zoom, 15.0)))
            return@LaunchedEffect
        }
        // O painel ainda está a abrir e tapa pouco mais de metade do ecrã.
        val span = 0.004
        val around = LatLngBounds.from(
            position.latitude + span, position.longitude + span, position.latitude - span, position.longitude - span,
        )
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(around, 0, covered.top, 0, (mapView.height * 0.55f).toInt()))
    }
}

private fun LatLon.toMap() = MapLatLng(lat, lon)

private fun Bounds.toMap() = LatLngBounds.from(north, east, south, west)

private fun MapLibreMap.reportIdle(callback: (Camera, Bounds) -> Unit) {
    val target = cameraPosition.target ?: return
    val visible = projection.visibleRegion.latLngBounds
    callback(
        Camera(LatLon(target.latitude, target.longitude), cameraPosition.zoom),
        Bounds(visible.latitudeSouth, visible.longitudeWest, visible.latitudeNorth, visible.longitudeEast),
    )
}

/** A paragem mais próxima do toque, com folga para o dedo. */
private fun MapLibreMap.stopIdAt(point: PointF, slop: Float): String? {
    val area = RectF(point.x - slop, point.y - slop, point.x + slop, point.y + slop)
    return queryRenderedFeatures(area, STOPS, STATIONS)
        .minByOrNull { feature ->
            val p = feature.geometry() as Point
            val screen = projection.toScreenLocation(MapLatLng(p.latitude(), p.longitude()))
            val dx = screen.x - point.x
            val dy = screen.y - point.y
            dx * dx + dy * dy
        }
        ?.getStringProperty("id")
}

private fun Style.setFeatures(source: String, features: List<Feature>) {
    getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(features))
}

private fun pointFeature(position: LatLon, properties: JsonObject.() -> Unit): Feature =
    Feature.fromGeometry(Point.fromLngLat(position.lon, position.lat), JsonObject().apply(properties))

private fun Stop.toFeature() = pointFeature(position) {
    addProperty("id", id)
    addProperty("name", name)
    addProperty("color", mainMode.hex)
}

private fun Itinerary.lineFeatures() = legs.map { leg ->
    Feature.fromGeometry(
        LineString.fromLngLats(leg.path.map { Point.fromLngLat(it.lon, it.lat) }),
        JsonObject().apply {
            addProperty("walk", leg.mode == null)
            addProperty("color", leg.mode?.let { lineHex(leg.color, it) } ?: "#4A5560")
        },
    )
}

private fun Itinerary.stopFeatures() = legs.filter { it.mode != null }.flatMap { leg ->
    listOf(leg.from, leg.to).map { stop ->
        pointFeature(stop.position) { addProperty("name", stop.name) }
    }
}

private fun Style.addAppLayers() {
    // As paragens do próprio mapa ficariam por baixo das nossas, com nomes repetidos.
    getLayer("poi_transit")?.setProperties(visibility(Property.NONE))

    listOf(STATIONS, STOPS, ROUTE, ROUTE_STOPS, PINS).forEach { addSource(GeoJsonSource(it)) }

    addLayer(
        CircleLayer(STOPS, STOPS).withProperties(
            circleColor(get("color")),
            circleRadius(interpolate(linear(), zoom(), stop(13.5, 3f), stop(16, 7f), stop(18, 10f))),
            circleStrokeColor("#FFFFFF"),
            circleStrokeWidth(1.5f),
        ).apply { minZoom = STOPS_MIN_ZOOM.toFloat() },
    )
    addLayer(
        CircleLayer(STATIONS, STATIONS).withProperties(
            circleColor(get("color")),
            circleRadius(interpolate(linear(), zoom(), stop(9, 2.5f), stop(12, 5f), stop(16, 9f))),
            circleStrokeColor("#FFFFFF"),
            circleStrokeWidth(2f),
        ),
    )
    addLayer(nameLayer("$STOPS-names", STOPS, 12f).apply { minZoom = 16f })
    addLayer(nameLayer("$STATIONS-names", STATIONS, 13f).apply { minZoom = 12.5f })

    addLayer(
        LineLayer("$ROUTE-casing", ROUTE).withProperties(
            lineColor("#FFFFFF"),
            lineWidth(9f),
            lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(neq(get("walk"), literal(true))),
    )
    addLayer(
        LineLayer("$ROUTE-transit", ROUTE).withProperties(
            lineColor(get("color")),
            lineWidth(6f),
            lineCap(Property.LINE_CAP_ROUND),
            lineJoin(Property.LINE_JOIN_ROUND),
        ).withFilter(neq(get("walk"), literal(true))),
    )
    addLayer(
        LineLayer("$ROUTE-walk", ROUTE).withProperties(
            lineColor(get("color")),
            lineWidth(4f),
            lineDasharray(arrayOf(1f, 1f)),
        ).withFilter(eq(get("walk"), literal(true))),
    )
    addLayer(
        CircleLayer(ROUTE_STOPS, ROUTE_STOPS).withProperties(
            circleColor("#FFFFFF"),
            circleRadius(5f),
            circleStrokeColor("#1B2A33"),
            circleStrokeWidth(2f),
        ),
    )
    addLayer(nameLayer("$ROUTE_STOPS-names", ROUTE_STOPS, 12f))
    addLayer(
        CircleLayer(PINS, PINS).withProperties(
            circleColor(get("color")),
            circleRadius(8f),
            circleStrokeColor("#FFFFFF"),
            circleStrokeWidth(3f),
        ),
    )
}

private fun nameLayer(id: String, source: String, size: Float) = SymbolLayer(id, source).withProperties(
    textField(get("name")),
    textFont(arrayOf("Noto Sans Regular")),
    textSize(size),
    textColor("#1B2A33"),
    textHaloColor("#FFFFFF"),
    textHaloWidth(1.5f),
    textAnchor(Property.TEXT_ANCHOR_TOP),
    textOffset(arrayOf(0f, 0.8f)),
    textMaxWidth(9f),
)
