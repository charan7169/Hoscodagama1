package com.hoscodagama.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class ManeuverType {
    DEPART,
    STRAIGHT,
    SLIGHT_LEFT,
    LEFT,
    SHARP_LEFT,
    SLIGHT_RIGHT,
    RIGHT,
    SHARP_RIGHT,
    UTURN,
    ROUNDABOUT,
    MERGE,
    EXIT,
    ARRIVE
}

data class RouteStep(
    val instruction: String,
    val roadName: String,
    val maneuverType: ManeuverType,
    val distanceMeters: Double,
    val durationSeconds: Double,
    val locationLat: Double,
    val locationLng: Double,
    val cumulativeStartMeters: Double
)

data class RoadRoute(
    val originLat: Double,
    val originLng: Double,
    val destLat: Double,
    val destLng: Double,
    val polyline: List<Pair<Double, Double>>,
    val totalDistanceMeters: Double,
    val totalDurationSeconds: Double,
    val steps: List<RouteStep>,
    val isRealRoadRoute: Boolean
)

data class RouteProgress(
    val remainingDistanceMeters: Double,
    val remainingSeconds: Double,
    val etaMinutes: Long,
    val progressFraction: Float,
    val currentRoad: String,
    val nextInstruction: String,
    val nextManeuverType: ManeuverType,
    val distanceToNextTurnMeters: Double,
    val crossTrackMeters: Double,
    val needsReroute: Boolean
)

data class NavigationUiState(
    val isActive: Boolean = false,
    val routePoints: List<Pair<Double, Double>> = emptyList(),
    val secondaryPreviewPoints: List<Pair<Double, Double>> = emptyList(),
    val isHeadingToHospital: Boolean = false,
    val destinationLabel: String = "",
    val currentRoad: String = "",
    val nextInstruction: String = "",
    val nextManeuverType: ManeuverType = ManeuverType.STRAIGHT,
    val distanceToNextTurnMeters: Double = 0.0,
    val remainingDistanceMeters: Double = 0.0,
    val etaMinutes: Long = 0L,
    val progressFraction: Float = 0f,
    val isRerouting: Boolean = false,
    val isRealRoadRoute: Boolean = false
)

class RouteNavigationEngine(
    private val client: OkHttpClient = defaultClient
) {
    companion object {
        private val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(7, TimeUnit.SECONDS)
                .readTimeout(9, TimeUnit.SECONDS)
                .build()
        }

        private val json = Json { ignoreUnknownKeys = true }

        const val OFF_ROUTE_THRESHOLD_METERS = 65.0
        const val MAX_ACCEPTABLE_ACCURACY_METERS = 150f

        fun isValidGpsFix(
            lat: Double,
            lng: Double,
            accuracyMeters: Float?,
            timestampMs: Long,
            previousTimestampMs: Long
        ): Boolean {
            if (!lat.isFinite() || !lng.isFinite()) return false
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return false
            if (kotlin.math.abs(lat) < 0.0001 && kotlin.math.abs(lng) < 0.0001) return false
            if (accuracyMeters != null && accuracyMeters > MAX_ACCEPTABLE_ACCURACY_METERS) return false
            if (timestampMs > 0L && previousTimestampMs > 0L && timestampMs < previousTimestampMs) return false
            return true
        }

        fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val r = 6_371_000.0
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2.0) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2.0)
            val c = 2 * atan2(sqrt(a), sqrt(1 - a))
            return r * c
        }

        fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Float {
            val phi1 = Math.toRadians(lat1)
            val phi2 = Math.toRadians(lat2)
            val dLambda = Math.toRadians(lon2 - lon1)
            val y = sin(dLambda) * cos(phi2)
            val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
            val deg = Math.toDegrees(atan2(y, x))
            return ((deg + 360.0) % 360.0).toFloat()
        }

        fun formatDistanceMeters(meters: Double): String {
            val safe = meters.coerceAtLeast(0.0)
            return if (safe < 1000.0) {
                val rounded = if (safe >= 100.0) ((safe / 10.0).roundToInt() * 10) else safe.roundToInt()
                "$rounded m"
            } else {
                String.format(Locale.US, "%.1f km", safe / 1000.0)
            }
        }
    }

    suspend fun fetchDrivingRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double
    ): RoadRoute = withContext(Dispatchers.IO) {
        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
            fromLng,
            fromLat,
            toLng,
            toLat
        )
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Hoscodagama-EMS-Android/1.0")
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful || body.isBlank()) {
                    throw IllegalStateException("OSRM routing HTTP ${response.code}")
                }
                parseOsrmResponse(body, fromLat, fromLng, toLat, toLng)
            }
        }.getOrElse {
            buildFallbackRoute(fromLat, fromLng, toLat, toLng)
        }
    }

    internal fun parseOsrmResponse(
        jsonBody: String,
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double
    ): RoadRoute {
        val root = json.parseToJsonElement(jsonBody).jsonObject
        val routes = root["routes"]?.jsonArray ?: throw IllegalStateException("No routes array")
        val firstRoute = routes.firstOrNull()?.jsonObject ?: throw IllegalStateException("Empty routes")

        val totalDistance = firstRoute["distance"]?.jsonPrimitive?.doubleOrNull
            ?: haversineMeters(fromLat, fromLng, toLat, toLng)
        val totalDuration = firstRoute["duration"]?.jsonPrimitive?.doubleOrNull
            ?: (totalDistance / 11.5)

        val coords = firstRoute["geometry"]?.jsonObject?.get("coordinates")?.jsonArray
        val polyline = coords?.mapNotNull { pt ->
            val arr = pt as? JsonArray ?: return@mapNotNull null
            val lon = arr.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            val lat = arr.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
            lat to lon
        }.orEmpty().ifEmpty {
            listOf(fromLat to fromLng, toLat to toLng)
        }

        val steps = mutableListOf<RouteStep>()
        var cumulativeMeters = 0.0
        val legs = firstRoute["legs"]?.jsonArray.orEmpty()
        legs.forEach { legEl ->
            val rawSteps = legEl.jsonObject["steps"]?.jsonArray.orEmpty()
            rawSteps.forEach { stepEl ->
                val stepObj = stepEl.jsonObject
                val dist = stepObj["distance"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val dur = stepObj["duration"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                val roadName = stepObj["name"]?.jsonPrimitive?.content.orEmpty().trim()
                val maneuverObj = stepObj["maneuver"]?.jsonObject ?: JsonObject(emptyMap())
                val rawType = maneuverObj["type"]?.jsonPrimitive?.content.orEmpty().lowercase(Locale.US)
                val rawMod = maneuverObj["modifier"]?.jsonPrimitive?.content.orEmpty().lowercase(Locale.US)
                val exitNum = maneuverObj["exit"]?.jsonPrimitive?.intOrNull
                val locArr = maneuverObj["location"]?.jsonArray
                val stepLon = locArr?.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: fromLng
                val stepLat = locArr?.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: fromLat

                val maneuverType = mapOsrmManeuver(rawType, rawMod)
                val instruction = formatEnglishInstruction(rawType, rawMod, roadName, exitNum)
                steps.add(
                    RouteStep(
                        instruction = instruction,
                        roadName = roadName.ifBlank { "Route Road" },
                        maneuverType = maneuverType,
                        distanceMeters = dist,
                        durationSeconds = dur,
                        locationLat = stepLat,
                        locationLng = stepLon,
                        cumulativeStartMeters = cumulativeMeters
                    )
                )
                cumulativeMeters += dist
            }
        }

        if (steps.isEmpty()) {
            steps.add(
                RouteStep(
                    instruction = "Follow route toward destination",
                    roadName = "Primary Route",
                    maneuverType = ManeuverType.STRAIGHT,
                    distanceMeters = totalDistance,
                    durationSeconds = totalDuration,
                    locationLat = fromLat,
                    locationLng = fromLng,
                    cumulativeStartMeters = 0.0
                )
            )
        }

        return RoadRoute(
            originLat = fromLat,
            originLng = fromLng,
            destLat = toLat,
            destLng = toLng,
            polyline = polyline,
            totalDistanceMeters = totalDistance.coerceAtLeast(1.0),
            totalDurationSeconds = totalDuration.coerceAtLeast(1.0),
            steps = steps,
            isRealRoadRoute = true
        )
    }

    internal fun buildFallbackRoute(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double
    ): RoadRoute {
        val directMeters = haversineMeters(fromLat, fromLng, toLat, toLng).coerceAtLeast(1.0)
        // Average urban EMS response speed ~11.6 m/s (~42 km/h)
        val estSeconds = (directMeters * 1.25 / 11.6).coerceAtLeast(30.0)
        val bearing = bearingDegrees(fromLat, fromLng, toLat, toLng)
        val cardinal = cardinalDirection(bearing)
        val steps = listOf(
            RouteStep(
                instruction = "Head $cardinal toward destination",
                roadName = "Direct Emergency Corridor",
                maneuverType = ManeuverType.DEPART,
                distanceMeters = directMeters,
                durationSeconds = estSeconds,
                locationLat = fromLat,
                locationLng = fromLng,
                cumulativeStartMeters = 0.0
            ),
            RouteStep(
                instruction = "Arrive at destination",
                roadName = "Destination",
                maneuverType = ManeuverType.ARRIVE,
                distanceMeters = 0.0,
                durationSeconds = 0.0,
                locationLat = toLat,
                locationLng = toLng,
                cumulativeStartMeters = directMeters
            )
        )
        return RoadRoute(
            originLat = fromLat,
            originLng = fromLng,
            destLat = toLat,
            destLng = toLng,
            polyline = listOf(fromLat to fromLng, toLat to toLng),
            totalDistanceMeters = directMeters,
            totalDurationSeconds = estSeconds,
            steps = steps,
            isRealRoadRoute = false
        )
    }

    fun evaluateRouteProgress(
        currentLat: Double,
        currentLng: Double,
        route: RoadRoute
    ): RouteProgress {
        val pts = route.polyline
        if (pts.size < 2) {
            val directMeters = haversineMeters(currentLat, currentLng, route.destLat, route.destLng)
            val estSecs = (directMeters / 11.6)
            return RouteProgress(
                remainingDistanceMeters = directMeters,
                remainingSeconds = estSecs,
                etaMinutes = ceil(estSecs / 60.0).toLong().coerceAtLeast(if (directMeters < 60.0) 0L else 1L),
                progressFraction = if (directMeters < 60.0) 1f else 0f,
                currentRoad = route.steps.firstOrNull()?.roadName ?: "Active Route",
                nextInstruction = route.steps.lastOrNull()?.instruction ?: "Proceed toward destination",
                nextManeuverType = ManeuverType.STRAIGHT,
                distanceToNextTurnMeters = directMeters,
                crossTrackMeters = 0.0,
                needsReroute = false
            )
        }

        // Project onto closest polyline segment
        var bestCrossTrackMeters = Double.MAX_VALUE
        var bestTraveledPolylineMeters = 0.0
        var totalPolylineMeters = 0.0

        val refLatRad = Math.toRadians(currentLat)
        val metersPerDegLat = 111_132.95
        val metersPerDegLon = (111_412.84 * cos(refLatRad)).coerceAtLeast(10_000.0)

        val px = currentLng * metersPerDegLon
        val py = currentLat * metersPerDegLat

        for (i in 0 until pts.lastIndex) {
            val a = pts[i]
            val b = pts[i + 1]
            val segLen = haversineMeters(a.first, a.second, b.first, b.second)

            val ax = a.second * metersPerDegLon
            val ay = a.first * metersPerDegLat
            val bx = b.second * metersPerDegLon
            val by = b.first * metersPerDegLat

            val abx = bx - ax
            val aby = by - ay
            val abLenSq = abx * abx + aby * aby
            val t = if (abLenSq <= 1e-6) {
                0.0
            } else {
                (((px - ax) * abx + (py - ay) * aby) / abLenSq).coerceIn(0.0, 1.0)
            }
            val projX = ax + t * abx
            val projY = ay + t * aby
            val distToSeg = sqrt((px - projX).pow(2.0) + (py - projY).pow(2.0))

            if (distToSeg < bestCrossTrackMeters) {
                bestCrossTrackMeters = distToSeg
                bestTraveledPolylineMeters = totalPolylineMeters + (t * segLen)
            }
            totalPolylineMeters += segLen
        }

        val effectiveTotalMeters = route.totalDistanceMeters.coerceAtLeast(totalPolylineMeters).coerceAtLeast(1.0)
        val ratio = if (totalPolylineMeters > 1.0) {
            (bestTraveledPolylineMeters / totalPolylineMeters).coerceIn(0.0, 1.0)
        } else {
            0.0
        }
        val traveledMeters = ratio * effectiveTotalMeters
        val remainingMeters = (effectiveTotalMeters - traveledMeters).coerceAtLeast(0.0)
        val remainingSecs = (route.totalDurationSeconds * (1.0 - ratio)).coerceAtLeast(0.0)
        val etaMinutes = if (remainingMeters < 60.0) {
            0L
        } else {
            ceil(remainingSecs / 60.0).toLong().coerceAtLeast(1L)
        }

        val currentStep = route.steps.lastOrNull { it.cumulativeStartMeters <= traveledMeters }
            ?: route.steps.firstOrNull()
        val nextStep = route.steps.firstOrNull { it.cumulativeStartMeters > traveledMeters + 8.0 }
            ?: route.steps.lastOrNull()

        val distToNextTurn = if (nextStep != null) {
            (nextStep.cumulativeStartMeters - traveledMeters).coerceAtLeast(0.0)
        } else {
            remainingMeters
        }

        val needsReroute = route.isRealRoadRoute && bestCrossTrackMeters > OFF_ROUTE_THRESHOLD_METERS

        return RouteProgress(
            remainingDistanceMeters = remainingMeters,
            remainingSeconds = remainingSecs,
            etaMinutes = etaMinutes,
            progressFraction = ratio.toFloat(),
            currentRoad = currentStep?.roadName?.ifBlank { "Active Road" } ?: "Active Road",
            nextInstruction = nextStep?.instruction ?: "Arrive at destination",
            nextManeuverType = nextStep?.maneuverType ?: ManeuverType.ARRIVE,
            distanceToNextTurnMeters = distToNextTurn,
            crossTrackMeters = bestCrossTrackMeters,
            needsReroute = needsReroute
        )
    }

    private fun mapOsrmManeuver(type: String, modifier: String): ManeuverType {
        return when (type) {
            "depart" -> ManeuverType.DEPART
            "arrive" -> ManeuverType.ARRIVE
            "roundabout", "rotary", "roundabout turn" -> ManeuverType.ROUNDABOUT
            "exit roundabout", "off ramp" -> ManeuverType.EXIT
            "merge" -> ManeuverType.MERGE
            else -> when (modifier) {
                "uturn" -> ManeuverType.UTURN
                "sharp left" -> ManeuverType.SHARP_LEFT
                "left" -> ManeuverType.LEFT
                "slight left" -> ManeuverType.SLIGHT_LEFT
                "sharp right" -> ManeuverType.SHARP_RIGHT
                "right" -> ManeuverType.RIGHT
                "slight right" -> ManeuverType.SLIGHT_RIGHT
                else -> ManeuverType.STRAIGHT
            }
        }
    }

    private fun formatEnglishInstruction(
        type: String,
        modifier: String,
        roadName: String,
        exitNumber: Int?
    ): String {
        val ontoSuffix = if (roadName.isNotBlank()) " onto $roadName" else ""
        val onSuffix = if (roadName.isNotBlank()) " on $roadName" else ""
        return when (type) {
            "depart" -> if (roadName.isNotBlank()) "Start on $roadName" else "Start toward destination"
            "arrive" -> "Arrive at destination"
            "roundabout", "rotary", "roundabout turn" -> {
                val exitText = if (exitNumber != null && exitNumber > 0) "take exit $exitNumber" else "take the exit"
                "At the roundabout, $exitText$ontoSuffix"
            }
            "exit roundabout" -> "Exit roundabout$ontoSuffix"
            "merge" -> "Merge$ontoSuffix"
            "on ramp" -> "Take the ramp$ontoSuffix"
            "off ramp" -> "Take exit$ontoSuffix"
            "new name", "continue" -> when (modifier) {
                "uturn" -> "Make a U-turn$ontoSuffix"
                "slight left" -> "Keep left$ontoSuffix"
                "slight right" -> "Keep right$ontoSuffix"
                "left" -> "Turn left$ontoSuffix"
                "right" -> "Turn right$ontoSuffix"
                else -> if (roadName.isNotBlank()) "Continue$onSuffix" else "Continue straight"
            }
            "fork" -> when {
                modifier.contains("left") -> "Keep left at fork$ontoSuffix"
                modifier.contains("right") -> "Keep right at fork$ontoSuffix"
                else -> "Keep straight at fork$ontoSuffix"
            }
            else -> when (modifier) {
                "uturn" -> "Make a U-turn$ontoSuffix"
                "sharp left" -> "Turn sharp left$ontoSuffix"
                "left" -> "Turn left$ontoSuffix"
                "slight left" -> "Turn slight left$ontoSuffix"
                "sharp right" -> "Turn sharp right$ontoSuffix"
                "right" -> "Turn right$ontoSuffix"
                "slight right" -> "Turn slight right$ontoSuffix"
                else -> "Continue straight$onSuffix"
            }
        }
    }

    private fun cardinalDirection(bearing: Float): String {
        val dirs = listOf("North", "Northeast", "East", "Southeast", "South", "Southwest", "West", "Northwest")
        return dirs[((bearing + 22.5f) / 45f).toInt() % 8]
    }
}
