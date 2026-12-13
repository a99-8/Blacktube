# BlackTube

An Android app (Kotlin + Jetpack Compose) that wraps YouTube in a WebView with ad blocking, and lets you
download videos/audio with yt-dlp and play them from a local library with a background player.

> النسخة العربية في الأسفل.

## Features

- **Browse** YouTube with network-level and in-page ad blocking (rules can be updated from a URL, with a counter of blocked ads in Settings).
- **Download** videos (MP4) or audio (MP3) via [youtubedl-android](https://github.com/junkfood02/youtubedl-android) (yt-dlp + FFmpeg), including whole playlists and Shorts.
  - Quality per connection type (Wi-Fi / mobile data), Wi-Fi only, charging only, max concurrent downloads.
  - Pause / resume / skip entries, automatic resume of interrupted downloads, free-space check before starting.
  - yt-dlp is updated automatically once a week (and manually from Settings).
- **Library & playlists** with search, sort, bulk rename, icons, home-screen widgets and a free-space indicator.
- **Player** with background playback (Media3), queue, shuffle/repeat, speed control, sleep timer and
  per-track resume position.
- English and Arabic UI, light/dark/dynamic themes.

## Build

Requirements: Android Studio (or the Android SDK), JDK 17, and `sdk.dir` set in `local.properties`.

```bash
./gradlew assembleDebug          # debug APK
./gradlew testDebugUnitTest      # unit tests (including ad-rule fixture tests)
./gradlew assembleRelease        # minified, arm64-v8a only
```

## Project layout

| Path | Purpose |
| --- | --- |
| `app/src/main/java/com/blacktube/app/data` | Room database, DataStore settings, repositories |
| `.../download` | yt-dlp engine, `DownloadWorker`, scheduling, storage, yt-dlp auto-update |
| `.../player` | Media3 service, controller, widgets |
| `.../ui` | Compose screens, components, view models |
| `app/src/main/assets/adblock` | In-page ad engine (`youtube_engine.js`) |
| `app/src/test/resources/fixtures` | Saved HTML / request lists used to detect ad-rule breakage |

## Ad-rule fixtures

`AdRulesFixtureTest` runs the built-in cosmetic selectors against saved YouTube markup
(`app/src/test/resources/fixtures/*.html`) and the network rules against `requests.txt`.
When YouTube changes its markup and ads slip through, save the new snippet in a fixture, add the expectation
and extend `YouTubeAdRules`.

## Baseline Profile

`app/src/main/baseline-prof.txt` is bundled with the app (via `androidx.profileinstaller`) to speed up startup.
Regenerate it on a device with a Macrobenchmark module if you want exact, measured rules.

## Releases

Set the environment variables `BLACKTUBE_KEYSTORE` (path), `BLACKTUBE_KEYSTORE_PASSWORD`, `BLACKTUBE_KEY_ALIAS` and
`BLACKTUBE_KEY_PASSWORD` to sign `assembleRelease`; without them the release APK is left unsigned. Never commit keystores
(`*.keystore` is git-ignored).

## Licenses

- The in-page ad engine adapts techniques from [YoutubeAdblock](https://github.com/SysAdminDoc/YoutubeAdblock) (MIT) — see
  `app/src/main/assets/adblock/NOTICE-YoutubeAdblock.txt`.
- yt-dlp (Unlicense), FFmpeg (LGPL) and the other dependencies keep their own licenses.
- Downloading content may violate YouTube's Terms of Service or copyright law in your country; use it responsibly.

---

# بلاك تيوب (BlackTube)

تطبيق أندرويد (Kotlin + Jetpack Compose) يعرض يوتيوب داخل WebView مع حظر الإعلانات، ويتيح تحميل الفيديو والصوت
عبر yt-dlp وتشغيلها من مكتبة محلية بمشغّل يعمل في الخلفية.

## المزايا

- **التصفح** مع حظر الإعلانات على مستوى الشبكة والصفحة، مع عدّاد للإعلانات المحجوبة وإصدار القواعد في الإعدادات.
- **التحميل** بصيغة MP4 أو MP3، بما في ذلك قوائم التشغيل والـ Shorts:
  - جودة مختلفة لكل نوع اتصال، خيار «Wi-Fi فقط» و«أثناء الشحن فقط»، وحد أقصى للتحميلات المتزامنة.
  - إيقاف مؤقت/استئناف/تخطي، واستئناف تلقائي للتحميلات المقطوعة، وفحص المساحة قبل البدء.
  - تحديث yt-dlp تلقائياً كل أسبوع ويدوياً من الإعدادات.
- **المكتبة وقوائم التشغيل** مع بحث وفرز وإعادة تسمية جماعية وودجات ومؤشر للمساحة الحرة.
- **المشغّل**: تشغيل في الخلفية، قائمة انتظار، تحكم بالسرعة، مؤقت نوم، وتذكّر موضع التشغيل لكل مقطع.

## البناء

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

يتطلب JDK 17 وAndroid SDK، مع ضبط `sdk.dir` في `local.properties`.
