package com.nick92.flutter_mapbox.models

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.mapbox.geojson.Point

/**
 * Points for the full-screen turn-by-turn map (startFullScreenNavigation's
 * "pois"), e.g. low bridges near the route. One icon per group, no labels.
 */
class NavigationPoiGroup(
    val group: String,
    val icon: Bitmap,
    val iconSize: Double,
    val points: List<Point>,
) {
    companion object {
        /** Reads the Dart side's NavigationPoiGroup.toMap() list; skips anything malformed. */
        fun listFrom(raw: Any?): List<NavigationPoiGroup> {
            val groups = raw as? List<*> ?: return emptyList()
            return groups.mapNotNull { entry ->
                val g = entry as? Map<*, *> ?: return@mapNotNull null
                val group = g["group"] as? String ?: return@mapNotNull null
                val base64 = g["icon"] as? String ?: return@mapNotNull null
                val bytes = try {
                    android.util.Base64.decode(base64, 0)
                } catch (e: IllegalArgumentException) {
                    return@mapNotNull null
                }
                val icon = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return@mapNotNull null
                val points = (g["poi"] as? List<*>).orEmpty().mapNotNull { p ->
                    val m = p as? Map<*, *> ?: return@mapNotNull null
                    val lat = (m["Latitude"] as? Number)?.toDouble() ?: return@mapNotNull null
                    val lng = (m["Longitude"] as? Number)?.toDouble() ?: return@mapNotNull null
                    Point.fromLngLat(lng, lat)
                }
                if (points.isEmpty()) null
                else NavigationPoiGroup(group, icon, (g["iconSize"] as? Number)?.toDouble() ?: 1.0, points)
            }
        }
    }
}
