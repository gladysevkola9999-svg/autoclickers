# Файлы проекта — что заливать на GitHub

Всего 16 файлов. Заливайте всё содержимое архива в корень репозитория.

## Корень

| Файл | Обязателен |
|---|---|
| `build.gradle.kts` | да |
| `settings.gradle.kts` | да |
| `gradle.properties` | да |
| `README.md` | нет |
| `FILES.md` | нет |
| `.gitignore` | нет |

## Папка `gradle/`

| Файл | Обязателен |
|---|---|
| `gradle/wrapper/gradle-wrapper.properties` | да |

`gradle-wrapper.jar` не нужен — workflow использует `gradle/actions/setup-gradle`.

## Папка `.github/`

| Файл | Обязателен |
|---|---|
| `.github/workflows/build.yml` | **да** — без него Actions не соберёт APK |

⚠️ Через веб-интерфейс GitHub папку создать нельзя. Нажмите
**Add file → Create new file** и впишите в поле имени целиком:
`.github/workflows/build.yml`

## Папка `app/`

| Файл | Обязателен |
|---|---|
| `app/build.gradle.kts` | да |
| `app/proguard-rules.pro` | да |

## Папка `app/src/main/`

| Файл | Обязателен |
|---|---|
| `app/src/main/AndroidManifest.xml` | да |
| `app/src/main/res/values/strings.xml` | да |

## Папка `app/src/main/java/ru/mcclicker/`

| Файл | Обязателен |
|---|---|
| `MainActivity.kt` | да |
| `OverlayService.kt` | да |
| `ShizukuBridge.kt` | да |
| `ClickService.kt` | да |

## Папка `app/src/main/aidl/ru/mcclicker/`

| Файл | Обязателен |
|---|---|
| `IClickService.aidl` | да |

## Через Termux

```bash
cd ~/mc-key-clicker
unzip -o ~/storage/downloads/mc-key-clicker-v3.zip
git add -A
git commit -m "feat: KEYCODE_Q via Shizuku injectInputEvent"
git push
```

Проверьте, что `.github` попал в коммит:

```bash
git ls-files | grep github
# должно вывести: .github/workflows/build.yml
```
