# StanAudio

Простой многодорожечный аудиоредактор для Android: до 5 дорожек, импорт MP3/WAV/M4A,
перетаскивание клипов пальцем, громкость и панорама, сведение в WAV и MP3.

Требования и архитектура — в [docs/TRD.md](docs/TRD.md).

## Статус

| Этап | Статус |
|---|---|
| M0. Каркас: Gradle, Compose, NDK/CMake, Oboe, LAME, CI | ✅ |
| M1. Импорт и конвертация | ✅ |
| M2. Аудиодвижок | ✅ |
| M3. Таймлайн | ✅ |
| M4. Проекты | ✅ |
| M5. Экспорт | ✅ |
| M6. Полировка | ✅ |

## Как выглядит

Дизайн — по референсу [docs/DESIGN.md](docs/DESIGN.md): светлая тема по умолчанию, тёмная по системной настройке.

| Проекты | Кроссфейд и сцепка | Выделена область | Тёмная тема |
|---|---|---|---|
| ![](docs/screenshots/projects_compact.png) | ![](docs/screenshots/compact_crossfade_ripple.png) | ![](docs/screenshots/compact_region.png) | ![](docs/screenshots/compact_dark.png) |

| Экспорт | Экспорт готов | Телефон горизонтально | Планшет |
|---|---|---|---|
| ![](docs/screenshots/compact_export_dialog.png) | ![](docs/screenshots/compact_export_done.png) | ![](docs/screenshots/medium_clip.png) | ![](docs/screenshots/expanded_clip.png) |

Скриншоты рендерятся тестами (`./gradlew :app:testDebugUnitTest`, Robolectric + Roborazzi) в `app/build/outputs/roborazzi/`.

## Управление

- **Тап** по линейке или пустому месту — курсор; тап по клипу — выделить.
- **Протяжка одним пальцем** — выделить область на задетых дорожках (её можно удалить); по линейке — двигать курсор.
- **Два пальца** — прокрутка; **щипок** — масштаб.
- **Долгое нажатие** на клип (с вибрацией) — взять и перенести во времени или на другую дорожку.
- У выделенного клипа: **ручки по краям** — обрезка, **кружки сверху** — длина фейдов.
- Магнит в верхней панели — привязка к краям клипов, курсору и сетке.
- Стрелки ↶ ↷ — отменить / повторить (до 100 шагов; движение регулятора — один шаг).
- Тап по названию проекта — переименовать; тап по заголовку дорожки — громкость, панорама, переименование, удаление.
- **Свести проект в файл:** жёлтая кнопка **«Экспорт»** вверху → MP3 или WAV (стандартно: MP3 320 кбит/с / WAV 16 бит, 44,1 кГц, стерео; остальное — в «Дополнительно») → «Экспорт». Файл появится в `Music/StanAudio` (или «Сохранить в…»), затем «Открыть» / «Поделиться».
- **Кроссфейд:** надвиньте клип на соседний на той же дорожке — на участке наложения они плавно переходят друг в друга (крест на клипах).
- **Сцепка** (панель под заголовком): «Клип» — двигается только клип; «Дорожка →» — клип и всё после него на его дорожке; «Все →» — клип и всё после него на всех дорожках. Действует при перетаскивании, удалении клипа и «Удалить в области» (клипы после подтягиваются). Что поедет вместе с выделенным клипом, помечено пунктиром и стрелкой.
- **Мастер** — строка громкости внизу экрана.
- Ножницы — разрезать выделенный клип (или все клипы выбранной дорожки) по курсору.

## Структура

```
app/            Приложение: Jetpack Compose UI, адаптивная раскладка
core/model/     Модель проекта (project.json), валидация — чистый Kotlin/JVM
engine/         Аудиодвижок: Kotlin-фасад + C++ (Oboe, LAME) через JNI
  src/main/cpp/core/   Платформонезависимый C++ (DSP, MP3-кодировщик)
  src/main/cpp/jni/    Android-часть: вывод звука через Oboe, JNI
  src/test/cpp/        Тесты C++ (GoogleTest), запускаются на компьютере
third_party/lame/            LAME 3.100 (только кодировщик), LGPL
third_party/libsamplerate/   libsamplerate 0.2.2 (ресэмплер), BSD-2
```

## Установка на телефон

1. GitHub → **Actions** → последний зелёный запуск → артефакт **`stanaudio-debug-apk`**.
2. В архиве — `app-arm64-v8a-debug.apk` (почти любой современный телефон) или `app-universal-debug.apk`.
3. Разрешите установку из этого источника и откройте APK.

> ⚠️ Сборки CI подписываются **каждый раз новым отладочным ключом**, поэтому новую версию нельзя
> поставить поверх старой: старую нужно удалить, **а с ней удаляются проекты**. Перед обновлением
> экспортируйте нужное. (Решение — постоянный ключ подписи; его можно добавить позже.)

Что проверить руками на телефоне — [docs/TESTING.md](docs/TESTING.md).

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

Тесты импорта MP3/WAV/M4A через MediaCodec и воспроизведения через Oboe (нужен эмулятор или телефон по USB):

```bash
./gradlew :engine:connectedDebugAndroidTest
```

## Лицензии сторонних компонентов

- [LAME](https://lame.sourceforge.io/) 3.100 — LGPL 2.0+ (`third_party/lame/COPYING`)
- [libsamplerate](https://libsndfile.github.io/libsamplerate/) 0.2.2 — BSD-2-Clause (`third_party/libsamplerate/COPYING`)
- [Oboe](https://github.com/google/oboe) — Apache 2.0
- [Inter](https://rsms.me/inter/) — SIL OFL 1.1 (`third_party/fonts/Inter-OFL.txt`)
