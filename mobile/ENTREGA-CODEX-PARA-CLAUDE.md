# Notflix · Entrega de Codex para integrar con Claude

19-11-2026 · Documento privado de trabajo para preparar las notas de versión tras integrar y comprobar ambas aportaciones.

## TV · Implementación de Sol con evidencia

Rama de laboratorio `notflix/nf-003-m0`, en `C:\Users\Usuario\Desktop\Notflix\code\NuvioTV`. Esa es la copia que contiene los cambios de Sol. La carpeta aparte `Netflix` se reservó como referencia de solo lectura. Los informes de resultados están en `docs/evidencia/` de la raíz del proyecto. Las revisiones de Claude tienen su propio archivo `NF-003-MXX-revision-Claude.md`. La base conjunta de laboratorio `7fa1b7579` incluye M68–M72. Cada pareja de informes permite identificar la implementación inicial de Sol y las correcciones posteriores de Claude.

| Trabajo de Sol | Cambio | Evidencia |
|---|---|---|
| M69 | Fluidez de Inicio Notflix: carga anticipada de filas, publicación al llegar cada catálogo, panel con metadatos disponibles, animaciones más livianas y transición de fondos que conserva la última imagen cargada. | `NF-003-M69-resultados.md`. Compilación y JVM. Medición A/B y rendimiento en Xiaomi pendientes. |
| M70 | Rotación del banner, sugerencias al abrir Buscar, tamaño y retorno de foco de Mi lista, Deshacer con el mando, nombres de títulos ocultos y pista de botones. | `NF-003-M70-resultados.md`. 485 JVM y 63 Compose aprobadas en su tanda. |
| M71 | Controles Notflix con saltos de 10 s, barra de progreso, paneles Audio/Subtítulos y Más, y orden de botones configurable por perfil. | `NF-003-M71-resultados.md`. 79 JVM y 50 Compose del área. La suite amplia registró cuatro fallos heredados de M65. |
| M72 | Ajustes Notflix en siete secciones, opciones avanzadas y restauración de foco y navegación al volver, reutilizando los gestores existentes. | `NF-003-M72-resultados.md`. Compilación y pruebas propias aprobadas. La tanda amplia registró diez fallos presentes en APK anteriores a M72. |
| M8 compartida | «Para ti» en Inicio y sugerencias iniciales de Buscar. Toma hasta seis películas repartidas por el historial, con dos consultas simultáneas, y excluye títulos vistos u ocultos. | `NotflixPersonalRows.kt`, `HomeScreen.kt`, `SearchScreen.kt` y `NotflixPersonalRowsTest.kt`. Cambios locales de TV. §20.1 del informe móvil registra las dos compilaciones Kotlin y siete JVM aprobadas. |

**Revisión posterior de Codex.** Se inspeccionó el estado de la TV en `d9ffdbc71` más cambios locales. Se comprobaron en código Kids, PIN, las rutas de integración y la sincronización, y se contrastó la release pública beta.4.1. Se dejan sin atribuir en este traspaso M68, el trabajo anterior sin firma de Sol y los cambios locales de colecciones y pruebas de red de autoría sin confirmar. La corrección local de colecciones y «Para ti» deben compararse con el árbol de Claude antes de integrarlos.

**Sin probar en TV física.** Mando y fluidez en Xiaomi, recorrido Kids/PIN, QR, colecciones y sincronización en ambos sentidos con cuenta de prueba. Para publicar 1.0, actualizar versión y Novedades, y verificar APK firmado y audiovisual en el equipo. Conservar los nombres de los tres APK públicos y los códigos de Downloader. Véase §21 del informe móvil y `docs/notflix/NOTAS-1.0.md` en TV.

## Móvil · Trabajo de Sol desde la base de integración

La base `7b28a7440` de `movil/notflix-mobile` incluye el trabajo anterior de móvil. Usar el [informe móvil](INFORME-notflix-mobile.md) §§0–13 para inventariarlo y contrastar la autoría con Claude. La copia de trabajo de Sol parte de esa base. El commit privado `d040070c4b8409133936a7fd7e00c7aa165cdd84`, en `ios/m6-ipa`, contiene su código de la tanda posterior. Los informes y los APK locales quedan fuera del commit.

| Trabajo | Cambios | Referencia |
|---|---|---|
| M1 · Revisión | Correcciones de navegación, ciclo de vida del carrusel, filtrado y aislamiento entre perfiles, entre otros hallazgos de la revisión. | §14 |
| M2 · Idiomas | Incorporación de textos de TV y auditoría de carpetas, alias, recursos y marcadores. Las cifras históricas distinguen idiomas de variantes de recursos. | §15 |
| M3 · Ajustes | Boceto e implementación de la navegación de Ajustes. Vuelta al índice desde otras pestañas, idiomas de Play directo en lista vertical, Diseño simplificado y Fuentes de seguimiento legibles. | §§16–17 y 20 |
| M4 · Descargas | Selector dedicado de archivos por película o episodio, con el gestor existente y Solo Wi‑Fi por defecto. Mejor contraste, estados Preparando/En espera de Wi‑Fi, datos móviles por descarga y subtítulos en paralelo. | §§19 y 20.4 |
| M5 · Sincronización | Cliente móvil para la copia `notflix_tv`, con alta inicial, cambio de perfil, regreso a la app y consulta periódica. Mezcla cambios de campos compatibles y preserva los desconocidos. | §18 |
| M8 · Marca y ajustes | Identidad original de la TV, pie de Ajustes con DaoeZ, fondo rojo y vuelta desde «¿Quién está viendo?» sin reconstruir Inicio. Kids con distintivo, límite de edad y PIN parental. | §§20.2 y 20.6 |
| M8 · Catálogo | Carrusel con título limpio y arte válido, géneros agrupados, «Para ti», tamaños de póster, portadas localizadas, estrellas a un decimal en Inicio y Explorar y opción de ocultarlas. Se omiten notas sin dato válido. | §§20–20.4 |
| M8 · Servicios, fuentes y tráileres | Ajustes de acceso y avatares, Simkl por PIN con el ID público, avisos de Valorar según el proveedor compatible, prioridad de complementos que reconoce alias y tráileres que rellenan el marco y reutilizan la resolución. | §§20–20.5 |
| M8 · Fluidez | Selección estable de carátulas, reutilización de consultas, precarga acotada en caché de disco y menos trabajo al ordenar y actualizar filas. | §20.7 |
| M6 · iOS | IPA sin firma generada y verificada. Compilación del simulador instalada y abierta en un iPhone 18 Pro simulado. La prueba conserva captura privada. El calendario ordena las fechas con Kotlin multiplataforma. | §21 |

**Visto en pantalla.** El informe registra evidencia histórica del emulador en §§6 y 9–10, así como las capturas del promotor que motivaron M8. La comparación del recurso de marca se registró en §20.2. En §21 se documenta la pantalla inicial vista en iPhone 18 Pro simulado. El intento de iOS queda marcado como cancelado por la caché posterior, con instalación, arranque y captura aprobados.

**Solo pruebas.** APK Android de revisión compilado. Las tandas posteriores de Kids/PIN y fluidez registran 29 y 43 pruebas aprobadas respectivamente. Algunas tandas ampliadas repiten dos fallos heredados de subtítulos en descargas. En M7 el promotor comunicó que compila. Contrastarlo con su aportación antes de anunciar reproducción verificada.

**Sin probar.** Recorridos finales en teléfono, transferencia con un debrid real, vinculación Simkl completa, métricas de fluidez, sincronización TV↔móvil con cuenta de prueba, instalación de IPA en iPhone físico. La validación de iOS en GitHub se documenta conforme se complete en §21.
