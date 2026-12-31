package universe.constellation.orion.viewer

import android.content.res.Resources
import androidx.core.os.ConfigurationCompat
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import java.text.Collator
import java.util.Locale

internal fun Resources.translatorCredits(): CharSequence {
    val appLocale = ConfigurationCompat.getLocales(configuration)[0] ?: Locale.getDefault()
    // Orion uses "ua" for its Ukrainian resources. Android's language data uses "uk".
    val displayLocale = if (appLocale.language == "ua") Locale("uk") else appLocale
    val code = getString(R.string.about_translation_and_code)

    // Keep names as credited in the project and the original Weblate commits.
    val translators = listOf(
        Locale("be") to "Yauheni Rusakou",
        Locale("ca") to "Jordi Cambrells",
        Locale("cs") to "Amerey",
        Locale("de") to "Johannes Römer, J. Lavoie, Ettore Atalan, Pierre-de-la-Verre",
        Locale("es") to "Marc Armengol, gallegonovato, Nicolás Pérez",
        Locale("et") to "Priit Jõerüüt",
        Locale("fr") to "Claude Dellacherie, J. Lavoie, tututcd",
        Locale("he") to "Alexander Goldberg",
        Locale("it") to "Alberto Pettarin, J. Lavoie, angerangel",
        Locale("lv") to "Coool",
        Locale("nb") to "Allan Nordhøy",
        Locale("pt") to "ssantos",
        Locale("pt", "BR") to "azedudu",
        Locale("ru") to "SpellCaster, gfbdrgng, Ivan Smoliakov",
        Locale("sk") to "Miroslav Šotek",
        Locale("sv") to "Kristoffer Grundström, Daniel Nylander",
        Locale("ta") to "தமிழ்நேரம்",
        Locale("th") to "Jiraroj Leelarattanawong",
        Locale("tr") to "Ali Beyaz, Oğuz Ersen",
        Locale("uk") to "Yuriy Chorniy, Nazar, ShulhaCorporation",
        Locale("vi") to "Ngo Lam Bao An",
        Locale("zh") to "Bruce Li ($code), poi, ZenKappaMoon, 大王叫我来巡山",
        Locale("zh", "TW") to "hugoalh"
    )

    val collator = Collator.getInstance(displayLocale)
    val groups = translators.map { (locale, names) ->
        locale.getDisplayName(displayLocale).replaceFirstChar { it.titlecase(displayLocale) } to names
    }.sortedWith { a, b -> collator.compare(a.first, b.first) }

    return buildSpannedString {
        for ((language, names) in groups) {
            if (isNotEmpty()) append("\n\n")
            bold { append(language) }
            append('\n').append(names)
        }
    }
}
