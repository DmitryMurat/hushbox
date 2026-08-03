#!/usr/bin/env bash
# Миграция проекта на Gradle 9.4.1 / AGP 9.2.0 / Kotlin 2.3.21 (встроенный Kotlin, без kotlin-android плагина).
#
# Скрипт только правит файлы конфигурации сборки и не коммитит и не пушит изменения.
# После запуска проверьте diff, соберите проект и прогоните тесты вручную.

set -euo pipefail

cd "$(dirname "$0")/.."

# Задаём JAVA_HOME только если он ещё не выставлен глобально (например, в ~/.zshrc).
: "${JAVA_HOME:=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}"
export JAVA_HOME

GRADLE_VERSION="9.4.1"       # AGP 9.2.0 требует минимум Gradle 9.4.1
AGP_VERSION="9.2.0"
KOTLIN_VERSION="2.3.21"      # embedded-компилятор новой KSP (2.3.x) требует Kotlin 2.3.x, иначе "unexpected jvm signature V"
KSP_VERSION="2.3.11"         # новая схема версионирования KSP (без префикса версии Kotlin), первая с реальной поддержкой builtInKotlin
HILT_VERSION="2.60.1"        # Hilt 2.59+ обязателен для совместимости с AGP 9 (BaseExtension убран из newDsl)
ROOM_VERSION="2.8.4"         # Room < 2.7 падает в KSP2 с "unexpected jvm signature V" на suspend-DAO-методах
ROBOLECTRIC_VERSION="4.16.1" # 4.14.1 не знает API 36 (targetSdk после апдейта) — падает на DefaultSdkPicker
COMPILE_SDK="36"

VERSIONS_TOML="gradle/libs.versions.toml"
GRADLE_PROPERTIES="gradle.properties"
APP_BUILD="app/build.gradle.kts"

echo "== 1/6: Обновление Gradle wrapper до ${GRADLE_VERSION} =="
./gradlew wrapper --gradle-version "${GRADLE_VERSION}" --distribution-type all

echo "== 2/6: Обновление версий в ${VERSIONS_TOML} =="
sed -i '' \
  -e "s/^agp = \".*\"/agp = \"${AGP_VERSION}\"/" \
  -e "s/^kotlin = \".*\"/kotlin = \"${KOTLIN_VERSION}\"/" \
  -e "s/^ksp = \".*\"/ksp = \"${KSP_VERSION}\"/" \
  -e "s/^hilt = \".*\"/hilt = \"${HILT_VERSION}\"/" \
  -e "s/^room = \".*\"/room = \"${ROOM_VERSION}\"/" \
  -e "s/^robolectric = \".*\"/robolectric = \"${ROBOLECTRIC_VERSION}\"/" \
  "${VERSIONS_TOML}"

echo "== 3/6: Флаги AGP 9.0 в ${GRADLE_PROPERTIES} =="
{
  grep -qxF "android.useAndroidx=true" "${GRADLE_PROPERTIES}" || echo "android.useAndroidx=true"
  grep -qxF "android.default.androidx.test.runner=true" "${GRADLE_PROPERTIES}" || echo "android.default.androidx.test.runner=true"
  grep -qxF "android.sdk.defaultTargetSdkToCompileSdkIfUnset=true" "${GRADLE_PROPERTIES}" || echo "android.sdk.defaultTargetSdkToCompileSdkIfUnset=true"
} >> "${GRADLE_PROPERTIES}"

echo "== 4/6: Переход на встроенный Kotlin в ${APP_BUILD} =="
# Убираем kotlin-android плагин — AGP 9.0+ компилирует Kotlin сам (android.builtInKotlin=true по умолчанию).
sed -i '' "/alias(libs.plugins.kotlin.android)/d" "${APP_BUILD}"

echo "== 5/6: Удаление устаревшего блока kotlinOptions в ${APP_BUILD} =="
# С builtInKotlin блок android.kotlinOptions{} больше не резолвится.
# jvmTarget по умолчанию берётся из compileOptions.targetCompatibility, так что блок просто убираем.
sed -i '' "/^    kotlinOptions {\$/,/^    }\$/d" "${APP_BUILD}"

echo "== 6/6: Повышение compileSdk/targetSdk до ${COMPILE_SDK} =="
# [0-9][0-9]* вместо [0-9]\+ — BSD sed на macOS не поддерживает \+ без флага -E.
sed -i '' \
  -e "s/compileSdk = [0-9][0-9]*/compileSdk = ${COMPILE_SDK}/" \
  -e "s/targetSdk = [0-9][0-9]*/targetSdk = ${COMPILE_SDK}/" \
  "${APP_BUILD}"

echo
echo "Готово. Дальше вручную:"
echo "  1. Проверить diff: git diff"
echo "  2. Убедиться, что установлены SDK Build Tools ${COMPILE_SDK}.0.0+ и platform ${COMPILE_SDK} через SDK Manager"
echo "  3. Собрать проект: ./gradlew clean build"
echo "  4. Прогнать тесты отдельно: ./gradlew testDebugUnitTest"
echo "     KSP2 (new K2 FIR) иногда падает с флейковым ClassCastException/'unexpected jvm signature' —"
echo "     если словили такое, просто перезапустите задачу без изменений в коде."
echo "  5. Новый lint (compileSdk ${COMPILE_SDK}) может подсветить реальные проблемы вроде MissingPermission —"
echo "     это не баг скрипта, чинить нужно в коде вручную."
