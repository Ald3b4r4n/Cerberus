package cerberus.ui

import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToLong

/**
 * Números, tamanhos e datas em português, iguais no PC e no Android.
 *
 * Não usa os formatos regionais do Java: o instalador do Windows leva um Java reduzido, sem os
 * dados do português, e o texto sairia no formato americano.
 */
object Format {
    private val months = listOf("jan.", "fev.", "mar.", "abr.", "mai.", "jun.", "jul.", "ago.", "set.", "out.", "nov.", "dez.")

    fun count(n: Long): String = (if (n < 0) "-" else "") + n.toString().removePrefix("-").reversed().chunked(3).joinToString(".").reversed()
    fun count(n: Int): String = count(n.toLong())

    /** `plural(1, "arquivo", "arquivos")` = "1 arquivo" */
    fun plural(n: Long, one: String, many: String) = "${count(n)} ${if (n == 1L) one else many}"
    fun plural(n: Int, one: String, many: String) = plural(n.toLong(), one, many)

    fun size(bytes: Long): String {
        if (bytes < 1024) return plural(bytes, "byte", "bytes")
        var v = bytes / 1024.0
        val units = listOf("KB", "MB", "GB", "TB")
        var i = 0
        while (v >= 1000 && i < units.lastIndex) { v /= 1024; i++ }
        val tenths = (v * 10).roundToLong()
        return if (tenths >= 1000) "${count(v.roundToLong())} ${units[i]}" else "${tenths / 10},${tenths % 10} ${units[i]}"
    }

    fun duration(millis: Long): String {
        val s = millis / 1000
        return when {
            s < 1 -> "menos de 1 s"
            s < 60 -> "$s s"
            s < 3600 -> "${s / 60} min ${s % 60} s"
            else -> "${s / 3600} h ${s % 3600 / 60} min"
        }
    }

    fun moment(millis: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        val at = Instant.ofEpochMilli(millis).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val hour = "${at.hour}".padStart(2, '0') + ":" + "${at.minute}".padStart(2, '0')
        return when (at.toLocalDate()) {
            today -> "hoje às $hour"
            today.minusDays(1) -> "ontem às $hour"
            else -> "${at.dayOfMonth} de ${months[at.monthValue - 1]}" + (if (at.year == today.year) "" else " de ${at.year}") + " às $hour"
        }
    }
}
