package com.noirplus.tv.ui

import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf

/** Apagado automático: para el vídeo a una hora o al acabar lo que se está viendo. Vale también con el vídeo en pequeño. */
object Sleep {
    /** Hora a la que se para (0 = ninguna). */
    val at = mutableLongStateOf(0L)
    /** Minutos elegidos (para marcar la opción). */
    var minutes = 0
        private set
    /** Al acabar el capítulo o la película. */
    val atEnd = mutableStateOf(false)
    /** Ya se ha parado: pantalla en negro hasta que se pulse algo. */
    val fired = mutableStateOf(false)

    fun inMinutes(m: Int) { clear(); minutes = m; at.longValue = System.currentTimeMillis() + m * 60_000L }
    fun whenEnds() { clear(); atEnd.value = true }
    fun fire() { clear(); fired.value = true }
    fun clear() { at.longValue = 0L; minutes = 0; atEnd.value = false; fired.value = false }
    /** Lo que falta, para el botón. */
    fun label(): String = when {
        atEnd.value -> "Al acabar"
        at.longValue > 0 -> "${((at.longValue - System.currentTimeMillis() + 59_000L) / 60_000L).coerceAtLeast(1)} min"
        else -> ""
    }
}
