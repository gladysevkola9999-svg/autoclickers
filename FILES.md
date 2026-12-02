# Состав проекта v10

Пакет: `ru.mcclicker` · versionCode 10 · versionName 2.1

## Корень

| Файл | Назначение |
|---|---|
| `build.gradle.kts` | AGP 8.5.2, Kotlin 1.9.24 |
| `settings.gradle.kts` | репозитории google + mavenCentral |
| `gradle.properties` | настройки Gradle |
| `gradle/wrapper/gradle-wrapper.properties` | Gradle 8.7 |
| `.github/workflows/build.yml` | сборка APK в GitHub Actions |
| `README.md` | инструкция Termux + ADB |
| `FILES.md` | этот файл |

## `app/`

| Файл | Назначение |
|---|---|
| `build.gradle.kts` | compileSdk 34, minSdk 26, без сторонних зависимостей |
| `proguard-rules.pro` | пусто — минификация выключена |
| `src/main/AndroidManifest.xml` | разрешения, `<queries>` для Termux, Activity + Service |

## `app/src/main/java/ru/mcclicker/`

| Файл | Назначение |
|---|---|
| `MainActivity.kt` | экран: статус Termux, разрешение, CPS, размер, фиксация, регистр, кнопка кружка |
| `OverlayService.kt` | плавающий кружок, цикл нажатий Q, размер и фиксация |
| `TermuxInput.kt` | отправка `input text Q` / `input keyevent 45` через Termux RUN_COMMAND |
| `Prefs.kt` | сохранение настроек (CPS, размер, фиксация, позиция, регистр) |

## Что нового в v10

- **Заглавная Q.** `TermuxInput.pressQ(count, uppercase)` — при `uppercase=true`
  шлёт `input text Q` (Shift+Q через KeyCharacterMap), иначе `input keyevent 45`.
  Переключатель в приложении, выбор сохраняется.
- **Размер кружка.** Ползунок 40–140 dp, применяется к уже показанному кружку сразу,
  сохраняется в `Prefs.ballSizeDp`.
- **Фиксация кружка.** Кнопка «Зафиксировать» / «Снять фиксацию». При фиксации
  перетаскивание заблокировано, нажатия Q работают. Состояние в `Prefs.pinned`,
  на кружке — жёлтое кольцо и подпись `Q🔒`.
- **Позиция кружка** сохраняется между запусками (`Prefs.ballX` / `ballY`).
- **Новый файл `Prefs.kt`** — общее хранилище настроек для Activity и Service.

## Чего в проекте НЕТ (удалено в v9)

- `ShizukuBridge.kt`, `ClickService.kt` — удалены
- `app/src/main/aidl/` — удалена целиком
- `AdbInput.kt`, `KeySender.kt` — удалены (заменены на `TermuxInput.kt`)
- зависимости `dev.rikka.shizuku:*`, `libadb-android`, `bouncycastle` — убраны
- `buildFeatures { aidl = true }` — убрано
- `<provider rikka.shizuku.ShizukuProvider>` — убран из манифеста
- репозиторий JitPack — убран из `settings.gradle.kts`
