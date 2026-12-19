package com.example

import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.example.data.GamePreferences
import com.example.model.AircraftCatalog
import com.example.model.BoatCatalog
import com.example.model.BoatCourseCatalog
import com.example.model.FlightCourseCatalog
import com.example.model.StuntCourseCatalog
import com.example.model.TrackCatalog
import com.example.model.VehicleCatalog
import com.example.ui.boat.BoatCourseSelectScreen
import com.example.ui.boat.BoatGameScreen
import com.example.ui.boat.BoatSelectScreen
import com.example.ui.flight.FlightCourseSelectionScreen
import com.example.ui.flight.FlightGameScreen
import com.example.ui.game.GameScreen
import com.example.ui.garage.GarageScreen
import com.example.ui.menu.MainMenuScreen
import com.example.ui.stunt.StuntCourseSelectionScreen
import com.example.ui.stunt.StuntGameScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.PitBlack
import com.example.ui.tracks.TrackSelectionScreen

enum class AppScreen {
    MAIN_MENU,
    GARAGE,
    TRACK_SELECT,
    GAME,
    STUNT_SELECT,
    STUNT_GAME,
    FLIGHT_SELECT,
    FLIGHT_GAME,
    BOAT_SELECT,
    BOAT_COURSE_SELECT,
    BOAT_GAME
}

class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "ApexOverdrive"
        @Volatile
        private var crashHandlerInstalled = false

        fun installCrashDiagnostics() {
            if (crashHandlerInstalled) return
            synchronized(this) {
                if (crashHandlerInstalled) return
                val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                    Log.e(
                        TAG,
                        "FATAL UNCAUGHT EXCEPTION on thread='${thread.name}': ${throwable.message}",
                        throwable
                    )
                    previousHandler?.uncaughtException(thread, throwable)
                }
                crashHandlerInstalled = true
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installCrashDiagnostics()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        setContent {
            MyApplicationTheme {
                val preferences = remember { GamePreferences(applicationContext) }
                var currentScreen by rememberSaveable { mutableStateOf(AppScreen.MAIN_MENU) }
                var garageReturnScreen by rememberSaveable { mutableStateOf(AppScreen.MAIN_MENU) }
                var garageInitialAircraftTab by rememberSaveable { mutableStateOf(false) }
                var garageInitialBoatTab by rememberSaveable { mutableStateOf(false) }
                var orientationMode by rememberSaveable { mutableStateOf(preferences.orientationMode) }
                var gameSessionKey by rememberSaveable { mutableIntStateOf(0) }
                var stuntSessionKey by rememberSaveable { mutableIntStateOf(0) }
                var flightSessionKey by rememberSaveable { mutableIntStateOf(0) }
                var boatSessionKey by rememberSaveable { mutableIntStateOf(0) }

                LaunchedEffect(orientationMode, currentScreen) {
                    val targetOrientation = if (currentScreen == AppScreen.FLIGHT_GAME) {
                        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    } else {
                        when (orientationMode) {
                            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                            else -> ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                        }
                    }
                    try {
                        if (requestedOrientation != targetOrientation) {
                            requestedOrientation = targetOrientation
                        }
                    } catch (t: Throwable) {
                        Log.w(TAG, "Unable to set requestedOrientation=$targetOrientation", t)
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = PitBlack,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0)
                ) { innerPadding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                    ) {
                        AnimatedContent(
                            targetState = currentScreen,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(220)) togetherWith
                                    fadeOut(animationSpec = tween(180))
                            },
                            label = "screenTransition"
                        ) { screen ->
                            when (screen) {
                                AppScreen.MAIN_MENU -> {
                                    MainMenuScreen(
                                        preferences = preferences,
                                        onOrientationChange = { newMode ->
                                            orientationMode = newMode
                                        },
                                        onStartRace = {
                                            gameSessionKey++
                                            currentScreen = AppScreen.GAME
                                        },
                                        onOpenStunt = { currentScreen = AppScreen.STUNT_SELECT },
                                        onOpenFlight = { currentScreen = AppScreen.FLIGHT_SELECT },
                                        onOpenBoat = { currentScreen = AppScreen.BOAT_COURSE_SELECT },
                                        onOpenGarage = {
                                            garageInitialAircraftTab = false
                                            garageInitialBoatTab = false
                                            garageReturnScreen = AppScreen.MAIN_MENU
                                            currentScreen = AppScreen.GARAGE
                                        },
                                        onOpenTracks = { currentScreen = AppScreen.TRACK_SELECT }
                                    )
                                }

                                AppScreen.GARAGE -> {
                                    GarageScreen(
                                        preferences = preferences,
                                        initialTabAircraft = garageInitialAircraftTab,
                                        initialTabBoat = garageInitialBoatTab,
                                        onBack = {
                                            garageInitialBoatTab = false
                                            currentScreen = garageReturnScreen
                                        }
                                    )
                                }

                                AppScreen.TRACK_SELECT -> {
                                    TrackSelectionScreen(
                                        preferences = preferences,
                                        onSelectAndRace = { track ->
                                            preferences.selectedTrackId = track.id
                                            gameSessionKey++
                                            currentScreen = AppScreen.GAME
                                        },
                                        onBack = { currentScreen = AppScreen.MAIN_MENU }
                                    )
                                }

                                AppScreen.GAME -> {
                                    val tracks = TrackCatalog.tracks
                                    if (tracks.isEmpty() || VehicleCatalog.allVehicles.isEmpty()) {
                                        Log.e(TAG, "Catalog empty during GAME navigation; returning to MAIN_MENU")
                                        currentScreen = AppScreen.MAIN_MENU
                                    } else {
                                        val currentTrack = TrackCatalog.getTrackById(preferences.selectedTrackId)
                                        val currentVehicle = VehicleCatalog.getVehicleById(preferences.selectedVehicleId)

                                        key(gameSessionKey) {
                                            GameScreen(
                                                track = currentTrack,
                                                vehicle = currentVehicle,
                                                preferences = preferences,
                                                onFinishRace = {
                                                    gameSessionKey++
                                                },
                                                onNavigateNextTrack = {
                                                    val curIdx = tracks.indexOfFirst { it.id == currentTrack.id }
                                                        .let { if (it < 0) 0 else it }
                                                    val nextIdx = (curIdx + 1) % tracks.size
                                                    preferences.selectedTrackId = tracks[nextIdx].id
                                                    gameSessionKey++
                                                },
                                                onNavigateHome = {
                                                    currentScreen = AppScreen.MAIN_MENU
                                                }
                                            )
                                        }
                                    }
                                }

                                AppScreen.STUNT_SELECT -> {
                                    StuntCourseSelectionScreen(
                                        preferences = preferences,
                                        onSelectAndLaunch = { course ->
                                            preferences.selectedStuntCourseId = course.id
                                            stuntSessionKey++
                                            currentScreen = AppScreen.STUNT_GAME
                                        },
                                        onOpenGarage = {
                                            garageInitialAircraftTab = false
                                            garageInitialBoatTab = false
                                            garageReturnScreen = AppScreen.STUNT_SELECT
                                            currentScreen = AppScreen.GARAGE
                                        },
                                        onBack = { currentScreen = AppScreen.MAIN_MENU }
                                    )
                                }

                                AppScreen.STUNT_GAME -> {
                                    val courses = StuntCourseCatalog.courses
                                    if (courses.isEmpty() || VehicleCatalog.allVehicles.isEmpty()) {
                                        currentScreen = AppScreen.MAIN_MENU
                                    } else {
                                        val currentCourse = StuntCourseCatalog.getCourseById(preferences.selectedStuntCourseId)
                                        val currentVehicle = VehicleCatalog.getVehicleById(preferences.selectedVehicleId)

                                        key(stuntSessionKey) {
                                            StuntGameScreen(
                                                course = currentCourse,
                                                vehicle = currentVehicle,
                                                preferences = preferences,
                                                onRestartCourse = {
                                                    stuntSessionKey++
                                                },
                                                onNavigateNextCourse = {
                                                    val curIdx = courses.indexOfFirst { it.id == currentCourse.id }
                                                        .let { if (it < 0) 0 else it }
                                                    val nextIdx = (curIdx + 1) % courses.size
                                                    preferences.selectedStuntCourseId = courses[nextIdx].id
                                                    stuntSessionKey++
                                                },
                                                onNavigateBackToCourses = {
                                                    currentScreen = AppScreen.STUNT_SELECT
                                                }
                                            )
                                        }
                                    }
                                }

                                AppScreen.FLIGHT_SELECT -> {
                                    FlightCourseSelectionScreen(
                                        preferences = preferences,
                                        onSelectAndLaunch = { course ->
                                            preferences.selectedFlightCourseId = course.id
                                            flightSessionKey++
                                            currentScreen = AppScreen.FLIGHT_GAME
                                        },
                                        onOpenHangar = {
                                            garageInitialAircraftTab = true
                                            garageInitialBoatTab = false
                                            garageReturnScreen = AppScreen.FLIGHT_SELECT
                                            currentScreen = AppScreen.GARAGE
                                        },
                                        onBack = { currentScreen = AppScreen.MAIN_MENU }
                                    )
                                }

                                AppScreen.FLIGHT_GAME -> {
                                    val courses = FlightCourseCatalog.courses
                                    if (courses.isEmpty() || AircraftCatalog.allAircraft.isEmpty()) {
                                        currentScreen = AppScreen.MAIN_MENU
                                    } else {
                                        val currentCourse = FlightCourseCatalog.getCourseById(preferences.selectedFlightCourseId)
                                        val currentAircraft = AircraftCatalog.getAircraftById(preferences.selectedAircraftId)

                                        key(flightSessionKey) {
                                            FlightGameScreen(
                                                course = currentCourse,
                                                aircraft = currentAircraft,
                                                preferences = preferences,
                                                onRestartMission = {
                                                    flightSessionKey++
                                                },
                                                onNavigateNextMission = {
                                                    val compatible = courses.filter { it.isAircraftCompatible(currentAircraft) }
                                                        .ifEmpty { courses }
                                                    val curIdx = compatible.indexOfFirst { it.id == currentCourse.id }
                                                        .let { if (it < 0) 0 else it }
                                                    val nextIdx = (curIdx + 1) % compatible.size
                                                    preferences.selectedFlightCourseId = compatible[nextIdx].id
                                                    flightSessionKey++
                                                },
                                                onNavigateBackToMissions = {
                                                    currentScreen = AppScreen.FLIGHT_SELECT
                                                }
                                            )
                                        }
                                    }
                                }

                                AppScreen.BOAT_SELECT -> {
                                    BoatSelectScreen(
                                        preferences = preferences,
                                        onContinueToCourses = {
                                            currentScreen = AppScreen.BOAT_COURSE_SELECT
                                        },
                                        onBack = { currentScreen = AppScreen.MAIN_MENU }
                                    )
                                }

                                AppScreen.BOAT_COURSE_SELECT -> {
                                    BoatCourseSelectScreen(
                                        preferences = preferences,
                                        onSelectAndLaunch = { course ->
                                            preferences.selectedBoatCourseId = course.id
                                            boatSessionKey++
                                            currentScreen = AppScreen.BOAT_GAME
                                        },
                                        onOpenBoatSelect = {
                                            garageInitialAircraftTab = false
                                            garageInitialBoatTab = true
                                            garageReturnScreen = AppScreen.BOAT_COURSE_SELECT
                                            currentScreen = AppScreen.GARAGE
                                        },
                                        onBack = { currentScreen = AppScreen.MAIN_MENU }
                                    )
                                }

                                AppScreen.BOAT_GAME -> {
                                    val courses = BoatCourseCatalog.courses
                                    if (courses.isEmpty() || BoatCatalog.boats.isEmpty()) {
                                        currentScreen = AppScreen.MAIN_MENU
                                    } else {
                                        val currentCourse = BoatCourseCatalog.getCourseById(preferences.selectedBoatCourseId)
                                        val currentBoat = BoatCatalog.getBoatById(preferences.selectedBoatId)

                                        key(boatSessionKey) {
                                            BoatGameScreen(
                                                course = currentCourse,
                                                boat = currentBoat,
                                                preferences = preferences,
                                                onRestartRace = {
                                                    boatSessionKey++
                                                },
                                                onNavigateNextCourse = {
                                                    val curIdx = courses.indexOfFirst { it.id == currentCourse.id }
                                                        .let { if (it < 0) 0 else it }
                                                    val nextIdx = (curIdx + 1) % courses.size
                                                    preferences.selectedBoatCourseId = courses[nextIdx].id
                                                    boatSessionKey++
                                                },
                                                onNavigateBackToCourses = {
                                                    currentScreen = AppScreen.BOAT_COURSE_SELECT
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
