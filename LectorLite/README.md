# Lector Lite

Lector de PDF, EPUB, CBZ y CBR para tablets modestas (Android 5.0 o superior; pensado para
Lenovo Tab E7 con Android 8.1). Sin internet, sin anuncios, sin permisos: ni siquiera pide acceso a
la red. Los libros se eligen con el selector de archivos de Android.

## Cómo obtener el APK (sin instalar nada en tu computadora)

1. Crea una cuenta gratis en github.com y un repositorio nuevo (privado está bien).
2. Sube TODO el contenido de esta carpeta, incluida la carpeta oculta `.github`.
   Lo más fácil es desde un computador con GitHub Desktop, o con `git push`.
3. En la pestaña **Actions** → "Compilar APK" → espera ~5 min.
4. Abre la ejecución terminada, baja a **Artifacts** y descarga `LectorLite-apk`.
5. Descomprime, copia `app-release.apk` a la tablet e instálalo (permite "orígenes desconocidos").

Alternativa: abre la carpeta en Android Studio y usa Build → Build APK(s).

## Uso

- Toque en el 30 % derecho / izquierdo de la pantalla: página siguiente / anterior.
- Toque en el centro: barra inferior (barra de progreso + Menú).
- Menú: tema día/sepia/noche, tamaño de letra (EPUB), índice (EPUB),
  ajuste al ancho o página completa (PDF/cómic), dirección manga (cómic).
- Pellizcar para ampliar en PDF y cómics. Recuerda la última página de cada libro.

## Decisiones pensadas para poca RAM (1 GB)

- Solo una página (más la siguiente precargada) en memoria; caché limitada a 24 MB.
- Cómics: imágenes reducidas al decodificar y en RGB_565 (mitad de memoria).
- CBR: se extrae una vez a la caché (un solo cómic a la vez) para poder pasar páginas rápido.
- Sin AppCompat, sin librerías de interfaz, sin animaciones. Solo dependencia: junrar (para CBR).

## Limitaciones conocidas (v1.0)

- EPUB con vista de desplazamiento por pantallas (no columnas); sin subrayados ni notas.
- PDF protegidos con contraseña no se abren. CBR con contraseña tampoco.
- No hay biblioteca con carpetas: abres archivos y se listan los recientes.
- Las llaves de firma (`app/lector.jks`) son personales y de ejemplo; no es para publicar en Play Store.
