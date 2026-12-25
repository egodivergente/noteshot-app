# NoteShot

[![Descargas](https://img.shields.io/github/downloads/egodivergente/noteshot-app/total)](https://github.com/egodivergente/noteshot-app/releases)

**Captura varias pantallas seguidas, márcalas y expórtalas en orden en un ZIP o un PDF.** Gratis, de código abierto, sin cuentas y sin conexión a Internet.

Nació para revisar el diseño visual de apps en el móvil: capturar las pantallas, señalar lo que falla y pasárselo todo a un agente de IA para que lo corrija. Y que nada se acumule después. Pero el flujo vale para cualquier cosa que necesite varias capturas ordenadas.

Sirve, por ejemplo, para:

- **Desarrollo y diseño:** revisar una interfaz y entregar los fallos a un agente, a un compañero o a un ticket.
- **Soporte y QA:** reportar un problema con los pasos exactos.
- **Guías y tutoriales:** explicar a alguien cómo hacer algo, con flechas y pies de texto.
- **Constancia:** guardar ordenadas las pantallas de un trámite o una conversación.

El flujo:

1. **Captura** pantallas seguidas, con un gesto lateral, el mosaico de Ajustes rápidos o compartiendo imágenes.
2. **Marca** lo que importa: flecha, marco, número, texto o mosaico para ocultar datos. A cada número le puedes escribir **su nota**.
3. **Exporta** un ZIP con `001.png`, `002.png`… en orden, un `index.txt` con el número, la hora y tu pie de texto de cada captura, un `marcas.json` con cada marca como dato (tipo, posición y nota), un recorte ampliado de cada marca y un `LEEME-PARA-IA.md` que explica a una IA qué está viendo; o una guía en PDF. También puedes **compartir las imágenes con tus notas** directamente a la app de tu asistente.
4. **Se vacía solo:** si lo activas, las capturas exportadas desaparecen del proyecto, para que no se acumulen.

Bandeja de paso para capturas de pantalla: captura con gestos laterales, lienzo `○ / ✕`, mosaico de Ajustes rápidos o compartiendo una o varias imágenes, anota y exporta la guía en ZIP o PDF y vacía. Kotlin + Jetpack Compose + Material 3. Sin red, sin analítica, sin cuentas, sin permisos de almacenamiento y compatible con Google Play. Interfaz en inglés (idioma base) y español (`values-es`).

> **Estado (1.2.0):** nota por número, marcas exportadas como datos (`marcas.json`) con un recorte ampliado de cada una, pie de texto dentro del editor y nota opcional tras la captura rápida. Sobre la 1.1.3: textos de varias líneas y de cualquier tamaño que nunca salen cortados, borrador, y captura que espera a que se cierre el panel de Ajustes rápidos. Integra la base 1.0.1 (anotaciones de flecha, marco, mosaico de ocultación, recorte, zoom con dos dedos, pies de texto, reordenar, importar una o varias imágenes por Compartir y exportar guía en PDF/ZIP) con captura rápida por gestos laterales, lienzo efímero `○ / ✕`, modo sesión reutilizable y háptica coherente.

## Instalar

**Descarga la APK desde [Releases](https://github.com/egodivergente/noteshot-app/releases).** Google Play: próximamente.

Para compilarla tú:

1. Compila la APK (ver abajo) y descárgala del resultado de CodeBuild.
2. `adb install -r NoteShot-1.2.0.apk` (Android 10 o superior).
3. Abre la app una vez. Despliega Ajustes rápidos → lápiz de edición → añade el mosaico **Capturar**, o abre **Captura rápida y gestos** en la barra superior.

## Compilar (AWS CodeBuild)

No se compila en local. SDK de compilación 36, JDK 17. Tareas de entrada:

| Tarea | Qué hace |
|---|---|
| `ciDebug` | Tests unitarios + APK debug (la que ejecuta `buildspec.yml`). |
| `ciDevice` | Lo anterior + APK de pruebas instrumentadas (`am instrument -w com.egodivergente.noteshot.test/androidx.test.runner.AndroidJUnitRunner`). |
| `ciRelease` | Tests unitarios + APK `qa` + `bundleRelease` (AAB para Play). |
| `ciReleaseApk` | Tests unitarios + APK `release` (compactada con R8). |

### Firma (release y AAB)

Variables de entorno del proyecto de CodeBuild (valores de ejemplo, **rellenar**) o firma local posterior con `apksigner` y `noteshot-upload.p12`:

| Variable | Valor |
|---|---|
| `NOTESHOT_KEYSTORE_PATH` | `<ruta del keystore en el contenedor>` |
| `NOTESHOT_KEYSTORE_PASSWORD` | `<contraseña>` |
| `NOTESHOT_KEY_ALIAS` | `<alias>` |
| `NOTESHOT_KEY_PASSWORD` | `<contraseña de la clave>` |

Sin estas variables, `assembleRelease` y `bundleRelease` generan artefactos sin firmar.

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
3. **Guardar en el dispositivo**, **Compartir** el archivo o **Compartir imágenes con notas** (todas las capturas en orden, con tus pies de texto y las notas de los números como mensaje). Con opción de vaciar el proyecto tras exportar.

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

## Licencia

[MIT](LICENSE) © 2026 Vidal Domínguez Rodríguez.
