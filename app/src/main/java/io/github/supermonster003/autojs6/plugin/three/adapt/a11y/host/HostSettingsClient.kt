package io.github.supermonster003.autojs6.plugin.three.adapt.a11y.host

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import io.github.supermonster003.autojs6.plugin.three.adapt.a11y.settings.HostDarkModePolicy
import org.autojs.plugin.common.api.AutoJs6HostSettingsContract as Contract

internal enum class HostAvailability {
    AVAILABLE,
    NOT_INSTALLED,
    DISABLED,
    CONTRACT_UNAVAILABLE,
}

internal data class HostSettingsSnapshot(
    val hostVersionCode: Long,
    val hostVersionName: String,
    val themeColorPrimary: Int,
    val themeColorAccent: Int,
    val darkModePolicy: HostDarkModePolicy,
    val darkModeActive: Boolean,
    val languageTag: String,
    val resolvedLanguageTag: String,
)

internal data class HostSettingsResult(
    val availability: HostAvailability,
    val snapshot: HostSettingsSnapshot? = null,
) {
    init {
        require((availability == HostAvailability.AVAILABLE) == (snapshot != null))
    }

    val selectable: Boolean
        get() = availability == HostAvailability.AVAILABLE

    val installed: Boolean
        get() = availability != HostAvailability.NOT_INSTALLED
}

/**
 * The last host snapshot stored for the next process: a cache, not a user choice, so neither a
 * settings export nor a backup lists it. Pure JVM apart from the preferences.
 */
internal object HostSettingsCopy {
    const val FILE = "host-appearance"
    private const val KEY_VERSION_CODE = "versionCode"
    private const val KEY_VERSION_NAME = "versionName"
    private const val KEY_PRIMARY = "primary"
    private const val KEY_ACCENT = "accent"
    private const val KEY_DARK_MODE_POLICY = "darkModePolicy"
    private const val KEY_DARK = "dark"
    private const val KEY_LANGUAGE = "language"
    private const val KEY_RESOLVED_LANGUAGE = "resolvedLanguage"

    /** The preference entries of [snapshot]: Long, Int, Boolean or String values. */
    fun entries(snapshot: HostSettingsSnapshot): Map<String, Any> = linkedMapOf(
        KEY_VERSION_CODE to snapshot.hostVersionCode,
        KEY_VERSION_NAME to snapshot.hostVersionName,
        KEY_PRIMARY to snapshot.themeColorPrimary,
        KEY_ACCENT to snapshot.themeColorAccent,
        KEY_DARK_MODE_POLICY to snapshot.darkModePolicy.name,
        KEY_DARK to snapshot.darkModeActive,
        KEY_LANGUAGE to snapshot.languageTag,
        KEY_RESOLVED_LANGUAGE to snapshot.resolvedLanguageTag,
    )

    /** The stored copy, or null when a part is missing or malformed. */
    fun fromStored(values: Map<String, *>): HostSettingsSnapshot? {
        val policy = (values[KEY_DARK_MODE_POLICY] as? String)
            ?.let { name -> HostDarkModePolicy.entries.firstOrNull { it.name == name } } ?: return null
        return HostSettingsSnapshot(
            hostVersionCode = values[KEY_VERSION_CODE] as? Long ?: return null,
            hostVersionName = values[KEY_VERSION_NAME] as? String ?: return null,
            themeColorPrimary = values[KEY_PRIMARY] as? Int ?: return null,
            themeColorAccent = values[KEY_ACCENT] as? Int ?: return null,
            darkModePolicy = policy,
            darkModeActive = values[KEY_DARK] as? Boolean ?: return null,
            languageTag = values[KEY_LANGUAGE] as? String ?: return null,
            resolvedLanguageTag = values[KEY_RESOLVED_LANGUAGE] as? String ?: return null,
        )
    }

    /**
     * The copy for the first frame of a process. Of an AutoJs6 that follows the system only the
     * policy is old news: its night mode is the system's now, which may have changed since.
     */
    fun load(context: Context): HostSettingsSnapshot? = runCatching { fromStored(preferences(context).all) }.getOrNull()?.let { copy ->
        if (copy.darkModePolicy != HostDarkModePolicy.FOLLOW_SYSTEM) return@let copy
        val night = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        copy.copy(darkModeActive = night == Configuration.UI_MODE_NIGHT_YES)
    }

    /** Stores [snapshot]; null clears the copy, so a missing host falls back to the system. */
    fun store(context: Context, snapshot: HostSettingsSnapshot?) {
        val editor = preferences(context).edit().clear()
        snapshot?.let(::entries)?.forEach { (key, value) ->
            when (value) {
                is Long -> editor.putLong(key, value)
                is Int -> editor.putInt(key, value)
                is Boolean -> editor.putBoolean(key, value)
                else -> editor.putString(key, value.toString())
            }
        }
        editor.apply()
    }

    private fun preferences(context: Context) =
        (context.applicationContext ?: context).getSharedPreferences(FILE, Context.MODE_PRIVATE)
}

/**
 * Client for the read-only appearance snapshot AutoJs6 exposes to official plugins. Results are
 * read on a worker and published only by a live owner. Main-thread consumers read the snapshot.
 */
internal object HostSettingsClient {
    private val settingsUri: Uri = Uri.parse(Contract.CONTENT_URI)
    @Volatile private var cached: HostSettingsResult? = null

    /** Replaced by instrumentation only. */
    @Volatile internal var reader: (Context) -> HostSettingsResult = ::queryUncached
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    fun query(context: Context): HostSettingsResult =
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) cached(context) else runCatching { reader(context.applicationContext) }.getOrDefault(HostSettingsResult(HostAvailability.CONTRACT_UNAVAILABLE))

    /**
     * Before the first refresh of a process this is the copy the previous process stored, so a cold
     * start draws its first frame in the last AutoJs6 language, night mode and theme.
     */
    private fun cached(context: Context): HostSettingsResult = cached ?: HostSettingsCopy.load(context).let { copy ->
        if (copy == null) HostSettingsResult(HostAvailability.CONTRACT_UNAVAILABLE)
        else HostSettingsResult(HostAvailability.AVAILABLE, copy)
    }.also { cached = it }

    fun refresh(context: Context, result: (HostSettingsResult) -> Unit) {
        val app = context.applicationContext
        worker.execute { val next = runCatching { reader(app) }.getOrDefault(HostSettingsResult(HostAvailability.CONTRACT_UNAVAILABLE)); main.post { result(next) } }
    }

    /** Replaces the value in this process only (instrumentation). */
    fun publish(result: HostSettingsResult) { cached = result }

    /**
     * A refresh the resumed screen accepted: kept for this process and stored for the next one; a
     * host that cannot be read clears the copy, so a missing host still falls back to the system.
     */
    fun accept(context: Context, result: HostSettingsResult) {
        val changed = cached(context) != result
        cached = result
        if (changed) HostSettingsCopy.store(context, result.snapshot)
    }
    fun invalidate() { cached = HostSettingsResult(HostAvailability.CONTRACT_UNAVAILABLE) }

    fun inspectHostPackage(context: Context): HostAvailability {
        val packageManager = context.packageManager
        val applicationInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.getApplicationInfo(
                    Contract.HOST_PACKAGE_NAME,
                    PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                packageManager.getApplicationInfo(Contract.HOST_PACKAGE_NAME, PackageManager.MATCH_DISABLED_COMPONENTS)
            }
        }.getOrNull() ?: return HostAvailability.NOT_INSTALLED
        val enabled = when (packageManager.getApplicationEnabledSetting(Contract.HOST_PACKAGE_NAME)) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
            -> false
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> applicationInfo.enabled
        }
        return if (enabled) HostAvailability.AVAILABLE else HostAvailability.DISABLED
    }

    private fun queryUncached(context: Context): HostSettingsResult {
        val installed = inspectHostPackage(context)
        if (installed != HostAvailability.AVAILABLE) return HostSettingsResult(installed)
        val bundle = runCatching {
            context.contentResolver.call(settingsUri, Contract.METHOD_GET_SETTINGS, null, null)
        }.getOrNull() ?: return HostSettingsResult(HostAvailability.CONTRACT_UNAVAILABLE)
        val snapshot = runCatching {
            require(!bundle.hasFileDescriptors())
            @Suppress("DEPRECATION")
            val typesValid = bundle.get(Contract.KEY_DARK_MODE_ACTIVE) is Boolean && bundle.get(Contract.KEY_THEME_COLOR_PRIMARY) is Int && bundle.get(Contract.KEY_THEME_COLOR_ACCENT) is Int
            require(typesValid)
            val resolvedTag = requireNotNull(bundle.getString(Contract.KEY_RESOLVED_LANGUAGE_TAG))
            require(resolvedTag.length in 2..80 && resolvedTag.matches(Regex("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*")) && java.util.Locale.forLanguageTag(resolvedTag).language.isNotBlank())
            require(bundle.getInt(Contract.KEY_PROTOCOL_VERSION, 0) == Contract.PROTOCOL_VERSION)
            require(bundle.getString(Contract.KEY_HOST_PACKAGE_NAME) == Contract.HOST_PACKAGE_NAME)
            require(bundle.containsKey(Contract.KEY_THEME_COLOR_PRIMARY))
            require(bundle.containsKey(Contract.KEY_THEME_COLOR_ACCENT))
            HostSettingsSnapshot(
                hostVersionCode = bundle.getLong(Contract.KEY_HOST_VERSION_CODE, 0L),
                hostVersionName = bundle.getString(Contract.KEY_HOST_VERSION_NAME).orEmpty(),
                themeColorPrimary = bundle.getInt(Contract.KEY_THEME_COLOR_PRIMARY),
                themeColorAccent = bundle.getInt(Contract.KEY_THEME_COLOR_ACCENT),
                darkModePolicy = HostDarkModePolicy.valueOf(bundle.getString(Contract.KEY_DARK_MODE_POLICY).orEmpty()),
                darkModeActive = bundle.getBoolean(Contract.KEY_DARK_MODE_ACTIVE),
                languageTag = bundle.getString(Contract.KEY_LANGUAGE_TAG).orEmpty(),
                resolvedLanguageTag = bundle.getString(Contract.KEY_RESOLVED_LANGUAGE_TAG).orEmpty(),
            )
        }.getOrNull() ?: return HostSettingsResult(HostAvailability.CONTRACT_UNAVAILABLE)
        return HostSettingsResult(HostAvailability.AVAILABLE, snapshot)
    }
}
