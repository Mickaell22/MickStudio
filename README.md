# MickStudio

Un estudio tipo OBS dentro del telefono, **solo para Android**: escenas, fuentes, mezclador de audio, grabar
y transmitir, sin necesitar una PC.

Estado: **idea** (2026-12-28). Sin codigo todavia. Nombre provisional.

> Proyecto independiente, no afiliado a OBS Project.

## El problema

La app la pidio otra persona: quiere usar en el movil lo que hace OBS en escritorio.
Ya existen apps para transmitir desde el telefono (Streamlabs, PRISM Live Studio,
Larix Broadcaster), pero no le resultan tan buenas como OBS.

**Pendiente:** anotar que le falta exactamente a cada una. Esa lista define el
producto; sin ella se terminaria haciendo una alternativa mas.

## Que es y que no es

- **Es** un estudio que corre en el telefono: compone, graba y transmite desde ahi.
- **No es** un control remoto del OBS de una PC. (Supuesto, a confirmar.)

## Que se toma de OBS

| OBS escritorio | En el telefono |
|---|---|
| Escenas | Varias, con cambio al toque y transicion |
| Fuentes | Camara, pantalla, imagen, texto; despues video y web |
| Lienzo | Mover, escalar, recortar y ordenar capas con los dedos |
| Mezclador | Microfono y audio interno, con volumen, silencio y medidor |
| Salida | Grabar a archivo y transmitir por RTMP/RTMPS; despues SRT |
| Perfiles | Resolucion, fps, bitrate y destino guardados |

Fuera de alcance: iPhone, plugins de OBS y paridad total con el escritorio.

## Primera version

1. Una escena con camara, imagen y texto, editable en el lienzo.
2. Grabar a MP4 con codificacion por hardware.
3. Captura de pantalla y audio interno.
4. Varias escenas y cambio en vivo.
5. Transmitir por RTMPS a YouTube o Twitch, con reconexion si cae la red.

Cada paso se prueba en un telefono real antes de seguir con el proximo.

## Tecnica propuesta

- **Kotlin nativo**, no Flutter: casi todo el trabajo es camara, GPU, codificador y
  servicios de Android, y con Flutter habria que escribirlo nativo igual.
- Camara con Camera2/CameraX, pantalla con `MediaProjection`, composicion con OpenGL
  ES y codificacion con `MediaCodec`.
- Evaluar primero **RootEncoder** (codificacion y RTMP/SRT en Android) antes de
  escribir esa parte. Confirmar licencia y mantenimiento.
- Las claves de transmision se guardan cifradas con Android Keystore y nunca salen en
  logs.

## Rendimiento (requisito, no mejora posterior)

- **El video no sale de la GPU**: camara y pantalla entran como texturas, se componen
  con OpenGL ES y van directo a la superficie del codificador, sin copiar cuadros a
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

## Preguntas para quien la pidio

- Que apps probo y que le falto en cada una.
- Para que la quiere: juegos del telefono, camara en vivo, clases, eventos.
- En que modelo de telefono y con que version de Android.
- Grabar, transmitir o las dos; a que plataforma.
- Si es un encargo pagado, para cuando, y si quiere publicarla en Play Store.

## Para el chat que siga

Empezar por las preguntas de arriba. Si no hay respuestas todavia, hacer una prueba
minima: camara mas una imagen encima, grabadas a 1080p durante 30 minutos en un
telefono real, midiendo fotogramas perdidos y temperatura. Eso dice si la base
aguanta antes de construir la interfaz.
