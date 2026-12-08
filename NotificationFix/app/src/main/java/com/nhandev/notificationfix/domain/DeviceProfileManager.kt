package com.nhandev.notificationfix.domain

import android.content.Context
import android.os.Build
import android.util.Log

/**
 * Broad OEM & OS family classification used to tailor exact protection layers
 * across Xiaomi phones/pads (HyperOS 1..4.0.6.0+), Lenovo tablets (ZUI/ZUXOS),
 * and other Android ROMs.
 */
enum class DeviceFamily {
    XIAOMI_HYPEROS_4,
    XIAOMI_HYPEROS_3,
    XIAOMI_HYPEROS_2,
    XIAOMI_HYPEROS_LEGACY,
    LENOVO_ZUI,
    OTHER_ANDROID,
}

data class DeviceProfile(
    val family: DeviceFamily,
    val displayName: String,
    val brand: String,
    val modelCode: String,
    val osVersionLabel: String,
    val androidRelease: String,
    val sdkVersion: Int,
    val socModel: String,
    val isTablet: Boolean,
    val badgeLabel: String,
    val architectureSummary: String,
    val isXiaomi: Boolean,
    val isLenovoZui: Boolean,
    val supportsMillet: Boolean,
    val supportsGreezer: Boolean,
    val supportsHyperOs34Ops: Boolean,
    val supportsMilletFreezeMode: Boolean,
    val preferredStandbyBucket: String,
    val requiredAppOps: List<String>,
)

/**
 * Hardware & ROM profiler using ONE single batched getprop call (zero shell fork spam).
 * Accurately reads HyperOS 4.0.6.0 (`ro.mi.os.version.name` / `ro.build.version.incremental`)
 * as well as Lenovo ZUI / ZUXOS tablets (`ro.com.zui.version` / `ro.zui.version`).
 */
class DeviceProfileManager(
    private val context: Context,
    private val shell: ShellExecutor,
) {
    companion object {
        private const val TAG = "DeviceProfile"
    }

    @Volatile
    private var cachedProfile: DeviceProfile? = null

    fun detectDeviceProfile(forceRefresh: Boolean = false): DeviceProfile {
        if (!forceRefresh) cachedProfile?.let { return it }

        val props = readSystemPropsBatched()

        val brand = (props["brand"].orEmpty().ifBlank { Build.BRAND }).uppercase()
        val manufacturer = (props["manufacturer"].orEmpty().ifBlank { Build.MANUFACTURER }).uppercase()
        val modelRaw = props["model"].orEmpty().ifBlank { Build.MODEL }
        val marketName = props["marketname"].orEmpty()
        val miOsVersion = props["mi_os_ver"].orEmpty()
        val miuiVersion = props["miui_ver"].orEmpty()
        val incremental = props["incremental"].orEmpty().ifBlank { Build.VERSION.INCREMENTAL }
        val zuiVersion = props["zui_ver"].orEmpty().ifBlank { props["zui_ver2"].orEmpty() }
        val displayId = props["display_id"].orEmpty().ifBlank { Build.DISPLAY }
        val socModel = props["soc"].orEmpty().ifBlank {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else ""
        }
        val androidRelease = props["android_rel"].orEmpty().ifBlank { Build.VERSION.RELEASE }
        val sdkInt = Build.VERSION.SDK_INT

        val swDp = context.resources.configuration.smallestScreenWidthDp
        val modelUpper = "$modelRaw $marketName".uppercase()
        val isTablet = swDp >= 600 ||
            modelUpper.contains("PAD") ||
            modelUpper.contains("TAB") ||
            modelUpper.contains("Y700") ||
            modelUpper.contains("XIAOXIN") ||
            modelUpper.startsWith("TB")

        val isXiaomi = brand.contains("XIAOMI") ||
            brand.contains("REDMI") ||
            brand.contains("POCO") ||
            manufacturer.contains("XIAOMI") ||
            miOsVersion.isNotBlank() ||
            miuiVersion.isNotBlank()

        val isLenovo = brand.contains("LENOVO") ||
            manufacturer.contains("LENOVO") ||
            zuiVersion.isNotBlank() ||
            displayId.contains("ZUI", ignoreCase = true) ||
            displayId.contains("ZUXOS", ignoreCase = true)

        // Extract exact HyperOS version string (e.g. "OS4.0.6.0", "OS3.0.1.0", "OS2.0.104.0")
        val hyperOsRaw = extractHyperOsVersion(miOsVersion, incremental, miuiVersion, displayId)
        val hyperOsMajor = parseMajorVersion(hyperOsRaw)

        val family = when {
            isXiaomi && (hyperOsMajor >= 4 || sdkInt >= 36) -> DeviceFamily.XIAOMI_HYPEROS_4
            isXiaomi && hyperOsMajor == 3 -> DeviceFamily.XIAOMI_HYPEROS_3
            isXiaomi && (hyperOsMajor == 2 || miuiVersion.equals("V816", ignoreCase = true)) ->
                DeviceFamily.XIAOMI_HYPEROS_2
            isXiaomi -> DeviceFamily.XIAOMI_HYPEROS_LEGACY
            isLenovo -> DeviceFamily.LENOVO_ZUI
            else -> DeviceFamily.OTHER_ANDROID
        }

        val prettyName = when {
            marketName.isNotBlank() -> marketName
            else -> "$brand $modelRaw".trim()
        }

        val osLabel = when {
            isXiaomi && hyperOsRaw.isNotBlank() -> "HyperOS $hyperOsRaw"
            isXiaomi -> "HyperOS / MIUI"
            isLenovo && zuiVersion.isNotBlank() -> "ZUI $zuiVersion"
            isLenovo && displayId.contains("ZUXOS", ignoreCase = true) -> "Lenovo ZUXOS"
            isLenovo -> "Lenovo ZUI"
            else -> "Android $androidRelease"
        }

        val baseAospOps = listOf(
            "RUN_IN_BACKGROUND",
            "RUN_ANY_IN_BACKGROUND",
            "WAKE_LOCK",
            "POST_NOTIFICATION",
            "START_FOREGROUND",
            "SCHEDULE_EXACT_ALARM",
            "USE_EXACT_ALARM",
            "SYSTEM_ALERT_WINDOW",
            "USE_FULL_SCREEN_INTENT",
        )

        val xiaomiBaseOps = listOf(
            "10007", // BOOT_COMPLETED
            "10008", // MIUI Autostart
            "10021", // Background Start Activity (Zalo incoming call screen)
            "10023", // Foreground Service
            "10053", // Autostart switch
        )

        val hyperOs34Ops = listOf(
            "10006", // Force stop protection
            "10012", // Background process limit exemption
            "10016", // Background data restriction bypass
            "10062", // Background network restriction bypass (HyperOS 3/4)
            "10065", // Per-app battery saver bypass (HyperOS 3/4)
        )

        val profile = when (family) {
            DeviceFamily.XIAOMI_HYPEROS_4 -> DeviceProfile(
                family = family,
                displayName = prettyName,
                brand = brand,
                modelCode = modelRaw,
                osVersionLabel = osLabel,
                androidRelease = androidRelease,
                sdkVersion = sdkInt,
                socModel = socModel,
                isTablet = isTablet,
                badgeLabel = if (isTablet) "HyperOS 4 · Tablet" else "HyperOS 4 · 8 Lớp",
                architectureSummary = "HyperOS 4 Greezer/MILLET + Full-Screen Call + microG MCS + Netpolicy",
                isXiaomi = true,
                isLenovoZui = false,
                supportsMillet = true,
                supportsGreezer = true,
                supportsHyperOs34Ops = true,
                supportsMilletFreezeMode = true,
                preferredStandbyBucket = "exempted",
                requiredAppOps = baseAospOps + xiaomiBaseOps + hyperOs34Ops,
            )

            DeviceFamily.XIAOMI_HYPEROS_3 -> DeviceProfile(
                family = family,
                displayName = prettyName,
                brand = brand,
                modelCode = modelRaw,
                osVersionLabel = osLabel,
                androidRelease = androidRelease,
                sdkVersion = sdkInt,
                socModel = socModel,
                isTablet = isTablet,
                badgeLabel = if (isTablet) "HyperOS 3 · Tablet" else "HyperOS 3 · 8 Lớp",
                architectureSummary = "HyperOS 3 Next-Gen Greezer + MILLET + Full-Screen Call + microG",
                isXiaomi = true,
                isLenovoZui = false,
                supportsMillet = true,
                supportsGreezer = true,
                supportsHyperOs34Ops = true,
                supportsMilletFreezeMode = true,
                preferredStandbyBucket = "exempted",
                requiredAppOps = baseAospOps + xiaomiBaseOps + hyperOs34Ops,
            )

            DeviceFamily.XIAOMI_HYPEROS_2,
            DeviceFamily.XIAOMI_HYPEROS_LEGACY -> DeviceProfile(
                family = family,
                displayName = prettyName,
                brand = brand,
                modelCode = modelRaw,
                osVersionLabel = osLabel,
                androidRelease = androidRelease,
                sdkVersion = sdkInt,
                socModel = socModel,
                isTablet = isTablet,
                badgeLabel = if (isTablet) "HyperOS · Tablet" else "HyperOS · MILLET",
                architectureSummary = "HyperOS Aurogon/MILLET Immunity + Zalo VoIP + microG FCM",
                isXiaomi = true,
                isLenovoZui = false,
                supportsMillet = true,
                supportsGreezer = true,
                supportsHyperOs34Ops = sdkInt >= 35,
                supportsMilletFreezeMode = false,
                preferredStandbyBucket = "exempted",
                requiredAppOps = baseAospOps + xiaomiBaseOps + if (sdkInt >= 35) hyperOs34Ops else emptyList(),
            )

            DeviceFamily.LENOVO_ZUI -> DeviceProfile(
                family = family,
                displayName = prettyName,
                brand = brand,
                modelCode = modelRaw,
                osVersionLabel = osLabel,
                androidRelease = androidRelease,
                sdkVersion = sdkInt,
                socModel = socModel,
                isTablet = isTablet,
                badgeLabel = if (isTablet) "Lenovo Tablet · ZUI" else "Lenovo · ZUI",
                architectureSummary = "Lenovo ZUI Doze + Standby Exempted + Netpolicy TCP + microG/Zalo",
                isXiaomi = false,
                isLenovoZui = true,
                supportsMillet = false,
                supportsGreezer = false,
                supportsHyperOs34Ops = false,
                supportsMilletFreezeMode = false,
                preferredStandbyBucket = "exempted",
                requiredAppOps = baseAospOps + listOf("AUTO_START", "BOOT_COMPLETED"),
            )

            DeviceFamily.OTHER_ANDROID -> DeviceProfile(
                family = family,
                displayName = prettyName,
                brand = brand,
                modelCode = modelRaw,
                osVersionLabel = osLabel,
                androidRelease = androidRelease,
                sdkVersion = sdkInt,
                socModel = socModel,
                isTablet = isTablet,
                badgeLabel = if (isTablet) "Android Tablet" else "Android $androidRelease",
                architectureSummary = "AOSP Doze + Standby Exempted + Exact Alarm + Netpolicy TCP",
                isXiaomi = false,
                isLenovoZui = false,
                supportsMillet = false,
                supportsGreezer = false,
                supportsHyperOs34Ops = false,
                supportsMilletFreezeMode = false,
                preferredStandbyBucket = "exempted",
                requiredAppOps = baseAospOps + listOf("AUTO_START", "BOOT_COMPLETED"),
            )
        }

        cachedProfile = profile
        Log.i(TAG, "Detected: ${profile.displayName} | ${profile.family} | ${profile.osVersionLabel} | tablet=${profile.isTablet}")
        return profile
    }

    private fun readSystemPropsBatched(): Map<String, String> {
        // Fallback safely via reflection when shell privilege isn't granted yet
        if (!shell.hasPrivilege) {
            return mapOf(
                "brand" to getPropReflect("ro.product.brand"),
                "manufacturer" to getPropReflect("ro.product.manufacturer"),
                "model" to getPropReflect("ro.product.model"),
                "marketname" to getPropReflect("ro.product.marketname"),
                "mi_os_ver" to getPropReflect("ro.mi.os.version.name"),
                "miui_ver" to getPropReflect("ro.miui.ui.version.name"),
                "incremental" to getPropReflect("ro.build.version.incremental"),
                "zui_ver" to getPropReflect("ro.com.zui.version"),
                "zui_ver2" to getPropReflect("ro.zui.version"),
                "soc" to getPropReflect("ro.soc.model"),
                "display_id" to getPropReflect("ro.build.display.id"),
                "android_rel" to getPropReflect("ro.build.version.release"),
            )
        }

        val script = """
            echo "brand=$(getprop ro.product.brand)"
            echo "manufacturer=$(getprop ro.product.manufacturer)"
            echo "model=$(getprop ro.product.model)"
            echo "marketname=$(getprop ro.product.marketname)"
            echo "mi_os_ver=$(getprop ro.mi.os.version.name)"
            echo "miui_ver=$(getprop ro.miui.ui.version.name)"
            echo "incremental=$(getprop ro.build.version.incremental)"
            echo "zui_ver=$(getprop ro.com.zui.version)"
            echo "zui_ver2=$(getprop ro.zui.version)"
            echo "soc=$(getprop ro.soc.model)"
            echo "display_id=$(getprop ro.build.display.id)"
            echo "android_rel=$(getprop ro.build.version.release)"
        """.trimIndent()

        val out = shell.run(script, timeoutSec = 5L).output
        if (out.isBlank()) return emptyMap()

        val map = mutableMapOf<String, String>()
        out.lineSequence().forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) {
                map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
            }
        }
        return map
    }

    private fun getPropReflect(key: String): String {
        return try {
            val clazz = Class.forName("android.os.SystemProperties")
            val method = clazz.getMethod("get", String::class.java, String::class.java)
            (method.invoke(null, key, "") as? String)?.trim().orEmpty()
        } catch (_: Exception) {
            ""
        }
    }

    private fun extractHyperOsVersion(
        miOsVer: String,
        incremental: String,
        miuiVer: String,
        displayId: String,
    ): String {
        // Prefer explicit OS4.0.6.0 / OS3.x / OS2.x / OS1.x from incremental or ro.mi.os.version.name
        val versionRegex = Regex("""OS(\d+(?:\.\d+){1,3})""", RegexOption.IGNORE_CASE)
        for (src in listOf(incremental, miOsVer, displayId)) {
            val match = versionRegex.find(src)
            if (match != null) return match.groupValues[1]
        }
        val plainRegex = Regex("""(\d+\.\d+\.\d+(?:\.\d+)?)""")
        if (miOsVer.isNotBlank()) {
            plainRegex.find(miOsVer)?.let { return it.groupValues[1] }
            return miOsVer
        }
        return miuiVer
    }

    private fun parseMajorVersion(ver: String): Int {
        val clean = ver.removePrefix("OS").removePrefix("os").trim()
        return clean.substringBefore('.').toIntOrNull() ?: 0
    }
}
