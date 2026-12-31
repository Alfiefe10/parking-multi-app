package com.alfiefe.parking.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openFrom(intent)
        setContent { ParkingTheme { Screens(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refreshStatus()
    }

    private fun openFrom(intent: Intent) {
        intent.getStringExtra(CAR_ID)?.let { model.open(Screen.OneCar(it)) }
        if (intent.action == Intent.ACTION_SEND) {
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(model::restoreBackup)
        }
    }

    companion object {
        const val CAR_ID = "coche"
    }
}

@Composable
private fun Screens(model: AppModel) {
    val stack by model.stack.collectAsStateWithLifecycle()
    val cars by model.cars.collectAsStateWithLifecycle()
    val missing by model.missing.collectAsStateWithLifecycle()
    val setup by model.setup.collectAsStateWithLifecycle()
    val list = cars ?: return
    val pending = missing ?: return
    if (setup) {
        SetupScreen(model, pending)
        return
    }
    val screen = stack.lastOrNull()
    val opened = (screen as? Screen.OneCar)?.let { open -> list.firstOrNull { it.car.id == open.carId } }
    // Con un solo coche no hay nada que elegir: su pantalla es el inicio.
    val only = list.singleOrNull()
    val atHome = screen == null || (screen is Screen.OneCar && only != null)
    BackHandler(enabled = !atHome) { model.back() }

    when {
        screen == Screen.AddCar -> AddCarScreen(model)
        screen == Screen.Settings -> SettingsScreen(model)
        only != null -> CarScreen(model, only, isHome = true)
        opened != null -> CarScreen(model, opened, isHome = false)
        else -> CarsScreen(model, list)
    }
}
