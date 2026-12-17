# Vereda (Android)

## Opción A: obtener el APK sin instalar nada (GitHub Actions)
1. Crea un repositorio en github.com y sube el contenido de esta carpeta (incluida `.github`).
2. Entra en la pestaña **Actions** > **Compilar APK** > **Run workflow**.
3. Cuando termine (unos 5 min), descarga el artefacto **vereda-apk**, descomprímelo y pasa `app-debug.apk` al celular.
4. En el celular, abre el APK y permite "instalar apps de orígenes desconocidos".

## Opción B: compilar en tu computadora
Necesitas Node 20, Java 17 y Android SDK (Android Studio).
    npm install
    npm run android:setup
    npm run android:apk
El APK queda en `android/app/build/outputs/apk/debug/app-debug.apk`.

## Editar la app
Todo el código está en `www/index.html`. Después de cambiarlo: `npx cap sync android`.
