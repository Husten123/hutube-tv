package de.hutube.tv.ui

import java.util.Locale

object Format {
    fun duration(sec: Long): String {
        if (sec <= 0) return ""
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) String.format(Locale.GERMANY, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.GERMANY, "%d:%02d", m, s)
    }

    fun durationMs(ms: Long) = duration(ms / 1000).ifEmpty { "0:00" }

    fun count(n: Long): String = when {
        n < 0 -> ""
        n < 1_000 -> "$n"
        n < 1_000_000 -> String.format(Locale.GERMANY, "%.1f Tsd.", n / 1_000.0).replace(",0 ", " ")
        n < 1_000_000_000 -> String.format(Locale.GERMANY, "%.1f Mio.", n / 1_000_000.0).replace(",0 ", " ")
        else -> String.format(Locale.GERMANY, "%.1f Mrd.", n / 1_000_000_000.0).replace(",0 ", " ")
    }

    fun views(n: Long): String = if (n < 0) "" else "${count(n)} Aufrufe"

    fun bytes(b: Long): String = when {
        b <= 0 -> "–"
        b < 1024 * 1024 -> String.format(Locale.GERMANY, "%.0f KB", b / 1024.0)
        b < 1024L * 1024 * 1024 -> String.format(Locale.GERMANY, "%.1f MB", b / (1024.0 * 1024))
        else -> String.format(Locale.GERMANY, "%.2f GB", b / (1024.0 * 1024 * 1024))
    }

    fun subtitle(uploader: String, views: Long, date: String): String =
        listOf(uploader, views(views), date(date)).filter { it.isNotBlank() }.joinToString(" · ")

    /**
     * Macht aus "2026-11-24T06:02:29-08:00" bzw. "2026-11-24" etwas Lesbares:
     * "vor 13 Stunden", "vor 3 Tagen" oder "24.11.2026". Andere Texte ("vor 2 Tagen") bleiben.
     */
    fun date(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty() || !s.first().isDigit() || !s.contains('-')) return s
        val instant = runCatching { java.time.OffsetDateTime.parse(s).toInstant() }.getOrNull()
            ?: runCatching { java.time.Instant.parse(s) }.getOrNull()
            ?: runCatching { java.time.LocalDate.parse(s.take(10)).atStartOfDay(java.time.ZoneId.systemDefault()).toInstant() }.getOrNull()
            ?: return s
        val diff = java.time.Duration.between(instant, java.time.Instant.now())
        val min = diff.toMinutes()
        return when {
            min < 0 -> "geplant"
            min < 60 -> if (min <= 1) "vor 1 Minute" else "vor $min Minuten"
            min < 60 * 24 -> (min / 60).let { if (it == 1L) "vor 1 Stunde" else "vor $it Stunden" }
            min < 60 * 24 * 7 -> (min / 1440).let { if (it == 1L) "vor 1 Tag" else "vor $it Tagen" }
            else -> java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy")
                .format(instant.atZone(java.time.ZoneId.systemDefault()))
        }
    }

    /**
     * Relative Zeitangabe auf Deutsch: übersetzt YouTubes englische Angaben
     * ("3 hours ago", "1 month ago (edited)") und wandelt Datumswerte um.
     */
    fun relativeDe(raw: String): String {
        val s = raw.trim()
        val edited = s.contains("(edited)", true) || s.contains("(bearbeitet)", true)
        val core = s.replace(Regex("\\((edited|bearbeitet)\\)", RegexOption.IGNORE_CASE), "").trim()
        val m = Regex("^(\\d+|a|an)\\s+(second|minute|hour|day|week|month|year)s?\\s+ago$", RegexOption.IGNORE_CASE).find(core)
        val out = if (m != null) {
            val n = m.groupValues[1].toIntOrNull() ?: 1
            val unit = m.groupValues[2].lowercase()
            val (one, many) = when (unit) {
                "second" -> "Sekunde" to "Sekunden"
                "minute" -> "Minute" to "Minuten"
                "hour" -> "Stunde" to "Stunden"
                "day" -> "Tag" to "Tagen"
                "week" -> "Woche" to "Wochen"
                "month" -> "Monat" to "Monaten"
                else -> "Jahr" to "Jahren"
            }
            "vor $n ${if (n == 1) one else many}"
        } else date(core)
        return if (edited) "$out (bearbeitet)" else out
    }
}
