package dev.dsh.mobile.mesh.connection

import android.os.Build
import dev.dsh.mobile.mesh.BuildConfig
import dev.dsh.mobile.mesh.core.wire.dto.DeviceBrowserDetailsReport
import dev.dsh.mobile.mesh.core.wire.dto.DeviceBrowserInfo
import okhttp3.OkHttpClient

/** Name shown for this app in the Host device directory, where browsers report their own name. */
internal const val HARNESS_APP_BROWSER_NAME = "DSH Mobile Mesh"

private val NUMERIC_VERSION = Regex("^\\d+(?:\\.\\d+)*$")

private fun platformName(): String = "Android"

private fun platformVersion(): String? = runCatching { Build.VERSION.RELEASE }
    .getOrNull()
    ?.trim()
    ?.takeIf { NUMERIC_VERSION.matches(it) }

private fun deviceModel(): String? = runCatching { Build.MODEL }
    .getOrNull()
    ?.filterNot { it.isISOControl() || it == '"' || it == '\\' }
    ?.trim()
    ?.take(128)
    ?.takeIf { it.isNotBlank() }

private fun appVersion(): String = BuildConfig.VERSION_NAME

/**
 * Request headers the Host uses to classify this phone as an Android client.
 *
 * The Host reads User-Agent and Client Hints when it creates a login or pairing identity. OkHttp
 * would otherwise send only its library token, so the directory stores an unknown device with no
 * platform or model and the Remote connection panel has nothing to display.
 */
internal fun harnessDeviceHeaders(): Map<String, String> = buildMap {
    put("User-Agent", "$HARNESS_APP_BROWSER_NAME/${appVersion()}")
    put("sec-ch-ua-platform", "\"${platformName()}\"")
    put("sec-ch-ua-mobile", "?1")
    deviceModel()?.let { put("sec-ch-ua-model", "\"$it\"") }
    platformVersion()?.let { put("sec-ch-ua-platform-version", "\"$it\"") }
}

/** Page-reported display fields accepted by `deviceHub/reportBrowserDetails`. */
internal fun currentDeviceBrowserDetailsReport(): DeviceBrowserDetailsReport = DeviceBrowserDetailsReport(
    platform = platformName(),
    platformVersion = platformVersion(),
    model = deviceModel(),
    browser = DeviceBrowserInfo(
        name = HARNESS_APP_BROWSER_NAME,
        version = appVersion().takeIf { NUMERIC_VERSION.matches(it) },
    ),
)

/**
 * A Host request client that carries this app's device description.
 *
 * The Host signs the platform and kind into browser cookies and derives the rest from the request
 * that creates or presents them; keeping both on the same client means the pairing, QR and token
 * exchanges all produce the same directory identity.
 */
internal fun OkHttpClient.forHarnessEndpoint(host: HostConfig): OkHttpClient {
    val headers = harnessDeviceHeaders()
    return forTlsEndpoint(host).newBuilder()
        .addInterceptor { chain ->
            val builder = chain.request().newBuilder()
            headers.forEach { (name, value) -> builder.header(name, value) }
            chain.proceed(builder.build())
        }
        .build()
}
