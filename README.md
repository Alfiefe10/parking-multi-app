# Parking Multi

Apunta solo dónde dejas cada coche, para Android e iPhone. Sin cuenta ni servidor: los datos se quedan en el móvil.

**En desarrollo.** Las [versiones de prueba](https://github.com/Alfiefe10/parking-multi-app/releases) se instalan como «Parking (prueba)», aparte de la app definitiva.

## Qué hace

- Al separarse el móvil del Bluetooth del coche, guarda el sitio sin que toques nada.
- Lleva varios coches, cada uno con su sitio y su historial.
- Si no está seguro del punto, lo dice y te pregunta. Un corte de Bluetooth en marcha no borra el sitio bueno.
- Planta y nota para encontrarlo en un garaje.
- Exporta e importa los datos, y guarda una copia automática en la carpeta que elijas.

En iPhone, el guardado automático necesita una automatización de la app Atajos por cada coche.

## Cómo está hecho

| Carpeta | Contenido |
|---|---|
| `core` | Kotlin compartido: reglas, base de datos y copia de seguridad |
| `android/app` | App de Android, con Jetpack Compose |
| `ios` | App de iPhone, con SwiftUI |

## Compilar

Android (JDK 21 y el SDK de Android):

    ./gradlew :android:app:assembleRelease

iPhone (macOS, Xcode 26 o posterior y [XcodeGen](https://github.com/yonaskolb/XcodeGen)):

    cd ios && xcodegen && open ParkingMulti.xcodeproj

Solo las pruebas del núcleo, en cualquier equipo con JDK 21:

    ./gradlew -PsoloJvm :core:jvmTest

Cómo decide la app, las pruebas y las versiones: [docs/desarrollo.md](docs/desarrollo.md).

## Licencia

[MPL-2.0](LICENSE)
