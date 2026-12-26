# NoteShot

[![Versión](https://img.shields.io/github/v/release/egodivergente/noteshot-app?label=versi%C3%B3n)](https://github.com/egodivergente/noteshot-app/releases/latest)
[![Descargas](https://img.shields.io/github/downloads/egodivergente/noteshot-app/total?label=descargas)](https://github.com/egodivergente/noteshot-app/releases)
[![Licencia MIT](https://img.shields.io/badge/licencia-MIT-blue)](LICENSE)

**Captura varias pantallas seguidas, márcalas y expórtalas en orden en un ZIP o un PDF.** Gratis, de código abierto, sin cuentas y sin conexión a Internet. [Read this in English](README.en.md).

<p>
  <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/1-nota.png" width="24%" alt="Editor con un número y su nota">
  <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/2-proyecto.png" width="24%" alt="Proyecto con seis capturas en orden">
  <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/3-pdf.png" width="24%" alt="Páginas de la guía en PDF">
  <img src="fastlane/metadata/android/es-ES/images/phoneScreenshots/5-exportar.png" width="24%" alt="Opciones de exportación">
</p>

Nació para revisar el diseño de apps en el móvil: capturar las pantallas, señalar lo que falla y pasárselo todo a una persona o a un agente de IA para que lo corrija. El flujo vale para cualquier cosa que necesite varias capturas ordenadas: reportar un fallo con los pasos exactos, explicar cómo se hace algo o guardar las pantallas de un trámite.

1. **Captura** pantallas seguidas con el tirador lateral, el mosaico de Ajustes rápidos o compartiendo imágenes.
2. **Marca** lo que importa: flecha, marco, número, texto, lápiz o mosaico para ocultar datos. A cada número le puedes escribir **su nota**.
3. **Exporta** un ZIP ordenado que una IA entiende sin explicaciones, una guía en PDF o las imágenes con tus notas como mensaje.
4. **Empieza de cero:** al exportar, el proyecto se vacía para que las capturas no se acumulen. Si quieres conservarlas, desmarca la casilla en la hoja de exportar.

## Instalar

**Descarga la APK de la [última versión](https://github.com/egodivergente/noteshot-app/releases/latest).** Android 10 o superior. Google Play: próximamente.

Para capturar desde cualquier app, despliega Ajustes rápidos, toca el lápiz de edición y añade el mosaico **Capturar**. O abre **Captura rápida y gestos** en la barra superior de NoteShot y activa el tirador lateral.

Qué cambia en cada versión: [CHANGELOG](CHANGELOG.md).

## Privacidad

- La app **no tiene permiso de Internet**: no puede enviar nada. Sin cuenta, sin anuncios y sin analítica.
- Las capturas se guardan en el almacenamiento privado de la app. Salen de ahí solo cuando tú las exportas, las compartes o se copian al portapapeles al guardar.
- Android pide tu permiso antes de capturar la pantalla. El tirador lateral es opcional y pide permiso para mostrarse sobre otras apps.

[Política de privacidad completa](https://egodivergente.com/noteshot/privacidad/).

## Captura rápida, gestos y modo sesión

Abre **Captura rápida y gestos** (icono de ajustes en la barra superior de Proyectos) para configurar:

1. **Tirador lateral flotante** (`SYSTEM_ALERT_WINDOW` + servicio `specialUse` opcional):
   - **Modo Deslizar:** tira del tirador hacia el centro (`≥ 56 dp`) con indicador visual y respuesta háptica hasta armarlo; suelta para capturar o vuelve atrás para cancelar.
   - **Modo Dibujar `○ / ✕`:** toca o desliza desde el tirador para abrir el lienzo translúcido efímero:
     - **`○` (Círculo):** captura y abre el editor.
     - **`✕` (Cruz en 2 trazos):** acción configurable (**Captura rápida silenciosa** al proyecto activo + portapapeles por defecto, abrir editor o cancelar).
     - **Nota tras la captura rápida (opcional, apagada por defecto):** con «Pedir una nota tras la captura rápida», al guardar aparece un campo para escribir qué hay que hacer. Omitirlo, tocar fuera o salir deja la captura guardada igual, sin nota.
   - **Sin conflicto con Atrás:** registra `systemGestureExclusionRects` sobre el tirador y se auto-oculta mientras estás dentro del editor. Mantén pulsado el tirador para moverlo arriba/abajo al instante.
2. **Modo sesión reutilizable:** en Android 14+ mantiene una sola sesión `MediaProjection` + `VirtualDisplay` (pausando el `Surface` en reposo) para capturar varias pantallas seguidas con un único diálogo inicial de permiso hasta pulsar **Detener**.
3. **Compartir → NoteShot (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`):** cero permisos extra; usa el gesto nativo de tu móvil o la galería para abrir una imagen en el editor o añadir varias al proyecto activo.
4. **Captura limpia:** desde el mosaico, la notificación o el diálogo de permiso, espera a que el panel se cierre y a que dos vistas seguidas de la pantalla coincidan (máximo 1,2 s).
5. **Háptica coherente:** retroalimentación táctil diferenciada (`View.performHapticFeedback`) para armado de gestos, reconocimiento `○ / ✕`, herramientas del editor, marcadores, selección, exportación y guardado (desactivable en ajustes).

## Editor

Texto, Lápiz, Flecha, Marco, Ocultar (mosaico que deja ilegible la zona), Número, Selección y Recortar, con color, tres grosores, deshacer y rehacer. **Borrar** (junto a deshacer) quita enteros los textos, trazos, flechas, marcos y números que toques o repases con el dedo; las zonas ocultas y las piezas movidas, solo con un toque dentro.

**Pie de texto:** el campo de debajo de la barra superior es el pie de la captura (el mismo que se edita desde el proyecto). Se guarda al pulsar Guardar.

**Número:** toca la imagen para poner un número; queda seleccionado y debajo aparece el campo de **su nota**. Toca un número ya puesto para volver a su nota; la papelera lo borra. La nota no se dibuja en la imagen: viaja con la exportación. Con la herramienta Número, un punto dorado señala los números que ya tienen nota.

**Texto:** Intro cambia de línea y las líneas largas saltan solas al llegar al borde. El control deslizante cambia el tamaño del texto que escribes o del último que hayas tocado; la papelera lo borra. El cuadro no puede salirse de la parte de la imagen que se guarda.

Dos dedos amplían y desplazan la imagen; **Ajustar** vuelve a la vista completa.

**Selección:** Lazo o Rectángulo (selector arriba). Barra contextual: Mover, Duplicar, Cortar, Pegar, Borrar y Confirmar. El hueco se rellena con el color más frecuente de un anillo de 4 px fuera de la selección.

## Exportar

1. Mantén pulsada una captura para ponerle un **pie de texto** (o escríbelo en el editor), moverla antes/después, compartirla suelta o borrarla.
2. Toca el icono de exportar de la barra superior y elige **ZIP de imágenes** o **Guía en PDF**.
3. **Guardar en el dispositivo**, **Compartir** el archivo o **Compartir imágenes con notas** (todas las capturas en orden, con tus pies de texto y las notas de los números como mensaje). El proyecto se vacía al guardar el archivo si dejas marcada la casilla de borrado (viene marcada y recuerda tu elección); al compartir, pregunta antes.

### Qué lleva el ZIP

| Archivo | Contenido |
|---|---|
| `001.png`, `002.png`… | Las capturas, en orden, con sus marcas dibujadas. |
| `001-marca2.png` | La zona de la marca 2 de la captura 001 **a tamaño real**, para ver el detalle sin ampliar la captura entera. Hay uno por número, flecha (su punta), marco y dibujo a lápiz; se omite si ocuparía casi toda la imagen. Sale de la imagen guardada, así que lo ocultado sigue oculto. |
| `index.txt` | Una línea por captura: número, archivo, fecha y hora y pie de texto. |
| `marcas.json` | Las marcas de cada captura como datos. Solo aparece si alguna captura tiene marcas. |
| `LEEME-PARA-IA.md` | Explica a una IA, en español e inglés, qué hay en el paquete. |

`marcas.json`, con las posiciones en píxeles de la imagen exportada (`box` es `[izquierda, arriba, derecha, abajo]`):

```json
{
  "app": "NoteShot",
  "format": 1,
  "captures": [
    {
      "number": 1,
      "file": "001.png",
      "width": 1080,
      "height": 2400,
      "note": "Pantalla de inicio",
      "marks": [
        {"id": 1, "type": "number", "number": 1, "x": 300, "y": 400, "box": [258, 358, 342, 442], "note": "más a la izquierda", "crop": {"file": "001-marca1.png", "box": [0, 100, 600, 700]}},
        {"id": 2, "type": "arrow", "x": 500, "y": 900, "from": [100, 200], "box": [94, 194, 506, 906], "crop": {"file": "001-marca2.png", "box": [200, 600, 800, 1200]}}
      ]
    }
  ]
}
```

- `type`: `number`, `arrow`, `frame`, `text`, `pen` o `hidden` (zona ocultada).
- `x`, `y`: el punto al que se refiere la marca: el centro, o la punta en una flecha (`from` es su origen).
- `id`: en los números, el número dibujado; las demás marcas siguen a partir del último número, en el orden en que se hicieron.
- `note`: la nota escrita para ese número. En `text`, el campo `text` lleva lo escrito sobre la imagen.
- `crop`: el recorte ampliado de esa marca y la parte de la captura que ocupa.

En la **guía en PDF**, las notas de los números salen bajo el pie de texto de su página, cada una junto a su número.

### ¿Qué exporto según a quién se lo des?

- **Un agente que trabaja con archivos** (por ejemplo, uno de programación): el **ZIP**. Lleva `index.txt`, `marcas.json`, los recortes ampliados y `LEEME-PARA-IA.md`, que le explican qué está viendo y dónde está cada marca.
- **Un chat en el móvil, con pocas capturas:** **Compartir imágenes con notas**. Envía las capturas en orden y tus notas como mensaje. Algunas apps de chat aceptan solo unos 20 archivos por chat.
- **Un chat, con muchas capturas:** la **guía en PDF**, en un solo archivo.

## Compilar

JDK 17 y Android SDK 36. Kotlin, Jetpack Compose y Material 3.

```
./gradlew ciReleaseApk
```

| Tarea | Qué hace |
|---|---|
| `ciDebug` | Pruebas unitarias y APK de depuración (la que ejecuta `buildspec.yml` en AWS CodeBuild). |
| `ciDevice` | Lo anterior y la APK de pruebas instrumentadas (`am instrument -w com.egodivergente.noteshot.test/androidx.test.runner.AndroidJUnitRunner`). |
| `ciReleaseApk` | Pruebas unitarias y APK `release`, compactada con R8. |
| `ciRelease` | Pruebas unitarias, APK `qa` y el paquete AAB para Google Play. |

Para firmar durante la compilación, define `NOTESHOT_KEYSTORE_PATH`, `NOTESHOT_KEYSTORE_PASSWORD`, `NOTESHOT_KEY_ALIAS` y `NOTESHOT_KEY_PASSWORD`. Sin ellas, la APK y el AAB salen sin firmar y se firman después con `apksigner` y `jarsigner`.

La ficha de Google Play y sus declaraciones están en [`fastlane/`](fastlane/metadata/android) y [`docs/google-play.md`](docs/google-play.md).

## Licencia

[MIT](LICENSE) © 2026 Vidal Domínguez Rodríguez.
