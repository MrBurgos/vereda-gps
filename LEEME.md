# Vereda (Kotlin nativo)

App Android hecha con Kotlin y Jetpack Compose. Mapas con osmdroid (OpenStreetMap, OpenTopoMap, Esri, HOT).

## Compilar el APK con GitHub Actions
1. Sube todo este proyecto a la raíz del repositorio (incluida la carpeta `.github`).
2. Crea los 4 secretos de la llave de firma (ver `LEEME-LLAVE.txt`, que se entrega aparte).
3. En **Actions > Compilar APK > Run workflow** (o con cada push). Al terminar, descarga:
   - `vereda-apk`: el APK para instalar en el teléfono.
   - `vereda-aab-play-store`: el paquete AAB para Play Store.

Todas las compilaciones firmadas con la misma llave se pueden instalar una encima de otra sin perder datos.

## Compilar en tu computadora
Necesitas JDK 17 y Android Studio (o el SDK de Android). Abre la carpeta en Android Studio, o ejecuta
`gradle assembleRelease` con Gradle 8.9. Para firmar, define las variables de entorno
`VEREDA_KEYSTORE`, `VEREDA_STORE_PASS`, `VEREDA_KEY_ALIAS` y `VEREDA_KEY_PASS`.

## Estructura
- `Geo.kt`, `Formats.kt`: coordenadas UTM/geográficas, declinación, KML/KMZ/CSV/GPX.
- `Gps.kt`, `Compass.kt`, `Recorder.kt`, `TrackingService.kt`: ubicación, brújula y grabación de rutas (sigue con la pantalla apagada).
- `Store.kt`, `AppState.kt`: datos guardados en el teléfono.
- `PanelScreen.kt`, `MapScreen.kt`, `ListScreens.kt`, `Root.kt`: pantallas.
