package com.alfiefe.parking.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
    }

    companion object {
        const val CAR_ID = "coche"
    }
}

@Composable
private fun Screens(model: AppModel) {
    val stack by model.stack.collectAsStateWithLifecycle()
    val cars by model.cars.collectAsStateWithLifecycle()
    val list = cars ?: return
    BackHandler(enabled = stack.isNotEmpty()) { model.back() }

    when (val screen = stack.lastOrNull()) {
        Screen.AddCar -> AddCarScreen(model)
        Screen.Settings -> SettingsScreen(model)
        is Screen.OneCar -> {
            val car = list.firstOrNull { it.car.id == screen.carId }
            if (car != null) CarScreen(model, car, isHome = false) else CarsScreen(model, list)
        }

        // Con un solo coche no hay nada que elegir.
        null -> if (list.size == 1) CarScreen(model, list.single(), isHome = true) else CarsScreen(model, list)
    }
}
