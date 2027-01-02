# MickStudio

Un estudio tipo OBS dentro del telefono, **solo para Android**, para transmitir juegos del
movil a Twitch, Kick y otros **a la vez**, con el control que da OBS en escritorio:
escenas, capas, mezclador de audio, grabar y transmitir, sin necesitar una PC.

Estado (2026-12-28): **editor de escenas y capas funcionando**, con grabacion y transmision a
varios destinos, mezclador, burbuja para manejar todo sobre el juego y los chats de Twitch y Kick juntos. Faltan los perfiles de calidad. El logo es temporal. Nombre provisional.

> Proyecto independiente, no afiliado a OBS Project.

## El problema

Ya existen apps para transmitir desde el telefono (Streamlabs, PRISM Live Studio,
Larix Broadcaster), pero dan menos control que OBS en escritorio.

**Pendiente:** anotar que le falta exactamente a cada una. Esa lista define el
producto; sin ella se terminaria haciendo una alternativa mas.

Lo que tiene que cumplir:

- Es para **transmitir juegos del telefono**: lo principal es la pantalla con el audio del
  juego y el microfono. La camara es secundaria.
- Tiene que salir a **varios destinos a la vez** (Twitch, Kick).
- Tiene que ser mas elaborado que compartir pantalla: capas, escenas y control como en OBS.
- Seria util una **camara virtual** que Discord detecte (ver "Discord y camara virtual").

## Que es y que no es

- **Es** un estudio que corre en el telefono: compone, graba y transmite desde ahi.
- **No es** un control remoto del OBS de una PC. (Supuesto, a confirmar.)

## Que se toma de OBS

| OBS escritorio | En el telefono |
|---|---|
| Escenas | Varias, con cambio al toque y transicion |
| Fuentes | Pantalla, imagen, texto; despues camara, video y web |
| Lienzo | Mover, escalar, recortar y ordenar capas con los dedos |
| Mezclador | Microfono y audio interno, con volumen, silencio y medidor |
| Salida | Grabar a archivo y transmitir por RTMP/RTMPS; despues SRT |
| Perfiles | Resolucion, fps, bitrate y destino guardados |

Fuera de alcance: iPhone, plugins de OBS y paridad total con el escritorio.

## Primera version

1. Hecho: capturar pantalla, audio del juego y microfono; grabar y transmitir a varios destinos
   RTMPS con reconexion.
2. Hecho: capas de pantalla, imagen, texto y color, editables en el lienzo. Falta recortar.
3. Hecho: varias escenas y cambio en vivo, con fundido, desde la app, la notificacion o la
   burbuja sobre el juego.
4. Hecho: mezclador, con volumen de juego y microfono por separado y silencio del microfono.
   Falta el medidor de nivel.
5. Hecho: cuentas de Twitch y Kick guardadas cifradas. Faltan los perfiles de calidad.
6. Hecho: chats de Twitch y Kick, juntos o por separado. Despues: camara en un recuadro y alertas.

Cada paso se prueba en un telefono real antes de seguir con el proximo.

## Discord y camara virtual

- **Camara virtual: Android no se la permite a una app comun.** La interfaz existe, pero
  pide un permiso reservado a apps del sistema (`CREATE_VIRTUAL_DEVICE`).
- **Capturar a la vez en MickStudio y en Discord tampoco**: al empezar una captura de
  pantalla, Android corta la anterior.
- **Camino posible**: MickStudio dibuja las capas como ventana flotante sobre el juego y
  Discord comparte la pantalla completa, con las capas incluidas. Sin transmitir a Twitch o
  Kick en ese momento. Falta probarlo.
- Con una PC a mano: enviar el vivo a OBS y usar ahi su camara virtual.

## Editor

- **Lienzo**: tocar elige una capa; arrastrar la mueve, con guias al centro y a los bordes; las
  esquinas la agrandan y dos dedos la agrandan o giran. Una capa bloqueada no se toca desde ahi.
- **Lista de capas**: la de arriba tapa a las demas. Ahi se ocultan, bloquean, ordenan, duplican
  y borran, y se ajustan tamaño, opacidad y giro con numeros.
- **Los cambios salen al aire al momento**, como en OBS sin modo estudio. Deshacer nunca cambia
  la escena que esta en vivo, salvo que haya dejado de existir.
- **La pantalla del juego aparece como un recuadro de muestra**: la vista previa no la captura.
- Todo se guarda solo en el telefono. Las grabaciones quedan en `Movies/MickStudio`.

Por que esta hecho asi:

- Las medidas van en un **lienzo virtual de 1920x1080**, con `x`, `y` en el centro de la capa: el
  editor y la salida usan los mismos numeros con cualquier resolucion.
- **`EscenaRender` compone todo en una pasada**. Los filtros de RootEncoder hacen una pasada de
  pantalla completa por capa y no dejan poner nada debajo de la captura.
- Textos e imagenes son mapas de bits que comparten el editor y la salida, asi se ven igual.

## Cuando Android corta la captura

Android la corta al **bloquear la pantalla** (comprobado en Android 16), si otra
app empieza a capturar y si se toca "dejar de compartir". Es del sistema y no se puede evitar:

- **Transmitiendo**, el vivo sigue con el resto de la escena, sin la pantalla y en silencio. Se
  vuelve con "Volver a capturar" en la app, la burbuja o la notificacion; a los 5 minutos termina.
  En silencio a proposito: quien bloqueo el telefono puede no saber que sigue en vivo.
- **Solo grabando**, se cierra el archivo y queda guardado.
- **"Compartir informe"**, en el mismo menu, junta version, telefono y que fue pasando, sin claves.

## Manejarlo sin entrar a la app

- **Burbuja**: al tocarla se abre un panel con el chat de todas las plataformas y una fila de botones:
  terminar, chat, escenas, microfono, volumenes, opacidad y abrir la app. Terminar pide dos toques.
- **El panel** se mueve desde arriba, se agranda desde la esquina y se reduce otra vez a la burbuja.
  La opacidad (20 a 100%) es solo del fondo: el texto lleva sombra y se lee igual. Recuerda tamaño
  y opacidad.
- Sale en el video, porque Android lo captura como a cualquier ventana; se quita desde el menu de
  arriba. En vivo, mientras se ve, la pantalla no se apaga sola.
- **"Burbuja siempre a mano"**, en ese menu, la deja tambien fuera del vivo, para empezar desde el
  juego. Pide el permiso de mostrarse sobre otras apps. Sin el, Android lo presta solo mientras dura
  la captura, y la burbuja se va si se corta.
- **Accesos directos**: manteniendo apretado el icono estan transmitir, grabar y mostrar la burbuja.
  Transmitir repite la ultima eleccion, y su nombre dice a donde sale.
- El permiso de capturar lo pide una actividad invisible (`CapturaActivity`) en su propia tarea: al
  aceptarlo se vuelve al juego y no a la app. Android lo exige cada vez; no se puede guardar.
- Se pide siempre la pantalla completa, por eso Android muestra "Compartir una app" como no compatible:
  asi la captura no se corta al salir de esa app.

## Chat

En el menu de arriba o en la burbuja. Pide el nombre de los canales, no las claves.

- **Todos** junta los mensajes con el logo de cada plataforma. Solo se lee: escribir en todas a la
  vez no esta, a proposito. No hace falta iniciar sesion.
- **La pestaña de cada plataforma** muestra su chat oficial, y ahi se escribe con la cuenta de uno.
  Conviene iniciar sesion desde la app antes de salir en vivo: la ventana flotante sale en el video.
  Con correo y contraseña; Google no deja entrar desde una pagina dentro de otra app.
- El panel toma el teclado solo mientras se escribe en el: si lo tuviera siempre, el juego perderia
  el foco y podria pausarse. Con el teclado abierto se acomoda encima, y en horizontal deja solo la
  caja de escribir (desde Android 11; antes puede quedar tapada).

Por que esta hecho asi:

- **Twitch** se lee por IRC como anonimo (`justinfan`). Lo que borra un moderador se borra de la lista.
- **Kick** se lee preguntando cada 3 s a la direccion que usa su propia pagina, que no esta
  documentada y puede cambiar. Lo oficial son webhooks, que necesitan un servidor.
- **Para escribir en Kick** su API pide un secreto de desarrollador en cada inicio de sesion, y en una
  app publica cualquiera lo sacaria del APK. Por eso se usa su chat web.
- Si la pagina del chat se cae, `onRenderProcessGone` la cierra sola. Sin eso Android cierra la app
  entera, con el vivo.

## Actualizar desde la app

Al abrirse busca en los releases de GitHub (`actualizaciones.repo` en `gradle.properties`), y con
"Actualizar" descarga e instala; Android siempre pide confirmar. Para que una version se ofrezca:

- La etiqueta es el numero (`v0.3.0`), mayor que el instalado, y `versionCode` tambien sube.
- El release lleva un `.apk` firmado con la misma llave. Cuentan los de prueba, no los borradores.
- Lo que va antes de "## Instalar" en las notas se muestra en la app.

Google Play no permite que una app se actualice por su cuenta: para publicarla ahi hay que quitarlo.

## Conectar Twitch y Kick

- **Pegar la clave** funciona en las dos, sin configurar nada. Se pega una vez: queda cifrada en
  el telefono y despues solo se elige a cuales transmitir. La de Twitch sale de Creator Dashboard >
  Settings > Stream; la de Kick, del panel de creador, junto con la direccion del servidor.
- **Iniciar sesion en Twitch** trae la clave sola. El boton aparece si la app se compilo con un
  client ID propio: registrar una app en `https://dev.twitch.tv/console/apps` con tipo de cliente
  **Public** y ponerlo en `local.properties` (no va a Git) o en la variable `TWITCH_CLIENT_ID`:

  ```properties
  twitch.clientId=tu_client_id
  ```

  El permiso se usa para leer la clave y se devuelve al momento, asi no se guardan tokens. Si se
  restablece la clave en Twitch, hay que quitar la cuenta y conectarla de nuevo.
- **Iniciar sesion en Kick no**: su documentacion exige un `client_secret` para canjear el permiso, y dentro
  de un APK cualquiera puede sacarlo. Haria falta un servidor propio que lo guarde.

## Tecnica propuesta

- **Kotlin nativo**, no Flutter: casi todo el trabajo es camara, GPU, codificador y
  servicios de Android, y con Flutter habria que escribirlo nativo igual.
- Pantalla con `MediaProjection`, composicion con OpenGL ES y codificacion con `MediaCodec`.
- **RootEncoder** 2.8.2 para captura, composicion en GPU, codificacion y RTMP/RTMPS a varios
  destinos (`MultiStream`). Licencia Apache-2.0 y con versiones nuevas en 2026. Cosas a saber:
  - No repone los reintentos al reconectar: hay que llamar a `setReTries` en cada conexion.
  - Sus contadores de red vuelven a cero al reconectar.
  - Sin `setForceRender`, una pantalla quieta deja de mandar video.
- **Un codificador para todos los destinos**: ahorra calor, pero el destino con peor red
  decide la calidad de todos, y la subida de internet se multiplica por cada destino.
- **Si se agrega la camara, cuidado con el calor**: en el TECNO POVA 5, con la plantilla de
  grabacion de video, el servicio de camara uso 219% de CPU (la app, 39%), el telefono llego a
  estado termico 3 de 6 y se perdieron cuadros.
- Las claves de transmision se guardan cifradas con Android Keystore y nunca salen en
  logs.

## Rendimiento (requisito, no mejora posterior)

- **El video no sale de la GPU**: la pantalla entra como textura, se compone
  con OpenGL ES y va directo a la superficie del codificador, sin copiar cuadros a
  la CPU.
- **Un solo codificador** cuando grabar y transmitir usan la misma calidad.
- **Componer solo lo que cambia**: texto e imagenes se dibujan una vez y se reutilizan.
- **La vista previa no manda**: puede bajar de fps o apagarse sin afectar la salida.
- **Sin crear objetos por cuadro**, para evitar pausas del recolector de memoria.
- **Se adapta**: baja bitrate si la red no da, y fps o resolucion si el telefono se
  calienta (API termica de Android), avisando en pantalla.
- **Se degrada segun el equipo**: consultar que soporta el codificador en vez de
  asumir 1080p60.

Se mide en cada etapa, en un telefono real de gama media: fotogramas perdidos,
temperatura, bateria, memoria y desfase de audio y video. Los objetivos en numeros se
fijan con los resultados de la prueba minima.

## Limites que hay que saber desde el principio

- **Audio interno**: solo desde Android 10, y cada app puede prohibir que la capturen.
- **Pantalla**: Android pide permiso para capturar y exige un servicio con
  notificacion visible. El contenido protegido (DRM) sale en negro.
- **Calor y bateria**: jugar, componer y codificar a la vez calienta. Hay que medir
  fotogramas perdidos y temperatura, y bajar calidad antes de que se corte.
- **Licencia**: el codigo de OBS es GPL. Si se reutiliza, la app distribuida tambien
  tiene que ser GPL. Inspirarse en como funciona no obliga a nada, pero no usar su
  nombre ni su logo.

## Compilar y probar

Sale a 1080p, 30 fps y hasta 6 Mbps. Corre como servicio, asi que sigue mientras se juega.

Compilar e instalar (en NixOS; en otro sistema, JDK 17, Gradle 8.14 y el SDK 35):

```sh
nix-shell --run "gradle testDebugUnitTest assembleDebug"
adb push app/build/outputs/apk/debug/app-debug.apk /data/local/tmp/ms.apk
adb shell pm install -r /data/local/tmp/ms.apk
```

Para pasarsela a otra persona, un APK firmado (`gradle assembleRelease`). La firma sale de
`local.properties`, que no va a Git: `firma.archivo` (ruta del almacen, con el alias `mickstudio`)
y `firma.clave`. **Guardar copia de los dos**: sin esa llave no se puede actualizar la app a quien
ya la instalo. La version de depuracion lleva otra firma: hay que desinstalarla antes.

Tocar "Transmitir", conectar las cuentas y aceptar la captura de **toda la pantalla**. Con "Probar Twitch sin salir en vivo", Twitch recibe el video sin salir en vivo; Kick no tiene ese
modo. **Todo lo que aparece en pantalla sale en el vivo, notificaciones incluidas**: activar
"No molestar". Para medir temperatura, desenchufar el telefono.

Contra un servidor RTMP propio, sin cuentas (solo en builds de depuracion):

```sh
adb reverse tcp:1935 tcp:1935
adb shell am start -n com.mickaell.mickstudio/.MainActivity --es minutos 3 \
  --es destinos rtmp://127.0.0.1:1935/app/a,rtmp://127.0.0.1:1935/app/b
```

Con `minutos`, la prueba termina sola y deja un CSV con una lectura cada 10 segundos y un TXT
con el resumen:

```sh
adb pull /sdcard/Android/data/com.mickaell.mickstudio/files mediciones
```

### Resultados (TECNO POVA 5, Helio G99, Android 14; 2026-12-28)

Pruebas de 3 minutos, enchufado, a dos destinos locales por cable USB:

| Escena | fps | Cuadros perdidos | Estado termico | Bateria | Memoria maxima |
|---|---|---|---|---|---|
| Pantalla quieta | 27,67 | 3,0% | 0 de 6 | 38 a 37 C | 341 MB |
| Ruido animado y escena tipo juego, con `setForceRender` al doble | 30,00 | 0,24% | 0 de 6 | 37 a 38 C | 342 MB |

- **Corte de un destino**: se reconecto solo y el otro no perdio la conexion.
- **Bitrate**: con la escena tipo juego sube de 1 a 6 Mbps en unos 40 segundos. Con ruido puro
  el codificador no obedece (10 a 15 Mbps pedidos 6); es un caso irreal.
- **Sin medir**: red lenta sostenida con una escena normal; si un destino lento afecta al
  otro (por USB no se puede: adb frena todos los canales juntos); un juego real; 30 minutos
  desenchufado; Twitch y Kick de verdad; que se oiga el audio del juego.

## Para el chat que siga

Seguir con "Primera version" por los perfiles de calidad, y terminar las mediciones.
