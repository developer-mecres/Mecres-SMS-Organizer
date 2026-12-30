package com.mecres.smsorganizer

import android.content.Context
import android.text.TextUtils
import android.view.View
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.l10n.AppLanguages
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/**
 * 120 languages (Dec 30 2026): with only the language set, as a phone would, Android finds that language's own
 * folder (not English, not a neighbour), including the b+ folders (b+es+419, b+sr+Latn, b+zh+Hans) and the
 * three-letter codes (ckb, kok, mai, ...), and the right-to-left languages lay out right to left.
 */
@RunWith(RobolectricTestRunner::class)
class AllLanguagesResolveTest {
    private fun expected(qualifier: String, key: String): String {
        val dir = File("src/main/res/values-$qualifier")
        for (f in dir.listFiles()!!) {
            val list = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).getElementsByTagName("string")
            for (i in 0 until list.length) {
                val n = list.item(i)
                if (n.attributes.getNamedItem("name").nodeValue == key) return n.textContent.replace("\\'", "'").replace("\\\"", "\"")
            }
        }
        error("$key not in $dir")
    }

    @Test fun everyLanguageResolvesToItsOwnFolder() {
        val problems = mutableListOf<String>()
        for (lang in AppLanguages.all.filter { it.tag != "en" }) {
            RuntimeEnvironment.setQualifiers(lang.resourceQualifier)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val shown = context.getString(R.string.common_ad_free_full)
            if (shown != expected(lang.resourceQualifier, "common_ad_free_full")) problems += "${lang.tag}: shows '${shown.take(40)}'"
            // What Android derives from the language itself (likely script), as a phone set to it would.
            val rtl = TextUtils.getLayoutDirectionFromLocale(Locale.forLanguageTag(lang.tag)) == View.LAYOUT_DIRECTION_RTL
            if (rtl != lang.isRtl) problems += "${lang.tag}: layout direction ${if (rtl) "RTL" else "LTR"}"
        }
        assertWithMessage("languages that do not resolve").that(problems).isEmpty()
    }
}
