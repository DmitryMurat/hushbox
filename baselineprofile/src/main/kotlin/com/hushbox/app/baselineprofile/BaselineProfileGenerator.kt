package com.hushbox.app.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test

/** Инструментальный тест, реально запускающий приложение на подключённом устройстве и
 * записывающий, какие классы/методы были горячими на холодном старте — их AOT-компиляция потом
 * зашивается в app/src/main/baseline-prof.txt (см. androidx.baselineprofile-плагин в
 * app/build.gradle.kts). Не юнит-тест в обычном смысле — не проверяет поведение, а собирает
 * профиль; запускается через `./gradlew :baselineprofile:generateBaselineProfile`. */
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun cold_start() = rule.collect(
        packageName = "com.hushbox.app",
        maxIterations = 5,
    ) {
        pressHome()
        startActivityAndWait()
        // Ждём отрисовки первого реального контента (онбординг либо основной экран) — иначе
        // профиль мог бы захватить только заглушку/пустой Surface.
        device.wait(Until.hasObject(By.pkg(packageName).depth(0)), 5_000)
    }
}
