package com.xingxuan.tv.data

import android.os.Build

/** Picks the right APK for this device's CPU. */
object Abi {
    private val tokens = listOf(
        "arm64-v8a" to Regex("arm64[-_]?v8a|arm64v8|aarch64|arm64"),
        "armeabi-v7a" to Regex("armeabi[-_]?v7a|arm32v7|armv7|(?<!64)[-_]arm(?![0-9a-z])"),
        "x86_64" to Regex("x86[-_]64|x64"),
        "x86" to Regex("(?<![_0-9])x86(?![-_]64)"),
    )

    val device: List<String> = Build.SUPPORTED_ABIS?.toList().orEmpty()

    fun fromFileName(name: String): List<String> {
        val low = name.lowercase()
        return tokens.firstOrNull { it.second.containsMatchIn(low) }?.let { listOf(it.first) } ?: emptyList()
    }

    /**
     * Best asset for this device: a split APK for the most preferred ABI first, then a universal one
     * whose native libraries (when known) include one of our ABIs. Null when nothing can run here.
     */
    fun pick(assets: List<ApkAsset>): ApkAsset? {
        for (abi in device) {
            assets.firstOrNull { Abi.fromFileName(it.name) == listOf(abi) }?.let { return it }
        }
        val universal = assets.filter { fromFileName(it.name).isEmpty() }
        return universal.firstOrNull { it.abis.isEmpty() || it.abis.any { a -> a in device } }
    }

    fun incompatibleReason(entry: AppEntry): String? {
        val min = entry.minSdk
        val lang = AppLocale.activeLang
        if (min != null && min > Build.VERSION.SDK_INT) {
            val ver = sdkName(min)
            return when (lang) {
                AppLang.EN -> "Requires Android $ver or later"
                AppLang.ZH_TW -> "需要 Android $ver 或更高版本"
                AppLang.JA -> "Android $ver 以上が必要です"
                AppLang.KO -> "Android $ver 이상이 필요합니다"
                AppLang.FR -> "Android $ver ou ultérieur requis"
                AppLang.ES -> "Requiere Android $ver o posterior"
                AppLang.DE -> "Android $ver oder höher erforderlich"
                AppLang.PT -> "Requer Android $ver ou superior"
                AppLang.RU -> "Требуется Android $ver или новее"
                AppLang.ZH_CN -> "需要 Android $ver 或更高版本"
            }
        }
        if (pick(entry.release.assets) == null) {
            val needs = entry.release.assets.flatMap { it.abis.ifEmpty { fromFileName(it.name) } }.distinct()
            val needs64 = needs.all { it.contains("64") }
            return when (lang) {
                AppLang.EN -> if (needs64) "Requires a 64-bit device" else "Unsupported CPU architecture"
                AppLang.ZH_TW -> if (needs64) "需要 64 位元裝置" else "不支援此裝置的處理器架構"
                AppLang.JA -> if (needs64) "64 ビット端末が必要です" else "この端末の CPU には非対応です"
                AppLang.KO -> if (needs64) "64비트 기기가 필요합니다" else "지원하지 않는 프로세서입니다"
                AppLang.FR -> if (needs64) "Appareil 64 bits requis" else "Architecture CPU non prise en charge"
                AppLang.ES -> if (needs64) "Se requiere un dispositivo de 64 bits" else "Procesador no compatible"
                AppLang.DE -> if (needs64) "64-Bit-Gerät erforderlich" else "CPU-Architektur nicht unterstützt"
                AppLang.PT -> if (needs64) "Requer um dispositivo de 64 bits" else "Arquitetura de CPU incompatível"
                AppLang.RU -> if (needs64) "Требуется 64-разрядное устройство" else "Архитектура процессора не поддерживается"
                AppLang.ZH_CN -> if (needs64) "需要 64 位设备" else "这台设备的处理器不受支持"
            }
        }
        return null
    }

    private fun sdkName(sdk: Int) = when (sdk) {
        21, 22 -> "5"; 23 -> "6"; 24, 25 -> "7"; 26, 27 -> "8"; 28 -> "9"; 29 -> "10"; 30 -> "11"
        31, 32 -> "12"; 33 -> "13"; 34 -> "14"; 35 -> "15"; 36 -> "16"; else -> "API $sdk"
    }
}
