package com.alfiefe.parking

import android.content.Context
import android.net.Uri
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

    /** Ya ha pasado por la pantalla de permisos, los haya dado o no. */
    var setupSeen: Boolean
        get() = prefs.getBoolean("permisos_vistos", false)
        set(value) = prefs.edit { putBoolean("permisos_vistos", value) }

    // --- Copia automática ---

    val backupFolder: Uri? get() = prefs.getString("copia_carpeta", null)?.let(Uri::parse)
    val backupAt: Long? get() = prefs.getLong("copia_hora", 0).takeIf { it > 0 }

    /** Qué datos llevaba la última: si no han cambiado, no se repite. */
    val backupMark: String? get() = prefs.getString("copia_huella", null)

    var backupFailed: Boolean
        get() = prefs.getBoolean("copia_fallida", false)
        set(value) = prefs.edit { putBoolean("copia_fallida", value) }

    fun setBackupFolder(tree: Uri?) = prefs.edit {
        listOf("copia_carpeta", "copia_hora", "copia_huella", "copia_fallida").forEach(::remove)
        if (tree != null) putString("copia_carpeta", tree.toString())
    }

    fun backupDone(mark: String, at: Long) = prefs.edit {
        putString("copia_huella", mark)
        putLong("copia_hora", at)
        remove("copia_fallida")
    }
}
