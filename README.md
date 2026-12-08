<p align="center">
  <img src="assets/icon.svg" width="128" height="128" alt="Expressive Music">
</p>

<p align="center">
  <a href="https://github.com/dr-lexus-dr/Music-Expressive/actions/workflows/android.yml">
    <img src="https://github.com/dr-lexus-dr/Music-Expressive/actions/workflows/android.yml/badge.svg" alt="Android CI">
  </a>
</p>

# Expressive Music

Минималистичный музыкальный клиент для Android: поиск **по многим источникам сразу**, плеер в духе Spotify
(мини-плеер, полноэкранный плеер с обложкой и текстом), локальные тексты песен, альбомы, артисты,
плейлисты и офлайн-загрузки. Сборка APK — на GitHub Actions.

## Возможности

**Источники (агрегируются одним поиском)**

| Источник | Что делает |
|---|---|
| **Monochrome (TIDAL)** | Поиск в TIDAL и поток FLAC/AAC. Качество берётся из настройки: «Высокое» или «Lossless» с откатом |
| **Яндекс Музыка** | Нативный клиент неофициального API: поиск, прямые ссылки, OAuth Device Flow |
| **YouTube Music** | Нативный поиск и полный аудиопоток через NewPipeExtractor |
| **SoundCloud** | Поиск через официальный API и NewPipeExtractor; треки с 30-секундным превью помечаются в списке |
| **Устройство** | Вся музыка из MediaStore: треки, альбомы, артисты, недавнее |
| **Веб-парсер** | Любая ссылка: страница с плеером (`<audio>`, `<source>`, OpenGraph, JSON-LD `AudioObject`), прямые файлы, `.m3u` / `.m3u8` (HLS), встроенные iframe-плееры, JSON-каталоги |
| **Архив** | Internet Archive: концерты, CC-релизы, исторические записи |
| **Моя волна** | Персональный бесконечный поток в стиле Яндекс Музыки: настройка по настроению, характеру и локальной/онлайн медиатеке |
| **Подкасты / RSS** | Любой RSS/Atom-фид с аудио-вложениями |
| **iTunes** | Метаданные всего каталога + официальные превью |

Источники опрашиваются параллельно, ошибка одного не ломает поиск по остальным.
Любой источник можно добавить, реализовав интерфейс `MusicSource`
(`app/src/main/java/com/expressive/music/data/source/MusicSource.kt`) и добавив его в `AppContainer`.

**Плеер (Media3 / ExoPlayer)**
- полноэкранный плеер с обложкой, градиентом и анимациями
- мини-плеер над нижней навигацией
- очередь с поиском, сохранением в плейлист и очисткой; перемешивание, режимы повтора (все / один), перемотка
- таймер сна с затуханием, режимом «до конца трека», встряхиванием и отсчётом на кнопке
- вкладка информации о треке: источник, качество потока, загрузка и удаление офлайн-копии
- фоновое воспроизведение, уведомление, блокировка экрана, аппаратные кнопки

**Тексты песен**
- синхронизированные `.lrc` с подсветкой текущей строки и автопрокруткой
- чтение встроенных тегов файлов: ID3v2.3/2.4 (`USLT`) и Vorbis-комментарии FLAC — работает офлайн
- получение из открытой библиотеки lrclib.net
- всё кэшируется в базе **и** сохраняется отдельными `.lrc`-файлами локально

**Библиотека**
- альбомы, артисты, плейлисты, избранное (Room)
- загрузка треков в `Music/<папка>` через MediaStore (папку можно изменить), очередь и прогресс загрузок
- обложки скачанного кэшируются локально
- резервная копия настроек, треков, избранного и плейлистов в ZIP + JSON, ручное и автоматическое сохранение
- управление источниками поиска, выбор акцентной палитры, светлая/тёмная/системная тема и чёрный фон

## Стэк

Kotlin · Jetpack Compose (Material 3 Expressive, динамические темы и акценты) · Navigation Compose · Media3 ExoPlayer/MediaSession ·
Room · WorkManager · DataStore · OkHttp · kotlinx.serialization · Coil.

Минимальная версия — Android 8.0 (API 26), target 35.

## Сборка

Локально:

```bash
gradle wrapper --gradle-version 8.11.1   # однократно, создаёт gradlew
./gradlew assembleDebug                  # или assembleRelease
```

APK появится в `app/build/outputs/apk/debug/`.

### GitHub Actions

Workflow: [`.github/workflows/android.yml`](.github/workflows/android.yml)

* при каждом push в `main` / `master` — юнит-тесты, сборка debug и release APK;
* артефакты сборки грузятся в `Actions → Artifacts`;
* при пуше тега `v*` создаётся GitHub Release с APK.

**Секреты для подписанного релиза** (Settings → Secrets and variables → Actions):

| Секрет | Содержимое |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | keystore в base64: `base64 -w0 release.jks` |
| `RELEASE_KEYSTORE_PASSWORD` | пароль от keystore |
| `RELEASE_KEY_ALIAS` | алиас ключа |
| `RELEASE_KEY_PASSWORD` | пароль ключа |

Если секретов нет — release собирается, но остаётся не подписаным, debug APK подписывается автоматически.

## Структура проекта

```
app/src/main/java/com/expressive/music/
├── data/
│   ├── model/        # Track, Album, Playlist, Lyrics…
│   ├── source/       # MusicSource + все источники и парсеры
│   ├── db/           # Room: сущности, DAO, база
│   ├── lyrics/       # LRC, встроенные теги, lrclib, репозиторий текстов
│   ├── repo/         # библиотека, загрузки, обложки, настройки
│   └── net/          # HTTP/JSON
├── playback/         # PlaybackService, PlayerController, TrackCodec
├── download/         # WorkManager-загрузчик в MediaStore
├── backup/           # резервные копии ZIP + JSON
├── di/AppContainer   # ручная DI
└── ui/               # Compose-экраны: home, search, library, album, playlist, player
```

## Правовой комментарий

Веб-парсер извлекает аудио из структурированных данных страниц (OpenGraph, JSON-LD, HTML5 `<audio>`)
и прямых ссылок. Используйте его с источниками, которые это разрешают: собственный хостинг,
страницы с открытым доступом, RSS-фиды, archive.org, а также с материалами, которые вы вправе
прослушивать и сохранять. Приложение не обходит DRM и не предназначено для массового
копирования закрытых каталогов.

## Лицензия

MIT
