package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import android.content.res.Configuration
import androidx.annotation.StringRes
import dev.dsh.mobile.mesh.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The auto-review preset reaches the app as its bare wire id `auto`, so both its label and its
 * confirmation dialog are local copy. Every supported locale must carry that copy instead of
 * falling back to English, and the label must never be the raw id.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class PermissionPresetLabelTest {
    @Test
    fun `the auto preset label is translated in every supported locale`() {
        assertEquals("Auto review", string(R.string.permission_auto, Locale.ENGLISH))
        assertEquals("自动审查", string(R.string.permission_auto, Locale.SIMPLIFIED_CHINESE))
        val english = string(R.string.permission_auto, Locale.ENGLISH)
        supportedLocales().forEach { locale ->
            assertNotEquals("permission_auto is still untranslated for $locale", english, string(R.string.permission_auto, locale))
        }
    }

    @Test
    fun `the auto confirmation matches the Web client copy`() {
        assertEquals("确认启用自动审查（实验）？", string(R.string.permission_auto_confirm_title, Locale.SIMPLIFIED_CHINESE))
        assertEquals("启用自动审查", string(R.string.permission_auto_confirm_enable, Locale.SIMPLIFIED_CHINESE))
        assertEquals("Enable Auto review (experimental)?", string(R.string.permission_auto_confirm_title, Locale.ENGLISH))
        assertEquals("Enable Auto review", string(R.string.permission_auto_confirm_enable, Locale.ENGLISH))
    }

    private fun string(@StringRes id: Int, locale: Locale): String {
        val context = RuntimeEnvironment.getApplication()
        val configuration = Configuration(context.resources.configuration).apply { setLocale(locale) }
        return context.createConfigurationContext(configuration).getString(id)
    }

    private fun supportedLocales(): List<Locale> = listOf(
        Locale.SIMPLIFIED_CHINESE,
        Locale("hi"),
        Locale("es"),
        Locale("fr"),
        Locale("ar"),
        Locale("bn"),
        Locale("pt"),
        Locale("ru"),
        Locale("th"),
        Locale("ur"),
    )
}
