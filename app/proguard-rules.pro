# Add project specific ProGuard rules here.

# Читаемые номера строк в стектрейсах Crashlytics (сам маппинг деобфускации имён Crashlytics
# Gradle-плагин загружает отдельно на каждый release-билд, эти атрибуты — только про строки).
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Room DAO/Database, Hilt-компоненты и SQLCipher уже несут собственные consumer-правила внутри
# своих AAR (Room/Hilt — генерация во время компиляции без рефлексии в рантайме, SQLCipher —
# keep для JNI-биндингов), поэтому дублировать их здесь не нужно.
