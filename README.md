# StanAudio

Простой многодорожечный аудиоредактор для Android: до 5 дорожек, импорт MP3/WAV/M4A,
перетаскивание клипов пальцем, громкость и панорама, сведение в WAV и MP3.

Требования и архитектура — в [docs/TRD.md](docs/TRD.md).

## Статус

| Этап | Статус |
|---|---|
| M0. Каркас: Gradle, Compose, NDK/CMake, Oboe, LAME, CI | ✅ |
| M1. Импорт и конвертация | — |
| M2. Аудиодвижок | — |
| M3. Таймлайн | — |
| M4. Проекты | — |
| M5. Экспорт | — |
| M6. Полировка | — |

## Структура

```
app/            Приложение: Jetpack Compose UI, адаптивная раскладка
core/model/     Модель проекта (project.json), валидация — чистый Kotlin/JVM
engine/         Аудиодвижок: Kotlin-фасад + C++ (Oboe, LAME) через JNI
  src/main/cpp/core/   Платформонезависимый C++ (DSP, MP3-кодировщик)
  src/main/cpp/jni/    Android-часть: вывод звука через Oboe, JNI
  src/test/cpp/        Тесты C++ (GoogleTest), запускаются на компьютере
third_party/lame/  LAME 3.100 (только кодировщик), LGPL
```

## Сборка

Нужны JDK 17+ и Android SDK с пакетами `platforms;android-37.2`, `ndk;29.0.14206865`,
`cmake;3.31.6` (Android Studio скачает их сама).

```bash
./gradlew assembleDebug
```

APK для телефона: `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk`
(для любого устройства — `app-universal-debug.apk`).

Установка на телефон по USB:

```bash
adb install -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
```

## Тесты

```bash
./gradlew testDebugUnitTest :core:model:test lintDebug
```

Тесты C++ движка на компьютере (нужны CMake, Ninja, GoogleTest):

```bash
cmake -S engine/src/test/cpp -B build-host -G Ninja && cmake --build build-host && ctest --test-dir build-host
```

## Лицензии сторонних компонентов

- [LAME](https://lame.sourceforge.io/) 3.100 — LGPL 2.0+ (`third_party/lame/COPYING`)
- [Oboe](https://github.com/google/oboe) — Apache 2.0
