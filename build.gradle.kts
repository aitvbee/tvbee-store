plugins {
    id("com.android.application") version "9.5.1" apply false
    // AGP 9 内置 Kotlin；这里固定 Kotlin 版本，并启用 Compose 编译器与序列化插件
    id("org.jetbrains.kotlin.android") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.0" apply false
}
