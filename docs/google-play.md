# NoteShot en Google Play

Todo lo que pide Play Console, en el orden en que lo pide. Los textos y las imágenes de la ficha están en [`fastlane/metadata/android`](../fastlane/metadata/android), en español y en inglés.

## Crear la app

| Campo | Valor |
| --- | --- |
| Nombre | NoteShot: captura y anota |
| Idioma predeterminado | Español (España) |
| Tipo | Aplicación, gratis |
| Categoría | Productividad |
| Paquete | `com.egodivergente.noteshot` |
| Web | <https://github.com/egodivergente/noteshot-app> |
| Privacidad | <https://egodivergente.com/noteshot/privacidad/> |

### Firma

El APK de GitHub ya está en manos de usuarios con esta firma:

`3312e8b77db75463cf3df0217da04bba60ca16570b538b1b2a8bb5e49e363a71` (SHA-256 del certificado)

Al crear la primera versión, en «Firma de aplicaciones», hay que elegir **usar mi propia clave** y subir la misma. Si Google genera otra, quien tenga la versión de GitHub no podrá actualizar desde Play sin desinstalar y perder sus proyectos. Esta elección no se puede deshacer.

## Contenido de la aplicación

| Apartado | Respuesta |
| --- | --- |
| Acceso a la app | Todas las funciones están disponibles sin cuenta ni acceso especial |
| Anuncios | No contiene anuncios |
| Clasificación | Utilidad. «No» a todas las preguntas de contenido |
| Público objetivo | 18 años o más |
| Seguridad de los datos | No recopila ni comparte datos |
| ID de publicidad | No lo usa |
| Funciones financieras y de salud | Ninguna |
| App gubernamental o de noticias | No |

NoteShot no declara el permiso de Internet, así que no puede enviar nada por su cuenta. Exportar o compartir lo inicia siempre la persona.

## Servicios en primer plano

Play pide una descripción y un vídeo por cada tipo.

### `mediaProjection`: la captura

- **Caso de uso**: capturas de pantalla que pide la persona.
- **Qué hace**: la persona inicia una sesión o pide una captura y acepta el diálogo de Android. NoteShot toma una o varias imágenes para anotarlas y exportarlas en orden. Si se inicia una sesión, mantiene una sola proyección entre tomas hasta que la persona pulsa Detener; viene así de serie y se puede desactivar. La notificación y la app permiten detenerla. No graba vídeo ni audio, y todo se procesa en el dispositivo.
- **Si se aplaza**: la pantalla puede cambiar antes de la captura y la persona perdería lo que quería documentar.
- **Si se interrumpe**: se pierde la toma pendiente y hay que autorizar otra sesión. Lo ya guardado permanece.
- **Vídeo**: <https://egodivergente.com/noteshot/play/captura.mp4>

### `specialUse`: el tirador lateral

- **Caso de uso**: tirador flotante que la persona activa para capturar mientras usa otras apps.
- **Qué hace**: mantiene a mano el tirador y abre el lienzo de gestos cuando se le pide. Viene desactivado. Se apaga desde NoteShot o con «Ocultar» en su notificación. La captura exige su propia autorización. Ningún otro tipo de servicio describe un control flotante.
- **Si se aplaza**: el control que la persona acaba de activar no estaría al cambiar de app, que es cuando lo necesita.
- **Si se interrumpe**: el tirador desaparece y se pierde el gesto en curso.
- **Vídeo**: <https://egodivergente.com/noteshot/play/tirador.mp4>

### Las mismas respuestas en inglés

**mediaProjection.** User-requested screenshots. The user starts a session or asks for a capture and accepts the Android dialog. NoteShot takes one or more images to annotate and export in order, and keeps a single projection between captures until the user taps Stop; this is the default and can be turned off. It can be stopped from the notification or the app. It records no video or audio, and everything is processed on the device. *If deferred*, the screen may change and the user loses what they wanted to document. *If interrupted*, the pending capture is lost and a new session must be authorised; saved images remain.

**specialUse.** Floating edge handle that the user turns on to take screenshots while using other apps. It keeps the handle within reach and opens the gesture pad only when asked. It is off by default and can be turned off in NoteShot or with "Hide" in its notification. Taking a screenshot requires its own authorisation. No other service type describes a floating control. *If deferred*, the control would be missing right after switching apps, when it is needed. *If interrupted*, the handle disappears and the gesture in progress is lost.

### Mostrar sobre otras apps

Solo si Play lo pregunta: el acceso permite enseñar el tirador y el lienzo de gestos encima de la pantalla que se quiere capturar. Es opcional, se puede retirar en los ajustes de Android y no da acceso al contenido de la pantalla.

## Publicar una versión

1. Subir `versionCode` y `versionName` en `app/build.gradle.kts`, anotar el cambio en `CHANGELOG.md` y escribir `changelogs/<versionCode>.txt` en los dos idiomas (500 caracteres como máximo).
2. `./gradlew ciRelease` genera el AAB para Play, sin el enlace promocional. `./gradlew ciReleaseApk` genera el APK para GitHub.
3. Firmar con la clave de siempre y comprobar el certificado.
4. En Play Console: primero prueba interna; después, producción. Subir también `mapping.txt` para que los fallos lleguen legibles.

Las cuentas personales creadas después del 13 de noviembre de 2023 necesitan una prueba cerrada con 12 personas durante 14 días seguidos antes de pedir el acceso a producción.
