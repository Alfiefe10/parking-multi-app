package com.alfiefe.parking.ui

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/** Pide la ubicación la primera vez que hace falta y sigue con lo que se iba a hacer. */
@Composable
fun rememberLocationRequest(action: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(RequestMultiplePermissions()) { action() }
    return {
        if (context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED) {
            action()
        } else {
            ask.launch(arrayOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION))
        }
    }
}
