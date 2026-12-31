package com.alfiefe.parking

import android.content.Context
import androidx.core.content.edit

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("ajustes", Context.MODE_PRIVATE)
    private val legacy = context.getSharedPreferences("parking_settings", Context.MODE_PRIVATE)

    var legacyImported: Boolean
        get() = prefs.getBoolean("importado", false)
        set(value) = prefs.edit(commit = true) { putBoolean("importado", value) }

    val legacyZones: String? get() = legacy.getString("zonas_sin_guardado", null)

    /** Buscar el nombre de la calle manda la posición fuera del móvil: por eso se puede apagar. */
    var streetNames: Boolean
        get() = prefs.getBoolean("calles", legacy.getBoolean("direccion_y_mapa", true))
        set(value) = prefs.edit { putBoolean("calles", value) }
}
