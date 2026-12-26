# NoteShot

[![Release](https://img.shields.io/github/v/release/egodivergente/noteshot-app)](https://github.com/egodivergente/noteshot-app/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/egodivergente/noteshot-app/total)](https://github.com/egodivergente/noteshot-app/releases)
[![MIT license](https://img.shields.io/badge/license-MIT-blue)](LICENSE)

**Take several screenshots in a row, mark them up and export them in order as a ZIP or a PDF.** Free, open source, no account and no Internet connection. [Léelo en español](README.md).

<p>
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1-nota.png" width="24%" alt="Editor with a number and its note">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2-proyecto.png" width="24%" alt="Project with six captures in order">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3-pdf.png" width="24%" alt="Pages of the PDF guide">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5-exportar.png" width="24%" alt="Export options">
</p>

It was born to review app design on a phone: capture the screens, point at what is wrong and hand it all to a person or an AI agent to fix. It works for anything that needs several screenshots in order: reporting a bug with the exact steps, showing someone how to do something or keeping the screens of a procedure.

1. **Capture** consecutive screens with the edge handle, the Quick Settings tile or by sharing images.
2. **Mark up** what matters: arrow, frame, number, text, pen or a mosaic to hide data. Every number can carry **its own note**.
3. **Export** an ordered ZIP that an AI understands on its own, a PDF guide, or the images with your notes as the message.
4. **Start fresh:** exporting empties the project so captures do not pile up. To keep them, clear the checkbox in the export sheet.

## Install

**Download the APK from the [latest release](https://github.com/egodivergente/noteshot-app/releases/latest).** Android 10 or later. Google Play: coming soon.

To capture from any app, open Quick Settings, tap the edit pencil and add the **Capture** tile. Or open **Quick capture & gestures** in NoteShot's top bar and turn on the edge handle.

## Privacy

- The app **has no Internet permission**: it cannot send anything. No account, no ads, no analytics.
- Captures live in the app's private storage. They leave it only when you export or share them, or when saving copies the image to the clipboard.
- Android asks for your permission before the screen is captured. The edge handle is optional and asks for permission to display over other apps.

[Full privacy policy](https://egodivergente.com/noteshot/privacidad/#en).

## What is inside the ZIP

| File | Contents |
|---|---|
| `001.png`, `002.png`… | The captures, in order, with their marks drawn. |
| `001-marca2.png` | The area around mark 2 of capture 001 at full size. |
| `index.txt` | One line per capture: number, file, date and time, and caption. |
| `marcas.json` | Every mark as data: type, position in pixels, note and crop. |
| `LEEME-PARA-IA.md` | Tells an AI, in Spanish and English, what is in the package. |

The field-by-field format, the editor and the gestures are described in the [Spanish README](README.md#exportar).

## Build

JDK 17 and Android SDK 36. Kotlin, Jetpack Compose and Material 3.

```
./gradlew ciReleaseApk
```

## License

[MIT](LICENSE) © 2026 Vidal Domínguez Rodríguez.
