# Desarrollo

Lo que hace falta saber antes de tocar el código. Lo que hace la app está en el [README](../README.md).

## Cómo guarda un aparcamiento en Android

1. `detect/CarReceiver` recibe el aviso de que el Bluetooth del coche se ha soltado, o de que se ha desenchufado Android Auto. Funciona con la app cerrada.
2. Se guarda al instante un aparcamiento **provisional** con la última posición conocida. Si luego el sistema corta la app, algo queda.
3. `detect/CaptureService` mide hasta 45 segundos en primer plano. Si el sistema no le deja arrancar, mide `CaptureWorker`.
4. `rules/ParkingRules` decide qué hacer con lo medido, y `notify/Notices` avisa.
5. Si al rato el coche vuelve a conectar y aquello era un corte, el aparcamiento se anula y vale el anterior.

La posición elegida no es la más precisa, sino la que menos puede haberse alejado del coche: a los 40 segundos ya puedes ir andando a 50 metros (`rules/Capture.kt`).

Solo se usa el `LocationManager` de Android. No hay librerías de Google.

## Reglas

| Caso | Qué pasa |
|---|---|
| Reconecta en menos de 2 minutos | Era un corte: se anula |
| Parecía en marcha o el Bluetooth se apagó, y reconecta en menos de 30 minutos | Se anula |
| Lo guardaste a mano, lo corregiste o tiene detalles | No se anula nunca solo |
| Viaje de menos de 3 minutos y el coche a menos de 100 m de donde estaba | Vale el aparcamiento anterior, con su nota |
| Viaje de menos de 3 minutos a otro sitio | Dudoso |
| Precisión peor que 50 m, posición de más de 3 minutos antes, o ninguna | Dudoso |

Un aparcamiento dudoso se guarda igual, pero la app lo dice y pregunta. Los números están en `ParkingRules` y en `Capture`; cada regla tiene su prueba en `core/src/commonTest` y `core/src/jvmTest`.

## Datos

- Base de datos SQLite con Room, en `core`. El esquema de cada versión está en `core/schemas`: si cambias una tabla, sube la versión y añade la migración.
- La copia es un zip con `meta.json`, `data.json` y `photos/`. No lleva la base de datos, para que Android e iPhone lean las mismas copias.
- Restaurar mezcla: añade lo que falta y, de lo repetido, conserva lo más reciente. Hacerlo dos veces no cambia nada.
- `data/Legacy.kt` lee las copias de la app anterior (hasta la 0.17).
- La copia automática se hace un minuto después del último cambio. Guarda un zip por día y conserva los 10 últimos.

## iPhone

iOS no avisa a una app cerrada de que se ha soltado el Bluetooth de un coche. Por eso el guardado automático depende de una automatización de Atajos que ejecuta `ios/App/ParkIntent.swift`.

Está probado que compila y arranca en el simulador. **No se ha probado en un iPhone real**, así que el guardado desde Atajos está sin confirmar.

## Pruebas

| Qué | Dónde |
|---|---|
| Reglas, datos y copias | `./gradlew -PsoloJvm :core:jvmTest` |
| Recorrido completo en un emulador, con la app cerrada al soltarse el coche | `android/recorrido/recorrido.py`, en cada cambio |
| Núcleo y arranque en el simulador de iPhone | `.github/workflows/iphone.yml` |

La app apunta lo que va pasando en `Android/data/<id>/files/registro.txt`. Lleva posiciones: no lo adjuntes en una incidencia sin revisarlo. `android/comparar.py` cruza el registro de la app anterior con el de esta y dice a cuántos metros queda cada aparcamiento.

## Versiones de prueba

Cada cambio en `main` que toca Android y pasa el recorrido se publica solo como `1.0.0-beta.N`, donde N es el número de ejecución y también el `versionCode`. Se conservan las 10 últimas.

- Se instalan como «Parking (prueba)», con el id `com.alfiefe.parking.prueba`, y conviven con la definitiva.
- Van firmadas con una clave que solo sirve para pruebas. La definitiva no está en el repositorio.
- La etiqueta es `beta` porque ObtainX solo ordena las habituales en inglés. Con `prueba` no sabía cuál era la más nueva.
- El id `com.alfiefe.parking` no se cambia: es el de las instalaciones que ya existen.

## Qué falta

- **Android:** mapa, foto, parquímetro, varios dispositivos por coche, unir coches, Home Assistant, mosaico, accesos directos, tema negro e idiomas.
- **iPhone:** ajustes, copia, foto, parquímetro y widget.
- **Sin confirmar con un coche:** el guardado por Bluetooth y el del cable de Android Auto.
