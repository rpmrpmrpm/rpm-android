package com.rpm.player.phone.upload

import android.content.res.Resources
import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.ceil

/** The app's texts, as the upload's rules ask for them. The rules are plain functions, and a test gives them words of
 * its own. */
interface Words {
    fun of(id: Int, vararg args: String): String

    /** A length in whole minutes as words: "35 minutes", "3 hours, 10 minutes". */
    fun time(minutes: Int): String

    /** [one] for a count of 1, which takes no count, and [many] with the count before [args] otherwise. */
    fun count(count: Int, one: Int, many: Int, vararg args: String): String =
        if (count == 1) of(one, *args) else of(many, number(count), *args)
}

/** The app's words in the language the app shows now. */
class AppWords(private val resources: Resources) : Words {
    override fun of(id: Int, vararg args: String): String = resources.getString(id, *args)

    override fun time(minutes: Int): String {
        val parts = buildList {
            if (minutes >= 60) add(Measure(minutes / 60, MeasureUnit.HOUR))
            if (minutes % 60 > 0 || minutes < 60) add(Measure(minutes % 60, MeasureUnit.MINUTE))
        }
        return MeasureFormat.getInstance(resources.configuration.locales[0], MeasureFormat.FormatWidth.WIDE).formatMeasures(*parts.toTypedArray())
    }
}

@Composable
fun rememberWords(): Words {
    val resources = LocalContext.current.resources
    return remember(resources, LocalConfiguration.current) { AppWords(resources) }
}

/** A count as the phone's language writes it: "1,284". */
internal fun number(count: Int): String = NumberFormat.getIntegerInstance(Locale.getDefault()).format(count)

/** A time left in whole minutes, rounded up, at least one. */
internal fun minutes(seconds: Double): Int = ceil(seconds / 60).toInt().coerceAtLeast(1)
