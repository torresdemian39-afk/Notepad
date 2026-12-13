# NotasPad — app de notas para Poco Pad 12.1 (Android nativo, Kotlin)

## Cómo obtener el APK (GitHub Actions, sin instalar nada)

1. Entra a https://github.com/new y crea un repositorio (por ejemplo `NotasPad`, puede ser privado).
2. En el repositorio vacío toca **"uploading an existing file"**.
3. Descomprime `NotasPad.zip` en tu computadora y **arrastra todo el contenido** de la carpeta `NotasPad`
   (las carpetas `app`, `.github` y los archivos `.kts`, `gradle.properties`). Toca **Commit changes**.
   - Si la carpeta `.github` no se sube (en Mac está oculta): en el repo toca **Add file → Create new file**,
     escribe el nombre `.github/workflows/build.yml` y pega el contenido de ese archivo.
4. Ve a la pestaña **Actions**. Se ejecuta "Compilar APK" (tarda ~5 min). Si no inicia, toca "Compilar APK" → **Run workflow**.
5. Cuando termine (palomita verde), abre la ejecución y descarga **NotasPad-apk** (abajo, en *Artifacts*).
6. Pasa el `app-debug.apk` a la tablet, ábrelo y permite "Instalar apps desconocidas".

Si sale una cruz roja, copia el error del paso "Compilar" y compártelo para corregirlo.

## Funciones
- Hojas: Carta, A4, Oficio México, Legal, A5, A3, Francesa, Tabloide, Cuadrada, 16:10; vertical u horizontal.
- Tipos: blanco, raya, raya angosta, doble raya, cuadrícula 5 mm y 7 mm, milimétrico, francés (Seyès), puntos, Cornell, pentagrama, isométrico; 9 colores de papel.
- Pinceles: bolígrafo, pluma fuente, pincel, lápiz (textura), plumón, caligrafía, aerógrafo, neón, resaltador; grosor y opacidad.
- Stylus: presión con curva ajustable, rechazo de palma (automático al detectar stylus), botón lateral (borrador o lazo), punta borradora, cursor flotante (hover), baja latencia, suavizado, "dibuja y mantén" para figuras perfectas.
- Gestos: pellizcar para zoom, 2 dedos = deshacer, 3 dedos = rehacer.
- Borrador preciso / trazo completo / solo resaltador.
- Lazo: mover, escalar, girar (con imán a 15°), duplicar, copiar/cortar/pegar, color, frente/fondo, **agrupar/desagrupar, bloquear/desbloquear**.
- Formas: línea, flecha, rectángulo, elipse, triángulo, rombo, estrella, hexágono, con relleno.
- Texto: 10 fuentes del sistema + importar .ttf/.otf, negrita, cursiva, alineación, tamaño, color.
- Escritura mejorada: suavizar trazos y **convertir escritura a mano en texto** con la fuente que elijas (ML Kit).
- Imágenes: insertar, **quitar fondo con IA**, quitar fondo por color, varita mágica, borrador, restaurar, recortar.
- Láser para presentar, mano para desplazar.
- Exportar PDF, PNG y respaldo .zip (y reimportarlo). Autoguardado.

## Novedades 2.0
- Girar la hoja libremente con dos dedos (se endereza sola cerca de 0°/90°/180°; botón «Enderezar»).
- Capas por hoja: crear, ocultar, bloquear, opacidad, ordenar, duplicar, mover objetos a otra capa.
- Insertar: tablas editables, notas adhesivas, mapas conceptuales (ideas conectadas), cintas decorativas.
- Pinceles descargables y 6 pinceles de sello incluidos (tiza, acuarela, carboncillo, etc.).
- Portadas para las libretas (diseños o imagen propia).
- Interfaz: modo oscuro, fuente, color de acento y color de botones personalizables.
- Firma fija: los APK nuevos se instalan encima del anterior.

## Formato de pincel (.json)
Un enlace directo a una imagen PNG/JPG también sirve (lo oscuro u opaco se vuelve el trazo).
```json
{
  "name": "Mi pincel",
  "stamp": "https://ejemplo.com/sello.png",
  "spacing": 0.15,
  "scatter": 0.0,
  "rotation": 0,
  "sizeJitter": 0.0,
  "opacity": 0.8,
  "pressureSize": true,
  "pressureOpacity": false,
  "follow": false
}
```
`stamp` puede ser una URL, una ruta relativa al JSON o `data:image/png;base64,...`.

## Novedades 2.1 (rendimiento + PDF)
- Trazos más ligeros para la GPU (contorno en vez de un círculo por punto): fluido con zoom y muchos trazos.
- El trazo en curso se dibuja por trozos; mover objetos ya no vuelve a dibujar toda la hoja en cada cuadro.
- Las cintas guardan su dibujo ya calculado; las hojas lejanas liberan memoria.
- Autoguardado en segundo plano (ya no traba el dibujo cada 30 s).
- Abrir PDF desde la biblioteca: cada página es una hoja donde puedes subrayar con el resaltador, escribir y pegar notas.
- Vista: cascada, libro (dos hojas) u horizontal. La libreta abre donde te quedaste.
