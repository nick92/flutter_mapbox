package com.nick92.flutter_mapbox.views

import android.Manifest
import android.annotation.SuppressLint
import android.content.*
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import com.mapbox.api.directions.v5.models.Bearing
import com.mapbox.api.directions.v5.models.RouteOptions
import com.mapbox.bindgen.Expected
import com.mapbox.common.Cancelable
import com.mapbox.geojson.Point
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.Style
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.ImageHolder
import com.mapbox.maps.plugin.LocationPuck2D
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.scalebar.scalebar
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.animation.camera
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createPointAnnotationManager
import com.mapbox.navigation.base.extensions.applyDefaultNavigationOptions
import com.mapbox.navigation.base.extensions.applyLanguageAndVoiceUnitOptions
import com.mapbox.navigation.base.TimeFormat
import com.mapbox.navigation.base.options.NavigationOptions
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.base.route.NavigationRouterCallback
import com.mapbox.navigation.base.route.RouterFailure
import com.mapbox.navigation.base.trip.model.RouteLegProgress
import com.mapbox.navigation.base.trip.model.RouteProgress
import com.mapbox.navigation.base.formatter.DistanceFormatterOptions
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.arrival.ArrivalObserver
import com.mapbox.navigation.core.directions.session.RoutesObserver
import com.mapbox.navigation.core.formatter.MapboxDistanceFormatter
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.navigation.core.replay.MapboxReplayer
import com.mapbox.navigation.core.replay.route.ReplayProgressObserver
import com.mapbox.navigation.core.trip.session.LocationMatcherResult
import com.mapbox.navigation.core.trip.session.LocationObserver
import com.mapbox.navigation.core.trip.session.RouteProgressObserver
import com.mapbox.navigation.core.trip.session.VoiceInstructionsObserver
import com.mapbox.navigation.tripdata.maneuver.api.MapboxManeuverApi
import com.mapbox.navigation.tripdata.progress.api.MapboxTripProgressApi
import com.mapbox.navigation.tripdata.progress.model.DistanceRemainingFormatter
import com.mapbox.navigation.tripdata.progress.model.EstimatedTimeToArrivalFormatter
import com.mapbox.navigation.tripdata.progress.model.PercentDistanceTraveledFormatter
import com.mapbox.navigation.tripdata.progress.model.TimeRemainingFormatter
import com.mapbox.navigation.tripdata.progress.model.TripProgressUpdateFormatter
import com.mapbox.navigation.ui.base.util.MapboxNavigationConsumer
import com.mapbox.navigation.ui.maps.camera.NavigationCamera
import com.mapbox.navigation.ui.maps.camera.data.MapboxNavigationViewportDataSource
import com.mapbox.navigation.ui.maps.camera.lifecycle.NavigationBasicGesturesHandler
import com.mapbox.navigation.ui.maps.camera.state.NavigationCameraState
import com.mapbox.navigation.ui.maps.location.NavigationLocationProvider
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowApi
import com.mapbox.navigation.ui.maps.route.arrow.api.MapboxRouteArrowView
import com.mapbox.navigation.ui.maps.route.arrow.model.RouteArrowOptions
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineApi
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineView
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineApiOptions
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineViewOptions
import com.mapbox.navigation.voice.api.MapboxSpeechApi
import com.mapbox.navigation.voice.api.MapboxVoiceInstructionsPlayer
import com.mapbox.navigation.voice.model.SpeechAnnouncement
import com.mapbox.navigation.voice.model.SpeechError
import com.mapbox.navigation.voice.model.SpeechValue
import com.mapbox.navigation.voice.model.SpeechVolume
import com.nick92.flutter_mapbox.FlutterMapboxPlugin
import com.nick92.flutter_mapbox.databinding.NavigationActivityBinding
import com.nick92.flutter_mapbox.models.MapBoxEvents
import com.nick92.flutter_mapbox.models.MapBoxRouteProgressEvent
import com.nick92.flutter_mapbox.utilities.PluginUtilities
import com.nick92.flutter_mapbox.utilities.PluginUtilities.Companion.sendEvent
import com.nick92.flutter_mapbox.utilities.RouteEvents
import com.nick92.flutter_mapbox.utilities.RouteLineLayers
import java.lang.ref.WeakReference
import java.util.*

class FullscreenNavActivity : AppCompatActivity() {

    companion object {
        // The open navigation screen, if any — the app shows alerts on it
        // via showNavigationAlert while it covers the Flutter UI.
        private var current: WeakReference<FullscreenNavActivity>? = null

        /** Shows [message] on the open navigation screen. False if none is open. */
        fun showAlert(message: String, speak: Boolean): Boolean {
            val activity = current?.get() ?: return false
            if (activity.isFinishing) return false
            activity.runOnUiThread { activity.showAlertBanner(message, speak) }
            return true
        }
    }

    private var alertBanner: TextView? = null

    private var receiver: BroadcastReceiver? = null
    private var points: MutableList<Point> = mutableListOf()
    private lateinit var binding: NavigationActivityBinding

    // MapboxNavigationApp destroys its MapboxNavigation whenever the app is
    // stopped (backgrounded, screen off) and makes a new one when it starts
    // again, so a kept instance goes dead: always ask for the live one.
    private val mapboxNavigation: MapboxNavigation?
        get() = MapboxNavigationApp.current()?.takeIf { !it.isDestroyed }

    // Runs for the live MapboxNavigation when this screen starts, and again
    // for each new one after the app comes back: a new instance has no
    // observers and no route, so both are set again here.
    private val navigationObserver = object : MapboxNavigationObserver {
        override fun onAttached(mapboxNavigation: MapboxNavigation) {
            mapboxNavigation.registerRoutesObserver(routesObserver)
            mapboxNavigation.registerRouteProgressObserver(routeProgressObserver)
            mapboxNavigation.registerLocationObserver(locationObserver)
            mapboxNavigation.registerVoiceInstructionsObserver(voiceInstructionsObserver)
            mapboxNavigation.registerRouteProgressObserver(replayProgressObserver)
            mapboxNavigation.registerArrivalObserver(arrivalObserver)
            mapboxNavigation.startTripSession()

            if (FlutterMapboxPlugin.currentRoute != null) {
                setRouteAndStartNavigation(FlutterMapboxPlugin.currentRoute!!)
            } else if (points.size >= 2) {
                findRoute(points[0], points[1])
            }
        }

        override fun onDetached(mapboxNavigation: MapboxNavigation) {
            unregisterObservers(mapboxNavigation)
        }
    }

    private fun unregisterObservers(mapboxNavigation: MapboxNavigation) {
        mapboxNavigation.unregisterRoutesObserver(routesObserver)
        mapboxNavigation.unregisterRouteProgressObserver(routeProgressObserver)
        mapboxNavigation.unregisterLocationObserver(locationObserver)
        mapboxNavigation.unregisterVoiceInstructionsObserver(voiceInstructionsObserver)
        mapboxNavigation.unregisterRouteProgressObserver(replayProgressObserver)
        mapboxNavigation.unregisterArrivalObserver(arrivalObserver)
    }
    private lateinit var navigationCamera: NavigationCamera
    private lateinit var viewportDataSource: MapboxNavigationViewportDataSource
    private lateinit var routeLineApi: MapboxRouteLineApi
    private lateinit var routeLineView: MapboxRouteLineView
    private val routeArrowApi = MapboxRouteArrowApi()
    private lateinit var routeArrowView: MapboxRouteArrowView
    private lateinit var maneuverApi: MapboxManeuverApi
    private lateinit var tripProgressApi: MapboxTripProgressApi
    private lateinit var speechApi: MapboxSpeechApi
    private lateinit var voiceInstructionsPlayer: MapboxVoiceInstructionsPlayer
    private val navigationLocationProvider = NavigationLocationProvider()

    private val mapboxReplayer = MapboxReplayer()
    private val replayProgressObserver = ReplayProgressObserver(mapboxReplayer)

    private var mapIdleCancelable: Cancelable? = null
    // Set on final-destination arrival. Decides whether closing this screen
    // reports NAVIGATION_FINISHED or NAVIGATION_CANCELLED.
    private var arrived = false
    // Starts from whether the app asked for voice instructions; setupUI shows
    // it on the sound button and sets the player's volume to match.
    private var isVoiceInstructionsMuted = !FlutterMapboxPlugin.voiceInstructionsEnabled

    @SuppressLint("MissingPermission")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = WeakReference(this)
        setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        binding = NavigationActivityBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val p = intent.getSerializableExtra("waypoints") as? MutableList<Point>
        if (p != null) points = p

        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { finish() }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, IntentFilter(FullscreenNavigationLauncher.KEY_STOP_NAVIGATION), RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, IntentFilter(FullscreenNavigationLauncher.KEY_STOP_NAVIGATION))
        }

        setupNavigationComponents()
        setupUI()
        applyWindowInsets()
    }

    // Android 15+ forces edge-to-edge, so keep the overlays clear of the status
    // and navigation bars, and pad the camera so the puck isn't hidden under them.
    private fun applyWindowInsets() {
        val density = Resources.getSystem().displayMetrics.density
        val maneuverMargin = (10 * density).toInt()
        val tripPaddingVertical = (15 * density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )

            binding.maneuverView.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                topMargin = bars.top + maneuverMargin
                leftMargin = bars.left + maneuverMargin
                rightMargin = bars.right + maneuverMargin
            }
            binding.soundButton.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                rightMargin = bars.right + (16 * density).toInt()
            }
            binding.tripProgressCard.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = bars.left
                rightMargin = bars.right
            }
            // Pad inside the card so its background still reaches the screen edge.
            binding.tripProgressView.updatePadding(bottom = tripPaddingVertical + bars.bottom)
            binding.stop.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                bottomMargin = bars.bottom / 2
            }

            val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            val following = if (landscape) EdgeInsets(30.0, 380.0, 110.0, 40.0) else EdgeInsets(180.0, 40.0, 150.0, 40.0)
            val overview = if (landscape) EdgeInsets(140.0, 380.0, 130.0, 20.0) else EdgeInsets(160.0, 40.0, 160.0, 40.0)
            viewportDataSource.followingPadding = following.scaled(density, bars.top, bars.bottom)
            viewportDataSource.overviewPadding = overview.scaled(density, bars.top, bars.bottom)
            viewportDataSource.evaluate()

            windowInsets
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun EdgeInsets.scaled(density: Float, insetTop: Int, insetBottom: Int) = EdgeInsets(
        top * density + insetTop,
        left * density,
        bottom * density + insetBottom,
        right * density,
    )

    private fun setupNavigationComponents() {
        // Reuse the app's MapboxNavigation (set up by the embedded map view).
        // Calling setup() again would destroy it and orphan the embedded
        // view — whose route line then never clears after navigation.
        if (!MapboxNavigationApp.isSetup()) {
            MapboxNavigationApp.setup(NavigationOptions.Builder(this).build())
        }

        val mapboxMap = binding.mapView.mapboxMap

        viewportDataSource = MapboxNavigationViewportDataSource(mapboxMap)
        navigationCamera = NavigationCamera(mapboxMap, binding.mapView.camera, viewportDataSource)
        binding.mapView.camera.addCameraAnimationsLifecycleListener(
            NavigationBasicGesturesHandler(navigationCamera)
        )
        navigationCamera.registerNavigationCameraStateChangeObserver { state ->
            // keep recenter visible when not following
        }

        routeLineApi = MapboxRouteLineApi(MapboxRouteLineApiOptions.Builder().build())
        // Placeholder until the style loads — the real one needs to know the
        // style's layers (see RouteLineLayers). Nothing can draw before then.
        routeLineView = MapboxRouteLineView(MapboxRouteLineViewOptions.Builder(this).build())
        routeArrowView = MapboxRouteArrowView(RouteArrowOptions.Builder(this).build())

        val distanceFormatterOptions = mapboxNavigation?.navigationOptions?.distanceFormatterOptions
            ?: DistanceFormatterOptions.Builder(this).build()
        maneuverApi = MapboxManeuverApi(MapboxDistanceFormatter(distanceFormatterOptions))
        tripProgressApi = MapboxTripProgressApi(
            TripProgressUpdateFormatter.Builder(this)
                .distanceRemainingFormatter(DistanceRemainingFormatter(distanceFormatterOptions))
                .timeRemainingFormatter(TimeRemainingFormatter(this))
                .percentRouteTraveledFormatter(PercentDistanceTraveledFormatter())
                .estimatedTimeToArrivalFormatter(
                    EstimatedTimeToArrivalFormatter(this, TimeFormat.NONE_SPECIFIED)
                )
                .build()
        )

        val language = FlutterMapboxPlugin.navigationLanguage
        speechApi = MapboxSpeechApi(this, language)
        voiceInstructionsPlayer = MapboxVoiceInstructionsPlayer(this, language)

        val styleUrl = FlutterMapboxPlugin.mapStyleUrlDay ?: Style.MAPBOX_STREETS
        mapboxMap.loadStyle(styleUrl) { style ->
            // Under the road labels of *this* style, before anything is drawn.
            routeLineView = MapboxRouteLineView(RouteLineLayers.viewOptions(this, style))
            binding.mapView.location.apply {
                setLocationProvider(navigationLocationProvider)
                // Mapbox's navigation arrow (as in their camera-transitions
                // example), turned to the direction of travel.
                locationPuck = LocationPuck2D(
                    bearingImage = ImageHolder.from(
                        com.mapbox.navigation.ui.components.R.drawable.mapbox_navigation_puck_icon
                    )
                )
                puckBearing = PuckBearing.COURSE
                puckBearingEnabled = true
                enabled = true
            }
            drawNavigationPois()
            // Routes set before the style finished loading weren't drawn (no
            // style yet) — draw them now, under the labels.
            val routes = mapboxNavigation?.getNavigationRoutes().orEmpty()
            if (routes.isNotEmpty()) {
                routeLineApi.setNavigationRoutes(routes) { value ->
                    routeLineView.renderRouteDrawData(style, value)
                }
            }
        }
    }

    /** The app's points for this drive (e.g. low bridges near the route), icons only. */
    private fun drawNavigationPois() {
        val groups = FlutterMapboxPlugin.navigationPois
        if (groups.isEmpty()) return
        val manager = binding.mapView.annotations.createPointAnnotationManager()
        for (g in groups) {
            manager.create(g.points.map { point ->
                PointAnnotationOptions()
                    .withPoint(point)
                    .withIconImage(g.icon)
                    .withIconSize(g.iconSize)
            })
        }
    }

    private fun setupUI() {
        binding.stop.setOnClickListener { finish() }

        // No compass or scale bar over turn-by-turn — the maneuver banner and
        // trip progress are what the driver needs.
        binding.mapView.compass.enabled = false
        binding.mapView.scalebar.enabled = false

        // Show the real state as soon as the screen opens; before, the button
        // drew its default icon until first tapped, and that tap looked like
        // it did nothing.
        applyVoiceMuted()
        binding.soundButton.setOnClickListener {
            isVoiceInstructionsMuted = !isVoiceInstructionsMuted
            applyVoiceMuted()
        }
    }

    private fun applyVoiceMuted() {
        if (isVoiceInstructionsMuted) {
            binding.soundButton.mute()
            voiceInstructionsPlayer.volume(SpeechVolume(0f))
        } else {
            binding.soundButton.unmute()
            voiceInstructionsPlayer.volume(SpeechVolume(1f))
        }
    }

    override fun onStart() {
        super.onStart()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1)
            }
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Observers, trip session and route: see navigationObserver.
        MapboxNavigationApp.registerObserver(navigationObserver)
    }

    override fun onStop() {
        super.onStop()
        try {
            MapboxNavigationApp.unregisterObserver(navigationObserver)
            mapboxNavigation?.let { unregisterObservers(it) }
        } catch (_: Exception) {}
        // No stopTripSession(): the session is shared with the embedded map,
        // whose location puck would freeze. The app stops it via
        // finishNavigation / clearRoute.
    }

    override fun onDestroy() {
        super.onDestroy()
        if (current?.get() === this) current = null
        mapIdleCancelable?.cancel()
        mapboxReplayer.finish()
        maneuverApi.cancel()
        routeLineApi.cancel()
        routeLineView.cancel()
        speechApi.cancel()
        voiceInstructionsPlayer.shutdown()
        try { receiver?.let { unregisterReceiver(it) } } catch (e: Exception) {}
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Closed without reaching the destination (the stop button, back) is a
        // cancellation — the app must not treat it as a completed journey.
        sendEvent(if (arrived) MapBoxEvents.NAVIGATION_FINISHED else MapBoxEvents.NAVIGATION_CANCELLED)
    }

    // A warning from the app (e.g. a restriction on a rerouted road): a red
    // banner above the trip progress, read out once, until tapped away or
    // replaced by the next one.
    private fun showAlertBanner(message: String, speak: Boolean) {
        alertBanner?.let { binding.root.removeView(it) }
        val density = resources.displayMetrics.density
        val banner = TextView(this).apply {
            id = View.generateViewId()
            text = message
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            val pad = (14 * density).toInt()
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#E02B2B"))
                cornerRadius = 12 * density
            }
            elevation = 8 * density
            setOnClickListener {
                binding.root.removeView(this)
                if (alertBanner === this) alertBanner = null
            }
        }
        val margin = (12 * density).toInt()
        val params = ConstraintLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
            bottomToTop = binding.tripProgressCard.id
            setMargins(margin, 0, margin, margin)
        }
        binding.root.addView(banner, params)
        alertBanner = banner
        if (speak) {
            voiceInstructionsPlayer.play(
                SpeechAnnouncement.Builder(message).build(),
                MapboxNavigationConsumer { },
            )
        }
    }

    private fun findRoute(origin: Point, destination: Point) {
        val navigation = mapboxNavigation ?: return sendEvent(MapBoxEvents.ROUTE_BUILD_FAILED)
        navigation.requestRoutes(
            RouteOptions.builder()
                .applyDefaultNavigationOptions()
                .applyLanguageAndVoiceUnitOptions(this)
                .coordinatesList(listOf(origin, destination))
                .language(FlutterMapboxPlugin.navigationLanguage)
                .alternatives(FlutterMapboxPlugin.showAlternateRoutes)
                .voiceUnits(FlutterMapboxPlugin.navigationVoiceUnits)
                .bannerInstructions(FlutterMapboxPlugin.bannerInstructionsEnabled)
                .voiceInstructions(FlutterMapboxPlugin.voiceInstructionsEnabled)
                .steps(true)
                .bearingsList(listOf(Bearing.builder().angle(1.0).degrees(45.0).build(), null))
                .layersList(listOf(navigation.getZLevel() ?: 0, null))
                .build(),
            object : NavigationRouterCallback {
                override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: String) {
                    setRoutesAndStartNavigation(routes)
                }
                override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                    sendEvent(MapBoxEvents.ROUTE_BUILD_FAILED)
                }
                override fun onCanceled(routeOptions: RouteOptions, routerOrigin: String) {
                    sendEvent(MapBoxEvents.ROUTE_BUILD_CANCELLED)
                }
            }
        )
    }

    private fun setRoutesAndStartNavigation(routes: List<NavigationRoute>) {
        mapboxNavigation?.setNavigationRoutes(routes)
        navigationCamera.requestNavigationCameraToFollowing()
        sendEvent(MapBoxEvents.NAVIGATION_RUNNING)
    }

    private fun setRouteAndStartNavigation(route: NavigationRoute) {
        mapboxNavigation?.setNavigationRoutes(listOf(route))
        navigationCamera.requestNavigationCameraToFollowing()
        sendEvent(MapBoxEvents.NAVIGATION_RUNNING)
    }

    private val locationObserver = object : LocationObserver {
        override fun onNewRawLocation(rawLocation: com.mapbox.common.location.Location) {}
        override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) {
            navigationLocationProvider.changePosition(
                location = locationMatcherResult.enhancedLocation,
                keyPoints = locationMatcherResult.keyPoints,
            )
            viewportDataSource.onLocationChanged(locationMatcherResult.enhancedLocation)
            viewportDataSource.evaluate()
        }
    }

    private val arrivalObserver = object : ArrivalObserver {
        override fun onWaypointArrival(routeProgress: RouteProgress) {}
        override fun onNextRouteLegStart(routeLegProgress: RouteLegProgress) {}
        override fun onFinalDestinationArrival(routeProgress: RouteProgress) {
            if (arrived) return
            arrived = true
            // The app shows its arrival state, then calls finishNavigation,
            // which closes this screen (see FullscreenNavigationLauncher).
            sendEvent(MapBoxEvents.ON_ARRIVAL)
        }
    }

    private val voiceInstructionsObserver = VoiceInstructionsObserver { voiceInstructions ->
        speechApi.generate(voiceInstructions, speechCallback)
    }

    private val speechCallback =
        MapboxNavigationConsumer<Expected<SpeechError, SpeechValue>> { expected ->
            expected.fold(
                { error -> voiceInstructionsPlayer.play(error.fallback, voiceInstructionsPlayerCallback) },
                { value -> voiceInstructionsPlayer.play(value.announcement, voiceInstructionsPlayerCallback) }
            )
        }

    private val voiceInstructionsPlayerCallback =
        MapboxNavigationConsumer<SpeechAnnouncement> { value ->
            speechApi.clean(value)
        }

    private val routeProgressObserver = RouteProgressObserver { routeProgress ->
        try {
            viewportDataSource.onRouteProgressChanged(routeProgress)
            viewportDataSource.evaluate()

            val style = binding.mapView.mapboxMap.style
            if (style != null) {
                val maneuverArrowResult = routeArrowApi.addUpcomingManeuverArrow(routeProgress)
                routeArrowView.renderManeuverUpdate(style, maneuverArrowResult)
            }

            val maneuvers = maneuverApi.getManeuvers(routeProgress)
            maneuvers.fold(
                { /* ignore error */ },
                {
                    binding.maneuverView.visibility = View.VISIBLE
                    binding.maneuverView.renderManeuvers(maneuvers)
                }
            )

            binding.tripProgressView.render(tripProgressApi.getTripProgress(routeProgress))

            FlutterMapboxPlugin.distanceRemaining = routeProgress.distanceRemaining
            FlutterMapboxPlugin.durationRemaining = routeProgress.durationRemaining
            val progressEvent = MapBoxRouteProgressEvent(routeProgress)
            PluginUtilities.sendEvent(progressEvent)
        } catch (_: Exception) {}
    }

    private val routesObserver = RoutesObserver { routeUpdateResult ->
        if (routeUpdateResult.navigationRoutes.isNotEmpty()) {
            routeLineApi.setNavigationRoutes(routeUpdateResult.navigationRoutes) { value ->
                binding.mapView.mapboxMap.style?.apply {
                    routeLineView.renderRouteDrawData(this, value)
                }
            }
            viewportDataSource.onRouteChanged(routeUpdateResult.navigationRoutes.first())
            viewportDataSource.evaluate()
            RouteEvents.onRoutesUpdated(routeUpdateResult)
        } else {
            val style = binding.mapView.mapboxMap.style
            if (style != null) {
                routeLineApi.clearRouteLine { value ->
                    routeLineView.renderClearRouteLineValue(style, value)
                }
                routeArrowView.render(style, routeArrowApi.clearArrows())
            }
            viewportDataSource.clearRouteData()
            viewportDataSource.evaluate()
        }
    }
}
