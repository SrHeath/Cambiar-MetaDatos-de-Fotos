<p align="center">
  <img src="docs/icon.png" alt="Icono de MetaFoto" width="128" height="128" />
</p>

<h1 align="center">MetaFoto — Cambiar Metadatos de Fotos</h1>

<p align="center">
  Aplicación Android para modificar la fecha y hora de captura de una o varias fotos creando nuevas copias limpias en la galería, sin alterar tus imágenes originales.
</p>

<p align="center">
  <a href="https://github.com/SrHeath/Cambiar-MetaDatos-de-Fotos/releases/latest">
    <img src="https://img.shields.io/github/v/release/SrHeath/Cambiar-MetaDatos-de-Fotos?label=Descargar%20APK&color=005D80&style=for-the-badge" alt="Descargar última versión" />
  </a>
</p>

---

## ¿Qué hace MetaFoto?

Cuando tomas una foto con el celular, el archivo guarda internamente cuándo fue capturada. Si necesitas organizar tu galería, corregir fotos con fecha incorrecta o ubicar una foto en un día y hora distintos en la línea de tiempo, **MetaFoto** genera una **copia nueva** con la fecha y hora que elijas para que aparezca ese día en Google Fotos, Galería de Samsung, Xiaomi u otras galerías de Android.

## Características principales

- **Edición individual y en lote:** selecciona **1 foto** o **hasta 50 fotos a la vez** desde el selector nativo de Android, con vista previa de la fecha final que recibirá cada imagen.
- **Tú eliges dónde guardar (por defecto `Imágenes / MetaFoto`):** tus fotos originales nunca se modifican ni se eliminan. Por defecto guarda en **`Imágenes / MetaFoto`**, y puedes cambiar fácilmente a **`Cámara (DCIM)`** o pulsar **`Elegir carpeta…`** para escoger cualquier carpeta de tu almacenamiento interno o Tarjeta SD.
- **Fecha también en el Gestor de Archivos:** permiso opcional *"Acceso a todos los archivos"* (Android 11+) para actualizar también la fecha física del archivo (`lastModified`) y evitar que el Gestor de Archivos muestre la hora actual.
- **Fecha y hora exactas:** selector de calendario y reloj en formato 24 horas, además de botones de ajuste rápido (`-1 día`, `-1 semana`, `-1 mes`, `-1 año`, `Hoy`, `Usar fecha original`).
- **3 modos para lotes (cuando eliges varias fotos):**
  - **Misma fecha:** todas las copias reciben exactamente la misma fecha y hora.
  - **Escalonada:** suma un intervalo fijo entre cada foto (`+10 seg`, `+1 min`, `+5 min`, `+15 min` o `+1 hora`) para que se vean tomadas de forma consecutiva.
  - **Conservar intervalos:** mueve la primera foto a la fecha elegida manteniendo las diferencias reales de tiempo entre todas las fotos del lote.
- **Renombrado automático opcional:** puede nombrar las copias con el formato `IMG_AAAAMMDD_HHMMSS.jpg` para que también coincida en los detalles de archivo.
- **Sin pérdida de calidad en JPG:** copia los bytes originales sin recomprimir. Si seleccionas una foto en formato **HEIC/HEIF** (donde Android no permite escribir EXIF de forma directa), la copia se convierte automáticamente a JPG de alta calidad (95%) conservando los metadatos de cámara.

## ¿Cómo funciona por dentro?

Para que cualquier galería de Android reconozca la nueva fecha tanto en la **vista de detalles** como en la **posición de la línea de tiempo**, MetaFoto actualiza las tres fuentes que consultan las galerías:

1. **Metadatos EXIF internos del archivo:** actualiza `DateTimeOriginal`, `DateTimeDigitized`, `DateTime`, la zona horaria (`OffsetTime*`), subsegundos y —si la imagen ya incluía etiquetas GPS— sincroniza también `GPSDateStamp` y `GPSTimeStamp` en UTC.
2. **Índice de la galería (`MediaStore`):** inserta la nueva copia con `DATE_TAKEN`, `DATE_MODIFIED` y `DATE_ADDED` ajustados a la fecha elegida y dispara el escaneo de medios al finalizar.
3. **Marca de tiempo del archivo (`lastModified`) y nombre de archivo:** sincroniza la fecha del sistema de archivos cuando el sistema lo permite y opcionalmente renombra el archivo con la nueva fecha.

> **Nota sobre Google Fotos en la nube:** en la galería local del dispositivo la copia aparecerá de inmediato en la nueva fecha. Si tienes copia de seguridad automática activada en Google Fotos para la carpeta `MetaFoto`, también se respaldará con esa fecha.

## Descarga e instalación (Android 8.0 o superior)

1. Ve a la sección de [**Releases**](https://github.com/SrHeath/Cambiar-MetaDatos-de-Fotos/releases/latest).
2. Descarga el archivo **`MetaFoto-v1.2.0.apk`** en tu teléfono Android.
3. Abre el archivo descargado y confirma la instalación (si es la primera vez que instalas un APK fuera de Play Store, Android te pedirá habilitar *"Instalar aplicaciones desconocidas"* para tu navegador o gestor de archivos).
4. Abre **MetaFoto**, elige 1 foto o varias, selecciona la nueva fecha y hora, y pulsa **Guardar nueva copia en galería**.

## Compilar desde el código fuente

### Requisitos
- JDK 17 (Gradle lo resuelve automáticamente mediante Foojay Toolchain si no está instalado)
- Android SDK 36 (`compileSdk = 36`, `minSdk = 26`)

### Comandos

```bash
# Ejecutar pruebas unitarias
./gradlew testDebugUnitTest

# Compilar APK de depuración
./gradlew assembleDebug
```

El APK generado quedará en `app/build/outputs/apk/debug/app-debug.apk`.

## Tecnologías utilizadas

- **Kotlin** y **Jetpack Compose** (Material 3)
- **AndroidX ExifInterface** para lectura y escritura de metadatos EXIF
- **Android Photo Picker** (`PickVisualMedia` / `PickMultipleVisualMedia`) y **MediaStore API**
- **Coil** para carga eficiente de miniaturas
