# Notflix Mobile — informe de las fases 0, 1 y 2

Rama: `movil/notflix-mobile` (sale de `notflix/nf-003-m0`, commit `7fa1b75`).
Base: NuvioMobile **`0.6.13-beta`**, commit `6b7f15e40a53414fe3538dda28e7ea44cc3cfef4`, añadida con
`git subtree add --prefix=mobile … --squash` (commits `89ae6f3` y `f94f701`).
Fechas de trabajo: 15 de noviembre de 2026.

> **Fase 2:** está en el apartado 9, al final. Los apartados 0 a 8 describen las fases 0 y 1 tal como quedaron; donde la fase 2 los cambia, manda el apartado 9.

## 0. Lo que conviene saber antes de leer

1. **No hay etiqueta estable de NuvioMobile.** Todas las publicadas son `-beta` (y una `v0.2.0-alpha`). He usado la última, `0.6.13-beta`.
2. **Reproducir no se ha podido probar.** Sin cuenta de Nuvio no hay complementos de fuentes, y la ficha dice «Playback unavailable». El reproductor de NuvioMobile no lo he visto funcionar.
3. **El inicio de sesión no se ha probado.** NuvioMobile exige que exista `mobile/local.properties` y no trae plantilla. He creado `mobile/local.example.properties` (sin valores) y un `local.properties` local, ignorado por git, copia de la plantilla vacía. Con los valores vacíos la app compila y funciona sin cuenta; la sesión y la sincronización necesitan los valores reales (ver preguntas).
4. **La fase 1 es una capa de aspecto, no pantallas nuevas.** Inicio, ficha y buscador son las pantallas de NuvioMobile con el tema Notflix; lo propio de Notflix es el tema, la barra de tres pestañas, la marca y el interruptor. El banner grande ya lo trae NuvioMobile. Lo que falta para parecerse a la referencia está en el apartado 7.
5. **El emulador del promotor se quedó sin espacio.** `Medium_Phone_API_36.1` está al 91 % con sus propios datos. La fase 0 (NuvioMobile sin cambios) y buena parte de la fase 1 se probaron en él; el resto, en una copia limpia con el mismo perfil de hardware e imagen de sistema, `Notflix_Test` (creada en `~/.android/avd`, se puede borrar). No he tocado el emulador original.
6. **iOS no se ha compilado** (no hay Mac). El único archivo de iOS añadido está sin verificar.

## 1. Netflix en el móvil: investigación

Consultado el 15 de noviembre de 2026. **No incluyo capturas de Netflix**: no he abierto la app (no hay cuenta ni sesión) y no he copiado imágenes de terceros; las fuentes enlazadas llevan sus propias capturas. Lo que no he podido confirmar con una fuente va marcado **[NV]**.

| Pantalla | Qué hace Netflix | Fuente | Adaptación a Notflix |
|---|---|---|---|
| Barra inferior | Desde el 30-04-2026: **Home · Clips · Search · My Netflix**, de izquierda a derecha; Clips no está en todos los países. Antes de 2026, en Android la lupa estaba arriba a la derecha y «My Netflix» abajo a la derecha | [F1] [F2] [F3] | **Inicio · Buscar · Mi Notflix**. Sin Clips: no hay de dónde sacar ese contenido. Hecho en la fase 1 |
| Inicio, cabecera | Atajos y filtros deslizables arriba (Shows, Movies, Games, Podcasts, «New & Hot», categorías) y campana de avisos | [F1] | Marca NOTFLIX arriba a la izquierda (hecho). Fichas Series · Películas · Categorías: pendiente |
| Inicio, banner | Un título destacado grande con botones de reproducir y Mi lista **[NV]** (conocimiento general; la ayuda oficial no lo describe) | — | El banner de NuvioMobile ya ocupa media pantalla, con logotipo, datos y un botón «View Details». Falta cambiarlo por Reproducir + Mi lista |
| Filas | Carruseles horizontales de pósteres; fila «Mobile Games»; «New & Hot» con «Coming Soon», «Everyone's Watching» y Top 10 | [F1] | Filas de catálogos de los complementos (ya están). «Seguir viendo», «Mi lista», «Porque viste…»: ver inventario |
| Ficha | Al tocar un título, la tarjeta crece hasta ocupar la pantalla (iPhone, 2023). Disposición exacta de botones y pestañas **[NV]** | [F6] | Ficha de NuvioMobile con tema Notflix: imagen, logotipo, géneros, botón de reproducir a todo el ancho, datos, sinopsis, reparto |
| Episodios | Lista por temporada **[NV]** | — | La trae NuvioMobile; sin revisar en esta fase |
| Buscador | Pestaña propia en la barra desde 2026 (antes, lupa arriba) | [F1] [F2] | Pestaña Buscar; campo arriba, «Discover» con filtros y rejilla de resultados (de NuvioMobile) |
| Mi Netflix | Descargas, títulos con «me gusta», Mi lista, recordatorios, tráileres vistos, lo que estás viendo y lo visto hace poco; arriba, menú con «App Settings». Lanzado en julio de 2023, sustituyó a la pestaña Descargas | [F4] [F3] | **Mi Notflix** = la biblioteca de NuvioMobile (guardados, descargas) con un botón de ajustes arriba a la derecha. Hecho en la fase 1, en su forma mínima |
| Perfiles | «¿Quién está viendo?»; bloqueo de perfil con PIN de 4 dígitos | [F7] | NuvioMobile ya tiene selector y PIN sincronizado con la cuenta |
| KIDS | Perfil infantil limitado a 12 años o menos; el nivel se puede bajar más; cambiarlo pide la contraseña de la cuenta. Las fuentes no coinciden en si se configura desde la app o solo desde la web | [F7] | Pendiente (fase siguiente). En Notflix el límite es por perfil y por aparato, como en la tele |
| Descargas | Títulos seleccionados; «Smart Downloads» borra el episodio visto y baja el siguiente; «Downloads for You» baja recomendaciones solo con wifi, con tope de 1, 3 o 5 GB; se ajusta en My Netflix → App Settings | [F5] | NuvioMobile ya trae descargas; sin revisar en esta fase |
| Reproductor | Toque: muestra controles. Barra de progreso arrastrable. Bajo la barra: Velocidad, Bloquear, Episodios, Audio y subtítulos, Siguiente episodio. Brillo con un deslizador a la izquierda. Bloqueo de pantalla (Android, abril de 2020). Velocidades 0,5× · 0,75× · 1,25× · 1,5× (Android desde julio de 2020), que no se conservan al cambiar de título | [F8] [F9] [F10] | Sin tocar en esta fase. NuvioMobile ya tiene gestos, brillo, velocidad, episodios y audio/subtítulos (por nombres de archivo) |
| Gestos | Doble toque a izquierda o derecha: ±10 s (iOS 2018; un artículo lo describe también en Android) | [F11] | Sin tocar en esta fase |
| PiP | Android 8 o posterior, solo en algunos aparatos | [F3] | NuvioMobile lo declara en su manifiesto |
| Al girar | Navegación solo en vertical en el teléfono; el vídeo a pantalla completa pasa a horizontal; el iPad sí gira. **Solo testimonios de usuarios**, sin fuente oficial | [F12] | Notflix Mobile hoy gira libremente (comportamiento de NuvioMobile). En horizontal la barra pasa a carril lateral. Decisión pendiente |

Identidad propia: la marca es el texto «NOTFLIX» en Bebas Neue y rojo `#E50914`, igual que en la tele. No se usa ningún logotipo, nombre ni recurso de Netflix.

Fuentes:

- [F1] Ayuda de Netflix, «Updated layout, navigation, Clips feed, and more for the Netflix mobile app»: https://help.netflix.com/en/node/575087423404644
- [F2] Prensa sobre el rediseño del 30-04-2026: https://www.iphoneincanada.ca/2026/04/30/netflix-app-redesign-brings-my-netflix-tab/ · https://www.androidcentral.com/streaming-tv/netflix/even-netflix-is-getting-in-on-vertical-videos-mobile-app-redesign-gets-discussed · https://winfuture.de/news,158152.html (resultados de búsqueda, no leídos enteros)
- [F3] Ayuda de Netflix, «How to use Netflix on your Android phone or tablet»: https://help.netflix.com/en/node/23939
- [F4] Netflix, «Introducing My Netflix» (julio de 2023): https://about.netflix.com/news/introducing-my-netflix-a-one-stop-shop-for-series-and-movies-you-want-to · https://www.androidauthority.com/netflix-app-new-tab-3348085/
- [F5] Ayuda de Netflix, «How to use Downloads for You»: https://help.netflix.com/en/node/119204
- [F6] TechCrunch, actualización de la app de iPhone (enero de 2023): https://techcrunch.com/2023/01/17/netflix-iphone-app-update-2023/amp/
- [F7] Netflix, guía de controles parentales: https://www.netflix.com/tudum/articles/guide-to-netflix-parental-controls · https://help.netflix.com/en/node/264/us · https://www.commonsensemedia.org/blog/how-to-set-parental-controls-on-netflix
- [F8] Netflix, pruebas de controles del reproductor (28-10-2019, actualizado el 31-07-2020 y el 12-10-2020): https://about.netflix.com/en/news/player-control-tests
- [F9] Bloqueo de pantalla en Android (abril de 2020): https://www.androidpolice.com/2020/04/20/netflixs-new-screen-lock-feature-protects-your-binge-watching-sessions-from-accidental-taps/ · https://www.androidcentral.com/netflix-adds-screen-lock-feature-its-android-app
- [F10] Brillo en el reproductor: https://www.guidingtech.com/fix-netflix-app-overriding-brightness/
- [F11] Doble toque de 10 s: https://www.macrumors.com/2018/05/31/netflix-ios-volume-double-tap/ · https://www.gsmarena.com/netflix_update_brings_redesigned_controls_on_android-news-31384.php
- [F12] Giro, hilo de la comunidad de Apple: https://discussions.apple.com/thread/7814563

No encontrado: una descripción oficial de la ficha del título y de la lista de episodios; el comportamiento al girar en Android; una nota oficial de Netflix sobre el rediseño de 2026 (la dirección probada devolvió 404).

## 2. Fase 0: resultado

| Paso | Resultado |
|---|---|
| Compilar NuvioMobile sin cambios (`:androidApp:assembleFullDebug`) | **Correcto**, tras crear `local.properties` (el primer intento falló solo porque el archivo no existía). APK universal de 157 MB |
| Instalar en `Medium_Phone_API_36.1` | **Correcto**, pero el APK universal no cabía: instalé una copia reducida a x86_64, realineada y refirmada con la clave de depuración del SDK. El build no se tocó |
| Abrir y usar | Pantalla de sesión, «Continue Without Account», crear perfil, añadir el complemento público de catálogo Cinemeta, Inicio con banner y filas. Sin bloqueos |
| Puntos de capa | Tema: `App.kt` (un único `NuvioTheme`). Barra: `MainTabsDestination.kt`. Inicio: `features/home/HomeScreen.kt`. Marca: `features/settings/AppBrandWordmark.kt`. Ajustes: `features/settings/AppearanceSettingsPage.kt`. Ficha (`features/details/MetaDetailsScreen.kt`), buscador (`features/search/SearchScreen.kt`) y reproductor (`features/player/PlayerScreen.kt`) no han hecho falta: toman el tema |
| Archivos de Nuvio que hay que tocar | **8** (máximo aceptable: 25) |
| ¿Cabe limpia la capa? | **Sí.** El tema de Nuvio se lee por valores de composición, así que una rama en la raíz cambia colores y tipografía de toda la app |

Aviso sobre el tamaño de las pantallas: `HomeScreen.kt` (2.070 líneas) y `MetaDetailsScreen.kt` (2.610) mezclan estado y dibujo en una sola función. Cambiarles la **disposición** (no solo el aspecto) costará más que en la tele, o más archivos tocados.

## 3. Inventario de paridad

Leyenda de «NuvioMobile»: **Sí** = visto funcionando en el emulador; **Sí\*** = existe por nombre de archivo o búsqueda en el código, sin abrirlo ni probarlo; **No** = no encontrado.
Columna «Encargo»: **—** nada que hacer; **Aspecto** = darle forma Notflix; **Portar** = traer de la tele; **Revisar** = comprobar que se llama y funciona igual que en la tele; **No aplica** = no tiene sentido en el móvil.

### Notflix propio

| Función de Notflix TV | NuvioMobile | Encargo |
|---|---|---|
| Apariencia Notflix/Nuvio | No | **Hecho** en la fase 1 (por aparato; en la tele es por perfil y aparato) |
| Colores, tipografía, marca | No | **Hecho** en la fase 1 |
| KIDS: límite de edad por perfil, TP por defecto si el dato es ilegible | No (1 archivo menciona edad: clasificaciones de TMDB) | **Portar**: `AgeRatingScale.kt`, `AgeFilter.kt`, `AgePinRule.kt`, `ProfileAgeLimitStore`, `ActiveProfileAgeGate` |
| Inicio KIDS | No | **Portar** `NotflixKidsHomePreset` |
| Títulos ocultos por perfil, con deshacer | No | **Portar** `HiddenTitlesStore` |
| Claves propias (TMDB, IntroDB, Trakt) cifradas en el aparato | Tiene ajustes de TMDB y Trakt (Sí\*) | **Revisar** y unificar; sin QR, se escriben en el móvil |
| «Porque viste…» | No | **Portar** (`NotflixPersonalRows`) |
| «Mi lista» como fila de Inicio | No como fila; la biblioteca existe | **Portar** |
| «En emisión esta semana» y Calendario | Sí\* (3 archivos mencionan calendario) | **Revisar** |
| Colección Inicio Notflix | Colecciones: Sí\* | **Portar** el preset |
| Bloque de Wikipedia en la ficha | No | **Portar** (opcional) |
| Intro de arranque y sonidos de interfaz | No | **No aplica** de momento |
| Tarjeta que crece y tráiler al detener el foco | No | **No aplica**: sustituir por hoja de pulsación larga |
| Novedades de la versión | Actualizador: Sí\* | **Revisar**: apuntarlo al repositorio de Notflix |
| Sincronización propia de Notflix | No | Fase aparte; enganche anotado en `NotflixAppearanceRepository.onNotflixSyncRequested` |

### Reproducción

| Función de Notflix TV | NuvioMobile | Encargo |
|---|---|---|
| Reproductor por defecto: interno, externo, preguntar | Sí\* | Revisar |
| Motor interno (ExoPlayer / mpv) y cambio automático ante fallo | Sí\* | Revisar |
| Velocidad | Sí\* (10 archivos) | Revisar nombres y valores |
| Audio y subtítulos en el reproductor | Sí\* (`AudioTrackModal`, subtítulos de complementos) | Aspecto |
| Idioma preferido de audio y de subtítulos, secundario, forzados | Sí\* | Revisar |
| Estilo de subtítulos (tamaño, color, borde, desplazamiento, libass) | Sí\* | Revisar |
| Orden de los botones del reproductor | No | Portar (`NotflixPlayerButtonsSetting`) |
| Saltar intro (IntroDB, AniSkip) | Sí\* (11 archivos) | Revisar |
| Siguiente episodio, umbral, cuenta atrás | Sí\* (`PlayerNextEpisodeAutoPlay`) | Revisar |
| «¿Sigues viendo?» | No | **Portar** |
| Recomendaciones al terminar | No encontrado | Portar |
| Guía parental en pantalla | Sí\* (`ParentalGuideOverlay`) | — |
| Reloj en pantalla, pantalla de pausa, superposición de carga | Parcial (Sí\*) | Revisar |
| Capítulos | Sí\* | — |
| Retraso de audio por salida | Sí\* | — |
| Frecuencia de refresco automática, DV7, túnel, passthrough óptico, downmix | — | **No aplica** (propio de tele) |
| Búfer y red (tamaños, caché, conexiones en paralelo) | Sí\* (`PlaybackBufferSettings`) | Revisar |
| P2P: consentimiento, perfil, caché | Sí\* (`features/p2p`) | Revisar; bloquear con datos móviles |

### Fuentes y reproducción automática

| Función de Notflix TV | NuvioMobile | Encargo |
|---|---|---|
| Reproducción automática de fuente (modos) | Sí\* (`StreamAutoPlaySelector`, `StreamAutoPlayPolicy`) | Revisar |
| **Lista de prioridad de fuentes** definida por el usuario | **No** (ninguna coincidencia) | **Portar** las reglas de `StreamAutoPlaySelector` de la tele |
| Solo en caché; idiomas de audio de la prioridad | No | **Portar** |
| Filtro por expresión regular, complementos y plugins permitidos, tiempo de espera | Sí\* | Revisar |
| Enlace recordado y su caché | Sí\* (`StreamLinkCacheRepository`) | Revisar |
| Grupo de maratón (binge group) | Sí\* | — |
| Precarga del siguiente episodio | No encontrado | Revisar |
| Distintivos de fuente (tamaño, calidad, logotipo) | Sí\* (`StreamBadge*`) | — |

### Inicio, ficha, biblioteca

| Función de Notflix TV | NuvioMobile | Encargo |
|---|---|---|
| Banner de Inicio | **Sí** | Aspecto: botones Reproducir y Mi lista |
| Filas de catálogos, «ver todo» | **Sí** | Aspecto |
| «Seguir viendo» con estilo, orden y ventana | Sí\* | Revisar nombres |
| Orden de catálogos y de complementos | Sí\* (11 archivos con reordenación) | Revisar |
| Etiquetas de póster, nombre de complemento, tipo de catálogo | Sí\* | Revisar |
| Ocultar no estrenados | No encontrado | Revisar |
| Valoraciones (IMDb, MDBList) | **Sí** (IMDb en el banner) | — |
| Idioma de títulos y sinopsis (TMDB) | Sí\* | Revisar |
| Ficha: reparto, similares, tráileres, episodios | **Sí** (reparto visto); resto Sí\* | Aspecto |
| Difuminar episodios no vistos, valoración por episodio | Sí\* | — |
| Episodio aleatorio | Sí\* (`features/shuffle`) | — |
| Marcar visto, temporada vista | Sí\* (`features/watched`) | — |
| Biblioteca / Mi lista, listas | **Sí** (vacía en la prueba) | Aspecto: Mi Notflix completo |
| Pósteres personalizados | Sí\* | — |
| Buscador, recientes, Discover | **Sí** | Aspecto |
| Búsqueda por voz | No encontrado | Opcional |

### Perfiles, cuenta, sistema

| Función de Notflix TV | NuvioMobile | Encargo |
|---|---|---|
| Perfiles, avatares, PIN | **Sí** (crear perfil visto); PIN Sí\* | — |
| Cuenta de Nuvio y sincronización | Sí\* (sin probar: falta configuración) | Probar con la cuenta |
| Trakt, Simkl, MDBList | Sí\* | Revisar |
| Servidores Jellyfin/Emby | Sí\* | — |
| Complementos y plugins | **Sí** (instalar complemento visto) | — |
| Debrid | Sí\* | — |
| Ver en grupo | Sí\* (`features/party`) | — |
| Tema de color, AMOLED, icono, idioma | **Sí** | En apariencia Notflix el selector de tema no tiene efecto |
| Canales de Android TV, modo ambiente, foco, navegación con mando | — | **No aplica** |

### Propias del móvil

| Función | NuvioMobile | Netflix móvil | Encargo |
|---|---|---|---|
| Gestos del reproductor, brillo, bloqueo | Sí\* | Sí [F8][F9][F10] | Aspecto y revisar |
| PiP | Sí\* | Sí [F3] | Revisar |
| Reproducción en segundo plano con notificación | Sí\* | — | Revisar |
| Descargas | Sí\* (botón visible en la biblioteca) | Sí [F5] | Aspecto; solo wifi por defecto |
| Avisos de episodios nuevos | Sí\* | Campana [F1] | Revisar |
| Plegables y tabletas | Sí\* | — | Diseño de tableta |
| Rotación | Libre | Vertical en el teléfono [F12] | Decidir |
| Uso de datos móviles | No encontrado | Sí | Portar del informe de investigación (5.11) |

## 4. Qué se ha hecho en la fase 1

- **Identidad:** `applicationId` `com.notflix.mobile` (depuración: `com.notflix.mobile.debug`), nombre «Notflix» («Notflix Debug» en depuración) e icono provisional propio (marca de reproducción roja sobre fondo Notflix).
- **Interruptor de apariencia** Notflix/Nuvio en Ajustes → Appearance, con Notflix por defecto. La elección se guarda en el aparato. Con Nuvio se llama al tema de Nuvio sin tocarlo y no se compone ningún elemento Notflix.
- **Tema Notflix:** Accent `#E50914`, Background `#0B0B0D`, Surface `#18181D`, Inter para el texto y Bebas Neue para la marca y los titulares grandes.
- **Barra:** Inicio · Buscar · Mi Notflix (en el emulador, en inglés: Home · Search · My Notflix). En vertical, barra inferior; con el teléfono en horizontal, carril lateral. «Mi Notflix» abre la biblioteca y un botón arriba a la derecha lleva a Ajustes.
- **Marca:** el texto NOTFLIX sustituye al logotipo de Nuvio en la pantalla de sesión, en perfiles y sobre el banner de Inicio.
- **Inicio, ficha y buscador:** las pantallas de NuvioMobile con el tema Notflix.

Todo lo propio está en `mobile/composeApp/src/*/kotlin/com/notflix/mobile/` (más recursos nuevos). No se ha hecho KIDS, ocultos, claves ni sincronización propia.

### Archivos de Nuvio tocados: 8 (+52 / −17 líneas)

| Archivo (bajo `mobile/`) | Cambio |
|---|---|
| `composeApp/src/commonMain/kotlin/com/nuvio/app/App.kt` | Rama de tema en la raíz |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt` | Rama de la barra |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeScreen.kt` | Marca sobre el banner (2 líneas) |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/AppearanceSettingsPage.kt` | Fila del interruptor (2 líneas) |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/AppBrandWordmark.kt` | Marca Notflix en lugar del logotipo |
| `composeApp/src/androidMain/kotlin/com/nuvio/app/MainActivity.kt` | Inicializar el almacén de apariencia (1 línea) |
| `androidApp/build.gradle.kts` | `applicationId` (4 líneas) |
| `androidApp/src/main/AndroidManifest.xml` | Nombre e icono por defecto |

Archivos nuevos: 15 (código, pruebas, textos, recursos de Android y la plantilla de configuración), más este informe y las capturas.

### Copiado de la tele

| Origen (raíz del repo) | Destino (bajo `mobile/`) | Cómo |
|---|---|---|
| `app/src/main/res/font/notflix_bebas_neue_regular.ttf` | `composeApp/src/commonMain/composeResources/font/notflix_bebas_neue_regular.ttf` | Copia exacta |
| `app/src/main/res/font/inter_variable.ttf` | `composeApp/src/commonMain/composeResources/font/notflix_inter_variable.ttf` | Copia exacta, renombrada |
| `app/src/main/java/com/nuvio/tv/ui/appearance/NotflixVisualSpec.kt` | `…/com/notflix/mobile/appearance/NotflixTheme.kt` | Solo los valores de color, transcritos; no es copia de archivo |

Ningún Kotlin de la tele se ha copiado todavía: `AgeRatingScale.kt`, `AgeFilter.kt`, `AgePinRule.kt` y las reglas de `StreamAutoPlaySelector` pertenecen a KIDS y a la prioridad de fuentes, que no entran en esta fase.

## 5. Compilación y pruebas

| Comprobación | Resultado |
|---|---|
| `mobile/`: `:androidApp:assembleFullDebug` | **Correcto** |
| Raíz (tele): `:app:compileFullDebugKotlin` | **Correcto**; Gradle marcó las 18 tareas como al día, es decir, las fuentes de la tele son idénticas a las de la compilación anterior. El empaquetado del APK de tele sigue necesitando `nuviotv.jks`, igual que antes |
| Proyectos Gradle de la raíz | `:app`, `:baselineprofile`, `:ffmpeg-decoder-downmix`: `mobile/` no forma parte del build de la tele |
| `git diff notflix/nf-003-m0 --name-only` | Solo rutas bajo `mobile/` |
| `mobile/`: `:composeApp:testAndroidHostTest` | 2.097 pruebas, **5 fallos** |
| Las 5 que fallan, sobre NuvioMobile sin cambios (commit `f94f701`) | **Fallan las mismas 5** (30 ejecutadas, 5 fallos) |
| Pruebas nuevas (`NotflixAppearancePolicyTest`) | 10, todas pasan |
| iOS, variante `playstore`, `release` | **No compilados** |

Las 5 que fallan, ajenas a la capa: `AndroidDownloadLifecycleTest` (1), `DownloadSubtitlesTest` (2), `SubtitleFontImportTest` (1), `WatchProgressIdentityTest` (1).

Las 10 pruebas nuevas cubren: Notflix por defecto, ida y vuelta del valor guardado, valores ilegibles, que solo Notflix activa la capa, que el repositorio cambia y conserva la elección, la correspondencia entre las tres pestañas y las cuatro de Nuvio, y barra o carril según la ventana. No hay pruebas de interfaz de la capa.

## 6. En el emulador

Sin cuenta, perfil de prueba, complemento Cinemeta. Android 16, 1080 × 2400.

| Comprobación | Resultado |
|---|---|
| NuvioMobile sin cambios (referencia) | Abre; Inicio con banner y barra flotante de 4 pestañas |
| Notflix Mobile se instala con su paquete y abre | Correcto |
| Pantalla de sesión y de perfiles con la marca NOTFLIX | Correcto |
| Inicio en vertical: marca, banner, filas, barra de 3 pestañas | Correcto |
| Inicio en horizontal: carril lateral | Correcto |
| Ficha en vertical y horizontal | Correcto. El botón dice «Playback unavailable» (sin fuentes) |
| Buscador: escribir «matrix», resultados | Correcto |
| Girar el buscador conserva texto y resultados | **Falló** la primera vez (se reconstruía la pantalla); corregido y repetido: correcto en los dos sentidos |
| Mi Notflix y acceso a Ajustes | Correcto |
| Cambiar a Nuvio desde Ajustes | Funciona. **Falló** la primera vez (saltaba a Inicio); corregido: se queda en Ajustes, pero vuelve a la lista principal en lugar de quedarse en la página Appearance |
| Apariencia Nuvio sin elementos Notflix | En Ajustes, Inicio, Buscar y ficha: ninguna aparición de «NOTFLIX» ni «My Notflix»; barra de 4 pestañas (Home, Search, Library, Profile). Inicio igual a la referencia |
| Volver a Notflix y reiniciar la app | Sigue en Notflix. Que **Nuvio** se conserve tras reiniciar no lo he comprobado en el emulador (sí en prueba unitaria del repositorio) |
| **Reproducir** | **No probado** (sin fuentes) |
| Inicio de sesión, sincronización, PIN | **No probado** |
| Bloqueos | Ninguno en los registros de las sesiones |

Capturas, en `mobile/capturas/` (reducidas al 50 %):

| Archivo | Qué muestra |
|---|---|
| `f0-02-nuvio-home.jpg` | NuvioMobile sin cambios, Inicio |
| `n1-01-signin.jpg`, `n1-02-profiles.jpg` | Sesión y perfiles con la marca Notflix |
| `n1-04-home.jpg`, `n1-07-home-land.jpg` | Inicio Notflix, vertical y horizontal |
| `n1-05-detail.jpg`, `n1-06-detail-land.jpg` | Ficha, vertical y horizontal |
| `n1-08-search.jpg`, `n1-09-search-land.jpg` | Buscador, vertical y horizontal |
| `n1-03-mynotflix.jpg`, `n1-10-settings.jpg` | Mi Notflix y Ajustes |
| `n1-11-appearance-notflix.jpg`, `n2-01-appearance-nuvio.jpg` | El interruptor, y Ajustes tras cambiar a Nuvio |
| `n2-02-home-nuvio.jpg`, `n2-03-search-nuvio.jpg`, `n2-04-detail-nuvio.jpg` | Apariencia Nuvio |

## 7. Qué falta

- Probar reproducción, sesión y sincronización con la cuenta del promotor.
- Banner con Reproducir y Mi lista; fichas de categoría en Inicio; filas «Seguir viendo», «Mi lista» y «Porque viste…» con los nombres de la tele.
- Textos: la app sigue con los textos de Nuvio («View Details», «Library», «Who's watching?»); falta alinearlos con los de Notflix TV y revisar el español.
- Mi Notflix completo (hoy es la biblioteca más un botón de ajustes).
- Bebas Neue solo está en la marca y en dos estilos de titular; los títulos de fila usan Inter.
- En apariencia Notflix, ocultar o desactivar el selector de tema de color de Nuvio, que no tiene efecto. Los iconos alternativos del lanzador siguen siendo los de Nuvio.
- Apariencia por perfil (hoy es por aparato), como en la tele.
- Quedarse en la misma página de Ajustes al cambiar de apariencia.
- Todo el inventario del apartado 3: KIDS y ocultos primero, luego prioridad de fuentes y «¿Sigues viendo?».
- Reproductor con aspecto Notflix; diseño de tableta; decisión sobre el giro.
- `baselineprofile` sigue apuntando al paquete antiguo (`com.nuviodebug.com`); solo afecta a generar perfiles de arranque.
- Actualizador, enlaces `nuvio://` y dominio `nuvio.tv` del manifiesto: siguen siendo los de Nuvio.
- iOS.

## 8. Preguntas para el promotor

1. ¿Puedes poner en `mobile/local.properties` los valores de `NUVIO_SUPABASE_URL` y `NUVIO_SUPABASE_ANON_KEY` (los mismos de la tele)? Sin ellos no puedo probar sesión, sincronización ni reproducción.
2. Al no haber etiqueta estable de NuvioMobile, ¿seguimos sus `-beta` (sale una cada pocos días) o fijamos esta y actualizamos a mano?
3. ¿«Mi Notflix» como está (biblioteca + ajustes detrás de un botón) o una pantalla propia con Descargas, Mi lista, Seguir viendo y Vistos?
4. ¿Navegación libre al girar, como ahora, o vertical bloqueado en el teléfono?
5. ¿La apariencia debe ser por perfil, como en la tele, o basta por aparato?
6. ¿Quieres que las fases siguientes cambien la disposición de Inicio y de la ficha (más archivos de Nuvio tocados, fusiones más caras) o que se queden en aspecto sobre las pantallas de Nuvio?
7. ¿Se mantienen en Notflix Mobile los enlaces `nuvio://` y el actualizador de Nuvio, o se apuntan a lo propio?
8. El emulador `Medium_Phone_API_36.1` está casi lleno. ¿Sigo con la copia `Notflix_Test` o prefieres liberar espacio en el tuyo?

## 9. Fase 2 (15 de noviembre de 2026)

### 9.0 Lo que conviene saber antes de leer

1. **La cuenta y la reproducción (parte A) siguen sin probar.** No tengo cuenta de prueba de Nuvio y no he creado ninguna. No he iniciado sesión, no he visto llegar complementos, biblioteca, progreso ni perfiles de una cuenta, y no he reproducido nada. Lo único visto está en 9.2.
2. **Inicio y la ficha ya tienen pantalla propia de Notflix**, hechas tras el visto bueno a los bocetos. Con la apariencia Nuvio siguen saliendo las de NuvioMobile.
3. **El botón «Reproducir» de la cabecera de Inicio abre la ficha**, no reproduce. Arrancar desde Inicio depende de la reproducción, que no he podido probar.
4. **Diferencias con los bocetos aprobados** (lista completa en 9.4): no hay botón Descargar, ni Valorar, ni Compartir en la ficha; no hay avatar de perfil en Inicio; la ficha solo tiene la flecha de volver, sin ✕.
5. Los textos nuevos están en inglés y en español; el emulador está en inglés, así que las capturas salen en inglés. El español no lo he visto en pantalla.

### 9.1 Valores de Supabase

`NUVIO_SUPABASE_URL` y `NUVIO_SUPABASE_ANON_KEY` están en `mobile/local.properties` (ignorado por git; comprobado con `git check-ignore`). Origen: repositorio público `NuvioMedia/self-host`, archivo `scripts/import-account.sh` (constantes `DEFAULT_NUVIO_CLOUD_URL` y `DEFAULT_NUVIO_CLOUD_PUBLISHABLE_KEY`), commit `0b409ff46fc548124a543e1dee19e3f7ce1c6c18` del 12-08-2026. Los valores no están en ningún archivo del repositorio, ni en este informe, ni en los commits. En los repositorios `NuvioMobile` y `NuvioTV` no aparecen; solo ahí.

### 9.2 Cuenta y reproducción: qué se ha visto

| Comprobación | Resultado |
|---|---|
| Con los valores puestos, la app arranca y la pantalla de inicio de sesión ofrece correo y contraseña, registro, enlace y «Continue Without Account» | Visto (`f2-09-login.jpg`) |
| Ajustes → Account sin cuenta | Dice «Anonymous» y ofrece «Sign Out» |
| Cerrar la sesión de invitado | Vuelve a la pantalla de inicio de sesión. Al entrar otra vez como invitado no queda el perfil «Prueba» ni el complemento instalado («No addons installed yet») |
| Iniciar sesión con una cuenta | **No probado** (sin cuenta de prueba) |
| Llegada de complementos, biblioteca, «Seguir viendo» y perfiles de la cuenta | **No probado** |
| Elegir fuente, reproducir, pausar, salir; progreso en «Seguir viendo» | **No probado**. Con solo el catálogo público la ficha deja el botón de reproducir desactivado |
| Cerrar sesión de una cuenta y comprobar que no queda nada | **No probado**; solo lo de la sesión de invitado, arriba |
| Tráiler desde la ficha | Visto: se abre el reproductor de tráileres de NuvioMobile y reproduce |

La fila «Seguir viendo» de Inicio está programada pero **no la he visto en pantalla**: sin reproducir nada no hay progreso que mostrar.

### 9.3 Bocetos (aprobados)

En `mobile/bocetos/`: `boceto-inicio.png`, `boceto-ficha.png` y sus fuentes (`inicio.html`, `ficha.html`, `boceto.css`). Títulos inventados y sin imágenes de terceros.

![Boceto de Inicio](bocetos/boceto-inicio.png)

![Boceto de la ficha](bocetos/boceto-ficha.png)

### 9.4 Pantallas hechas

**Inicio** (`com/notflix/mobile/home/NotflixHome.kt`, reglas en `NotflixHomeRules.kt`):

- Marca y filtros fijos arriba: Series · Películas · Categorías. Con un filtro puesto aparece ✕ y desaparece el otro tipo. «Categorías» lista los géneros de los títulos cargados.
- Cabecera grande con un título destacado, sus géneros y los botones Reproducir y Mi lista. «Mi lista» guarda y quita, y el botón cambia a «En mi lista».
- Filas: «Seguir viendo» (primera), «Mi lista» y los catálogos de los complementos en el orden de Inicio de NuvioMobile.
- En horizontal: texto y botones a la izquierda, imagen a la derecha, filtros junto a la marca.

**Ficha** (`com/notflix/mobile/detail/NotflixDetail.kt`, reglas en `NotflixDetailRules.kt`):

- Imagen arriba con volver y, si hay tráiler, un ▶ que lo abre.
- Título, año, clasificación por edad, temporadas o duración, nota de IMDb.
- Botón grande blanco con el texto que decide NuvioMobile («Play», «Play S1 E1», «Resume»); pulsación larga para elegir fuente a mano cuando la reproducción automática está activa. Barra de progreso debajo si hay algo empezado.
- Sinopsis plegable, reparto, y las acciones Mi lista (pulsación larga: listas) y Visto.
- Pestañas Episodios · Similares · Tráileres; solo salen las que tienen contenido. Selector de temporada y episodios con miniatura, título, duración, progreso y sinopsis. Pulsación larga en un episodio abre las acciones de NuvioMobile.
- En horizontal: datos a la izquierda, pestañas a la derecha, cada lado con su desplazamiento.

**Diferencias con los bocetos:**

| Boceto | Hecho | Motivo |
|---|---|---|
| Avatar del perfil en Inicio | No está | Inicio no recibe la acción de cambiar de perfil; hay que engancharla en otro archivo de Nuvio |
| Reproducir en la cabecera arranca directamente | Abre la ficha | Depende de la reproducción, sin probar |
| ⓘ y ⋮ en «Seguir viendo» | Programado, no visto | No hay progreso sin reproducir |
| «Porque viste…» | No está | Función de la tele aún no portada |
| Descargar en la ficha y en cada episodio | No está | La ficha de NuvioMobile no tiene descarga; se descarga desde la lista de fuentes |
| Valorar y Compartir | No están | La ficha de NuvioMobile no las ofrece como acción |
| ✕ además de ← | Solo ← | Las dos harían lo mismo |
| Hoja «Elegir fuente» (B3) | Sin tocar | Es la pantalla de fuentes de NuvioMobile; no la he podido ver con fuentes reales |
| Pestaña Similares | Programada, no vista | El catálogo público no trae similares (vienen de TMDB o de la cuenta) |
| Reparto completo, valoraciones y comentarios al final de la ficha | No están | Se quedaron fuera de esta versión |
| Filas de colecciones de Inicio | No salen | Solo se muestran los catálogos |

### 9.5 Pendientes de la fase 1

- Al cambiar de apariencia la app **se queda en la página Appearance**, en los dos sentidos. Visto en vertical y en horizontal. Arreglo: el contenido de las pestañas es ahora un único bloque que viaja entre la barra Notflix y la de Nuvio (`rememberNotflixMovableTabs`).
- Mi Notflix en horizontal: carril lateral, biblioteca y botón de ajustes, que abre Ajustes (`f2-07-mynotflix-land.jpg`).
- La elección **Nuvio se conserva al reiniciar la app** (pendiente de la fase 1; visto ahora).

### 9.6 Archivos de Nuvio tocados: 9 de 25 (+97 / −24 líneas)

| Archivo (bajo `mobile/`) | Cambio | Líneas |
|---|---|---|
| `composeApp/src/commonMain/kotlin/com/nuvio/app/App.kt` | Rama de tema en la raíz | +9 / −3 |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/MainTabsDestination.kt` | Rama de la barra; contenido de pestañas movible (fase 2) | +24 / −6 |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/features/home/HomeScreen.kt` | Rama hacia el Inicio Notflix (fase 2; sustituye a la marca sobre el banner) | +18 / −0 |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/features/details/MetaDetailsScreen.kt` | **Nuevo en la fase 2.** Rama hacia la ficha Notflix; la cabecera flotante de Nuvio solo sale con Nuvio | +24 / −1 |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/AppearanceSettingsPage.kt` | Fila del interruptor | +2 / −0 |
| `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/AppBrandWordmark.kt` | Marca Notflix | +5 / −0 |
| `composeApp/src/androidMain/kotlin/com/nuvio/app/MainActivity.kt` | Inicializar el almacén de apariencia | +1 / −0 |
| `androidApp/build.gradle.kts` | `applicationId` | +4 / −4 |
| `androidApp/src/main/AndroidManifest.xml` | Nombre e icono | +10 / −10 |

Nada copiado de la tele en esta fase.

### 9.7 Compilación y pruebas

| Comprobación | Resultado |
|---|---|
| `./gradlew :androidApp:assembleFullDebug` (en `mobile/`) | BUILD SUCCESSFUL |
| `./gradlew :app:compileFullDebugKotlin` (raíz, tele) | BUILD SUCCESSFUL, 18 tareas al día |
| `./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full` | 2.112 pruebas, 5 fallos |
| Los 5 fallos | Los mismos de NuvioMobile sin tocar (apartado 5): `AndroidDownloadLifecycleTest` (1), `DownloadSubtitlesTest` (2), `SubtitleFontImportTest` (1), `WatchProgressIdentityTest` (1) |
| Pruebas de Notflix | 25, todas pasan: 10 del interruptor y 15 nuevas de las reglas de Inicio y de la ficha (`NotflixScreenRulesTest`) |
| `git diff notflix/nf-003-m0 --name-only` | Solo rutas bajo `mobile/` |

Las pruebas se pasaron antes del último retoque (no dibujar el título encima de un póster, una línea en `NotflixHome.kt`); después solo se recompiló. No compilados: iOS, variante `playstore`, `release`.

### 9.8 En el emulador (`Notflix_Test`, invitado, complemento público Cinemeta)

| Captura | Qué se ve |
|---|---|
| `f2-01-home.jpg` | Inicio Notflix: filtros, cabecera, «Mi lista», filas |
| `f2-02-home-movies.jpg` | Filtro «Películas» puesto (antes del retoque de la cabecera: el título sale dos veces) |
| `f2-03-home-land.jpg` | Inicio en horizontal |
| `f2-04-detail.jpg` | Ficha de una serie |
| `f2-05-detail-land.jpg` | Ficha en horizontal, temporada 2 |
| `f2-06-detail-movie.jpg` | Ficha de una película |
| `f2-07-mynotflix-land.jpg` | Mi Notflix en horizontal |
| `f2-08-appearance-land.jpg` | Página Appearance en horizontal |
| `f2-09-login.jpg` | Inicio de sesión con el servidor configurado |
| `f2-10-home-nuvio.jpg`, `f2-11-detail-nuvio.jpg` | Apariencia Nuvio: Inicio y ficha de NuvioMobile |

Visto funcionar: filtros de tipo y de categoría y quitar filtro; guardar en Mi lista desde la cabecera y aparición de la fila; abrir la ficha desde la cabecera y desde un póster; cambio de temporada (1, 2 y especiales en el menú); pestaña Tráileres; volver; giro de la ficha conservando la temporada elegida; con Nuvio, ningún elemento Notflix en Inicio ni en la ficha. Sin cierres inesperados en el registro.

No visto: «Visto» (lo pulsé, pero no comprobé el cambio de estado), pulsaciones largas, filtro «Series» solo (sí «Películas» y categoría), pestaña Similares, fila «Seguir viendo», estados de error de Inicio, tableta.

### 9.9 Emuladores

Uso `Notflix_Test`. `Medium_Phone_API_36.1` **no lo he borrado**: diste permiso, pero es irreversible y no estorba a las pruebas; lo borro cuando lo confirmes. Los emuladores quedan apagados y no estuvieron abiertos mientras corría Gradle.

### 9.10 Qué necesito

1. Una cuenta de prueba de Nuvio (correo y contraseña) para la parte A.
2. Si quieres el avatar de perfil en Inicio, supone tocar un archivo más de Nuvio (serían 10).
3. Las capturas de Netflix, cuando las tengas, para ajustar las dos pantallas.

## 10. Fase 2, continuación (15-11-2026, ordenador nuevo)

Trabajo hecho por el agente que recibió el traspaso (`TRASPASO-notflix-mobile.md`). **La cuenta y la reproducción (parte A) siguen sin probar**: hace falta que el usuario inicie sesión él mismo en el emulador. Todo lo de este apartado está visto con sesión de invitado, perfil «Prueba» y el complemento público Cinemeta.

### 10.1 Ordenador nuevo

- `mobile/local.properties` creado de nuevo (ignorado por git) con los dos valores públicos de Supabase, tomados del mismo origen que indica 9.1. Los valores no se han mostrado ni guardado en ningún otro sitio.
- Emulador `Notflix_Test` creado (Android 14, x86_64, imagen ya instalada). En este ordenador no existe `Medium_Phone_API_36.1`. Hay otro emulador del usuario (el de la tele, `emulator-5580`) que estaba abierto y **no se ha tocado**; siguió abierto mientras corrían las pruebas.

### 10.2 Última tanda del agente anterior, vista en pantalla

| Cambio | Resultado |
|---|---|
| Avatar de perfil en Inicio | Visto: abre «¿Quién está viendo?» de NuvioMobile; ← vuelve a Inicio (`f3-08-switch-profile.jpg`). Tocar el perfil ya activo no hace nada: es así en NuvioMobile |
| ✕ en la ficha | Visto: cierra la ficha y vuelve a Inicio, en vertical y horizontal. Con varias fichas apiladas **no visto** (sin Similares no se pueden apilar) |
| «Compartir» | Visto: menú de compartir de Android con «título · enlace de IMDb» (`f3-06-share.jpg`) |
| «Valorar» | Visto el aviso «Para valorar, conecta un servicio de seguimiento en Ajustes» (`f3-07-rate-watched.jpg`). La hoja de valoración, **no vista** (necesita Trakt/Simkl conectado) |
| «Visto» | Visto: la marca pasa a rojo y vuelve al pulsar otra vez |
| «Mi lista» en la ficha | Visto: cambia a «En mi lista» en rojo y aparece la fila en Inicio. Pulsación larga: abre «Elige dónde guardar este título» |
| Dirección/Creación junto al reparto | Visto («Reparto: … · Creación: …») |
| Horizontal: reproducir + ⤓ + lista en una línea | Visto (`f3-05-detail-land-es.jpg`) |
| Pulsación larga en un episodio y en un póster de Inicio | Visto: hojas de acciones de NuvioMobile |
| Chip «Series» solo | Visto: ✕ para quitar, desaparece «Películas», cabecera y filas solo de series (`f3-02-home-series.jpg`) |
| Textos en español | Vistos en Inicio y en la ficha (idioma de la app en Español; `f3-01`, `f3-04`) |
| Apariencia Nuvio | Visto: Inicio de NuvioMobile con sus cuatro pestañas, sin nada de Notflix (`f3-09-home-nuvio.jpg`) |
| «Reproducir» de la cabecera arranca la reproducción | **No visto**: sin fuentes no hay nada que reproducir (ver arreglo 1) |
| «Descargar» abre la lista de fuentes | **No visto**: sin fuentes el botón queda desactivado |
| Filas «Seguir viendo» y «Porque viste…», pestaña Similares | **No vistas**: necesitan progreso y similares de una cuenta |

### 10.3 Fallos encontrados y corregidos

1. **«Reproducir» de la cabecera no hacía nada si el título no tiene ninguna fuente.** Ahora, si NuvioMobile no puede reproducirlo (`PlaybackAvailability.canPlay`), abre la ficha. Visto.
2. **Al abrir la app en frío, Inicio aparecía desplazado**: si las filas cargaban antes que la cabecera, esta quedaba fuera de pantalla por arriba. La cabecera ocupa ahora siempre el primer hueco de la lista. Visto tras cerrar y abrir la app.
3. **Ficha en horizontal: el texto de los episodios se cortaba** bajo la barra de navegación lateral. Los dos paneles respetan ya ese margen. Visto.
4. **⤓ de cada episodio aparecía activo sin fuentes y no hacía nada.** Ahora solo sale si hay alguna fuente para la serie. Visto que desaparece; con fuentes, no visto.

Archivos: `NotflixHome.kt`, `NotflixDetail.kt` y una línea en `MetaDetailsScreen.kt` (ya contado). **Archivos de Nuvio tocados: 11**, los mismos del traspaso.

### 10.4 Comparación con los bocetos

Inicio (A1, A2, A3) y ficha (B1, B4) coinciden en disposición. Diferencias que quedan: el avatar es redondo (así son los de NuvioMobile; en el boceto es cuadrado); los títulos de fila son los de los complementos («Popular - Series»); no hay etiqueta «HD» ni duración por episodio cuando el complemento no la da; el botón grande lleva el texto de NuvioMobile («Reproducir T1 E1»). B2 (Similares) y B3 (elegir fuente) no se han podido ver.

### 10.5 Compilación y pruebas

| Comprobación | Resultado |
|---|---|
| `./gradlew :androidApp:assembleFullDebug` | BUILD SUCCESSFUL |
| `./gradlew :composeApp:testAndroidHostTest -Pnuvio.android.distribution=full` | 2.129 pruebas, 8 fallos, todos en pruebas de NuvioMobile: `AndroidDownloadLifecycleTest` (4), `DownloadSubtitlesTest` (2), `SubtitleFontImportTest` (1), `WatchProgressIdentityTest` (1). Mismo resultado antes y después de los arreglos |
| Pruebas de Notflix | 29, todas pasan |

En este ordenador `AndroidDownloadLifecycleTest` falla en 4 casos en vez de 1 (dos pruebas, cada una en dos configuraciones). Es código de descargas de NuvioMobile que la capa Notflix no toca; ya fallaba antes de los cambios de este apartado.

No verificado: iOS, variante `playstore`, `release`, tableta.

### 10.6 Pendiente (necesita al usuario)

1. Iniciar sesión en el emulador (la contraseña la escribe el usuario) y comprobar: llegada de complementos, biblioteca, «Seguir viendo» y perfiles; reproducción completa y progreso; «Porque viste…», Similares, Descargar, hoja de valoración, ✕ con fichas apiladas; cerrar sesión.
2. Decidir el funcionamiento definitivo de Descargar (idea: servicio debrid).

### 10.7 Con la cuenta del usuario (15/16-11-2026)

El usuario inició sesión él mismo en el emulador. Solo se ha mirado; no se han tocado ajustes, perfiles, complementos ni biblioteca.

| Comprobación | Resultado |
|---|---|
| Llegada de datos de la cuenta | Visto: catálogos de los complementos de la cuenta en Inicio, perfil «Prueba1», biblioteca (vacía) (`f3-10`, `f3-11`) |
| Fila «Seguir viendo» | Vista: «La Odisea», que el usuario había empezado a reproducir él mismo, con barra de progreso, minutos restantes, ⓘ (abre la ficha) y ⋮. La ficha muestra «Resume» |
| Ficha con cuenta | Vista: edad, duración, «Descargar» activo (`f3-12`) |
| «Descargar» | Visto: abre la lista de fuentes de NuvioMobile (`f3-13`). No se ha descargado nada |
| Tocar la tarjeta de «Seguir viendo» | Visto: abre la lista de fuentes con «Resume from 0:21» (la cuenta no tiene reproducción automática) |
| Reproducir, pausar y salir | **No hecho por el agente**: todas las fuentes ofrecidas eran torrents de una película en cartelera y el agente no las lanza. Lo único que consta es lo anterior: tras reproducir el usuario, el progreso apareció en «Seguir viendo» |
| «Porque viste…» y pestaña Similares | **No vistas**: «La Odisea» no trae similares (probablemente porque la compilación no lleva `TMDB_API_KEY`; sin confirmar) |
| Hoja de valoración, ✕ con fichas apiladas | **No vistas** (sin servicio de seguimiento; sin Similares) |
| Cerrar sesión de la cuenta | **No hecho**: pendiente de que el usuario lo pida |

Cambios de esta tanda:

- **Marca «ИOTFLIX»**: la N va en espejo, a petición del usuario. Se gira la letra en `NotflixWordmark` (`NotflixShell.kt`); no se usa la «И» cirílica porque la fuente de la marca no la tiene. Visto en Inicio; las demás pantallas usan el mismo composable y no se han mirado.
- La etiqueta de minutos de «Seguir viendo» se cortaba («173 min…»); ahora es «173 min» en los dos idiomas.

Pruebas tras estos cambios: 2.129, los mismos 8 fallos de NuvioMobile; 29 de Notflix correctas.

### 10.8 Cierre de la sesión (16-11-2026)

- **Marca ИOTFLIX** vista también en «¿Quién está viendo?» y en Inicio en horizontal (`f3-14`, `f3-15`). La de la pantalla de inicio de sesión usa el mismo composable y no se ha visto (habría que cerrar sesión).
- **Inicio en horizontal: el avatar quedaba medio tapado** por la barra de navegación lateral. Corregido con el mismo margen que la ficha (`NotflixHome.kt`). Visto.
- **Variante `playstore`**: `./gradlew :androidApp:assemblePlaystoreDebug` compila. No instalada ni abierta.
- **Similares**: comprobado en el código (`MetaDetailsRepository`) que vienen de Simkl, Trakt o TMDB; TMDB necesita clave (de compilación o puesta en Ajustes). La cuenta de pruebas no tiene ninguna de las tres, por eso no salen «Porque viste…» ni la pestaña Similares.
- **Duda abierta**: el progreso de «La Odisea» que el 15-11 aparecía en «Seguir viendo» ya no está el 16-11 tras reiniciar el emulador (la ficha dice «Play»). El agente no lo quitó. Causa sin determinar; ver el punto 2 del apartado 5 del traspaso.
- Pruebas tras los últimos cambios: 2.129, los mismos 8 fallos de NuvioMobile; 29 de Notflix correctas.
- El emulador `Notflix_Test` queda apagado con la sesión del usuario iniciada. Lo pendiente está en `TRASPASO-notflix-mobile.md`, apartado 5.

## 11. Fase 3 (16-11-2026): paridad con la tele

Orden de trabajo del promotor: pasos 1 a 9. Regla común: todo lo portado de la tele guarda **los mismos nombres de clave, identificadores y valores** (el almacén propio es por perfil; dentro de cada perfil las claves son las de la tele). Ninguna sincronización propia de Notflix está conectada todavía.

**Paso 0.** Traspaso e informe leídos. `:androidApp:assembleFullDebug` correcto; pruebas: 2.129, **8 fallos**, exactamente los conocidos de NuvioMobile (`AndroidDownloadLifecycleTest` 4, `DownloadSubtitlesTest` 2, `SubtitleFontImportTest` 1, `WatchProgressIdentityTest` 1). Coincide con el traspaso.

### 11.1 Paso 1: lista de prioridad del Play directo

- **Qué hace.** Nuevo modo «Lista de prioridad» (`PRIORITY_LIST`, el mismo nombre que en la tele) en Ajustes → Reproducción → Selección de fuente. Al pulsar Play se recorre la lista del usuario en orden (calidad, idioma de audio, solo en caché, add-on) y gana la primera fuente reproducible que cumple una regla. Lista vacía = comportamiento manual, como en la tele.
- **Portado de la tele, sin cambiar la lógica:** `StreamAutoPlayPriority.kt` (modelo, `toRules`, lectura de formatos antiguos: `spanishOnly`, M59, pares) y `AudioLanguages.kt` (tabla de 35 idiomas), más las heurísticas de `StreamAutoPlaySelector` (calidad por nombre/título, «en caché», idioma de audio, subtítulos ≠ audio, VOSE). Adaptadas a `StreamItem` de NuvioMobile. Textos (inglés y español) copiados de la tele.
- **Claves guardadas** (por perfil, mismos nombres): `stream_auto_play_priority_config` (la que se escribe), `stream_auto_play_priority_list` (solo lectura de versiones antiguas). El modo es `stream_auto_play_mode` de NuvioMobile con el valor nuevo `PRIORITY_LIST`.
- **Código propio** (`com/notflix/mobile/streams/`): `NotflixStreamPriority.kt` (reglas y repositorio), `NotflixStreamAutoPlayPriority.kt` y `NotflixAudioLanguages.kt` (copias de la tele), almacén por perfil (`NotflixProfileStorage`, Android e iOS); `settings/NotflixPriorityDialog.kt` (editor: add-ons, calidades e idiomas ordenables con ↑ ↓ ✕, «solo en caché», «prioriza calidad/idioma»).
- **Archivos de Nuvio tocados nuevos (6):** `StreamAutoPlayModels.kt` (valor del modo), `StreamAutoPlaySelector.kt` (rama del modo y parámetro `priorityRules` con valor por defecto, así no cambian los 4 sitios que lo llaman), `StreamAutoPlayPolicy.kt` y `StreamsRepository.kt` (lista vacía = manual), `PlaybackStreamSettings.kt` y `PlaybackStreamDialogs.kt` (fila y opción del selector). Todos con comentario `// Notflix`. **Total de archivos de Nuvio tocados: 17** (los 11 anteriores más `StreamAutoPlayModels`, `StreamAutoPlaySelector`, `StreamAutoPlayPolicy`, `StreamsRepository`, `PlaybackStreamSettings`, `PlaybackStreamDialogs`).
- **Pruebas:** 43 nuevas, todas pasan. Son los mismos casos de la tele (`StreamAutoPlayPriorityTest` y `StreamAutoPlayPriorityStorageTest`; se descarta uno que dependía de mockk, que cuenta cuántas veces se clasifica cada fuente, y se añade el de «las reglas se aplican en orden y una fuente aparece una vez»).
- **En pantalla (emulador `Notflix_Test`, cuenta Prueba1, con permiso del promotor para cambiar el modo y restaurarlo):** visto el modo en el selector (`f4-01`), el editor con add-ons, calidades e idiomas (`f4-02`), guardar Comet + Torrentio × 3 calidades, y la fila que pasa de «Sin reglas» a «Reglas: 6» tras guardar y **tras cerrar y abrir la app** (persiste). Modo devuelto a **Manual** al terminar (la lista guardada queda en el aparato, inerte con Manual).
- **No visto:** la lista aplicada de verdad al pulsar Play. Las fuentes de la cuenta son torrents de una película en cartelera y no se reproducen sin permiso expreso. Cubierto solo por pruebas unitarias. **Esperando al promotor** para una prueba con una fuente que él indique.
- **Avisos:** (1) el valor `PRIORITY_LIST` viaja con la sincronización de ajustes de NuvioMobile; un cliente Nuvio que no lo conozca lo trata como Manual (NuvioMobile ya lo hace así). (2) Las expresiones regulares con `\p{L}` y mirada atrás, copiadas de la tele, no se han probado en iOS (Kotlin/Native).

### 11.2 Paso 2: títulos ocultos

- **Qué hace.** Pulsación larga en un póster → «Ocultar este título» (nueva acción en la hoja de acciones de NuvioMobile, solo con apariencia Notflix). Aparece «"Título" oculto · Deshacer» durante 5 s (el mismo tiempo que en la tele). Los ocultos desaparecen de Inicio (cabecera, filas, «Seguir viendo» y «Mi lista»), de la búsqueda (resultados y Discover) y de las colecciones; una fila que solo tenía ocultos desaparece. La lista está en Ajustes → Apariencia → sección «Notflix» → «Títulos ocultos (n)», con «Volver a mostrar» por título.
- **Claves (mismos nombres que la tele, por perfil):** `hidden_keys` (claves `"tipo:id"`, p. ej. `movie:tt1234567`, guardadas como lista JSON), `hidden_metadata` (`{"clave": {"title": …, "poster": …}}`) y `hidden_changes` (`{"clave": {"h": true/false, "t": milisegundos}}`). La fecha se anota desde el principio en cada ocultar y cada mostrar; al mostrar, la clave sale de `hidden_keys` pero queda en `hidden_changes` con `h: false`.
- **Dato que no coincide con el encargo:** `HiddenTitleChanges` y la clave `hidden_changes` **no existen en la tele** (buscado en todo el repositorio fuera de `mobile/` y en el historial de git). La tele solo tiene `HiddenTitlesStore` (`hidden_keys`, `hidden_metadata`). Se ha implementado `hidden_changes` con el formato exacto que dio el promotor; la de la tele es más pequeña.
- **Código propio** (`com/notflix/mobile/hidden/`): `NotflixHiddenTitles.kt` (datos puros, formato, almacén por perfil) y `NotflixHiddenUi.kt` (barra «Deshacer», fila y lista de ajustes, acción de la hoja). Textos (inglés/español) copiados de la tele.
- **Archivos de Nuvio tocados nuevos (4):** `MainAppContent.kt` (acción en la hoja; ya contado), `SearchScreen.kt` y `FolderDetailScreen.kt` (filtro, una línea de datos cada una), y `NotflixShell.kt` (propio). Con apariencia Nuvio el filtro no hace nada. **Total: 19** (los 17 de antes más `SearchScreen.kt` y `FolderDetailScreen.kt`; `MainAppContent.kt` ya estaba).
- **Pruebas:** 9 nuevas, todas pasan (clave, ocultar y mostrar con fecha, título previo, filtros de listas, filas, búsqueda, Discover, colecciones, formato JSON exacto, almacenamiento ilegible).
- **En pantalla (emulador, cuenta Prueba1):** hoja con «Ocultar este título» (`f4-03`), barra «Deshacer» (`f4-04`), «Other Mommy» desaparece de Inicio, «Deshacer» lo devuelve, la búsqueda «other mommy» no muestra el título mientras está oculto y lo muestra tras «Volver a mostrar», «Títulos ocultos (n)» en Ajustes (`f4-05`, `f4-06`), persiste tras cerrar y abrir la app. Todo restaurado al terminar (lista vacía).
- **No visto:** colecciones en pantalla (la cuenta no tiene colecciones; cubierto por prueba unitaria) y ocultar desde la ficha (la tele lo hace desde la tarjeta, no desde la ficha).
- **Corregido de paso:** los textos copiados de la tele con comillas escapadas (`\"`) salían con barras en Compose; ahora se copian sin escapar.

### 11.3 Paso 3: límite de edad (KIDS)

- **Qué hace.** Ajustes → Apariencia → sección «Notflix» → «Límite de edad» (Sin límite, TP, +7, +12, +16, +18, X), por perfil y solo en el aparato. Con límite, Inicio (cabecera, filas, «Seguir viendo», «Mi lista», «Porque viste…»), búsqueda (resultados y Discover), colecciones y los Similares de la ficha solo muestran títulos cuya clasificación es conocida y cabe en el nivel; los demás desaparecen y una fila que se queda vacía desaparece. La ficha de un título por encima del límite no se abre: muestra «No disponible con el límite de edad de este perfil».
- **Portado de la tele, sin cambiar la lógica:** `AgeRatingScale.kt` (escala y alias de países; `Locale.US` sustituido por `uppercase()`), `AgeFilter.kt` (`isAllowed`: sin límite todo pasa; con límite, solo clasificaciones conocidas dentro del nivel), `AgePinRule.kt` (`requiresPrimaryPin`) y el resolver de `ActiveProfileAgeGate`/`AgeRatingResolver` (máx. 4 consultas a la vez, una por título, sin repetir). Textos copiados de la tele.
- **Clave (mismo nombre y valores que la tele):** `level` con los nombres de `AgeLevel` (`TP`, `A7`, `A12`, `A16`, `A18`, `X`); sin límite = la clave no existe. Un valor guardado ilegible o desconocido se lee como **TP**, nunca como «sin límite» (regla de `ProfileAgeLimitStore`).
- **PIN:** cambiar el límite pide el PIN del perfil principal (el de índice 1) si lo tiene; salir de un perfil limitado con el avatar de Inicio también (se reutiliza el diálogo de PIN de NuvioMobile). Sin PIN en el principal se muestra el aviso de la tele («Pon un PIN en el perfil principal para que no se pueda quitar el límite»).
- **De dónde sale la clasificación.** La tele la pide a TMDB. En el móvil se usa la que trae el catálogo (`ageRating`) y, si falta, se pide **en segundo plano** a la ficha del título (`MetaDetailsRepository`: la da el complemento de metadatos o TMDB). Mientras no se conoce, un perfil limitado no muestra el título (igual que la tele). **Diferencia con la tele:** sin caché persistente de 30 días (solo durante la sesión; está anotado como `shortcut` en el código); al abrir la app con límite, las filas se van llenando según llegan las respuestas.
- **Código propio:** `com/notflix/mobile/age/` (`NotflixAgeRating.kt` copia de la tele, `NotflixAgeGate.kt` límite, resolver e instantánea, `NotflixAgeUi.kt` ajustes, PIN y pantalla bloqueada) y `com/notflix/mobile/filter/NotflixTitleFilter.kt`, que junta ocultos y edad en un único punto. El filtro de ocultos del paso 2 pasa por él; los puntos de enganche en Nuvio son los mismos (**sin archivos de Nuvio nuevos**: siguen 19).
- **Pruebas:** 29 nuevas, todas pasan: escala (9) y filtro (5) con los mismos casos que la tele, resolver (5: propia nota, consulta y caché, no cachear fallos, consultas simultáneas fusionadas), puerta (3: límite guardado ilegible = TP, techo KIDS, sin límite todo pasa) y filtro combinado (7). Pruebas del paso 2 reorganizadas: 6 de datos y los casos de filtros ahora en el filtro combinado. Quedan fuera por no aplicar: pruebas de la caché persistente y de `ActiveProfileKidsGate` con mockk.
- **En pantalla (emulador, cuenta Prueba1, límite solo local):** fila y selector (`f4-07`, `f4-08`, con el aviso del PIN porque el perfil principal no tiene); con **+12**, Discover pierde «Resident Evil», «Heartland» y «No nos rendimos» y conserva los de edad ≤ 12 como «En el corazón de la bestia» (su ficha dice 12) (`f4-10`; sin límite se ven en `f4-12`); con **TP**, Inicio se reduce a «Coco» con su cabecera (`f4-11`); al volver a «Sin límite» reaparece todo («La otra madre» en Discover). Límite devuelto a **Sin límite**.
- **No visto en pantalla:** el diálogo de PIN (el perfil principal de la cuenta de prueba no tiene PIN y no se pone uno sin permiso) y la pantalla «No disponible» de la ficha (con límite no queda ninguna ruta que lleve a un título por encima; cubierto por la regla y su prueba, no por pantalla).

**Revisión de seguridad automática del paso 3 (después del commit) y qué se hizo.**
1. *El límite solo se aplica con la apariencia Notflix* (un perfil limitado podía pasar a Nuvio y verlo todo): **corregido.** Pasar a Nuvio con el perfil limitado cuenta como cambiar el límite y pide el PIN del perfil principal si lo tiene (`rememberGuardedAppearanceChange`). Sin PIN en el principal no hay protección real, y la pantalla ya avisa de ello.
2. *Salir de un perfil limitado solo estaba protegido desde el avatar de Inicio*: **corregido en el origen.** El PIN se pide ahora donde nace la acción «cambiar de perfil» (`MainAppContent.kt`), de modo que Inicio, Ajustes y la barra de Nuvio pasan por él. Se quita la protección que estaba en `NotflixShell.kt`.
3. *Códigos de una letra («A», «T», «L») que mapean a TP sin saber el país*: **se deja igual que la tele y queda como decisión del promotor.** Son los alias que usa la tele con la clasificación de TMDB por país; en el móvil el país no llega con el dato, y p. ej. la «A» de la India (solo adultos) saldría como TP. Cambiarlo rompería la paridad con la tele (y sus pruebas); alternativa más segura: tratar esas tres letras como desconocidas (se bloquean con límite). **Pregunta pendiente para el promotor.**

### 11.4 Paso 4: reproductor con aspecto Notflix y botones elegibles

- **Qué hace.** Ajustes → Apariencia → «Notflix» → «Botones del reproductor» (muestra cuántos hay + «Más»): se eligen hasta 5 y se ordenan con ↑ ↓ ✕, con «Restablecer» (por defecto: audio y subtítulos, episodios, siguiente episodio, velocidad). En el reproductor, con apariencia Notflix, la fila de acciones muestra los botones elegidos **en ese orden y con su texto bajo el icono**, y el resto queda tras «Más controles» (el mismo mecanismo de NuvioMobile). Con apariencia Nuvio la fila es la original (5 iconos y una flecha).
- **Clave y valores (mismos que la tele):** `notflix_player_buttons`, ids separados por comas (`audio_subtitles, episodes, next_episode, speed, sources, aspect, stream_info, chapters, skip_segment, sharpen, party, engine, external, report`); «more» es el botón fijo. Sin dato = por defecto; lista vacía = solo «Más». Por perfil.
- **Botones del móvil ↔ ids de la tele:** subtítulos y audio son los dos del id `audio_subtitles`; siguiente episodio, episodios, velocidad, fuentes, relación de aspecto, información de la fuente, capítulos y reproductor externo tienen su id. **Sin equivalente en el móvil:** `skip_segment`, `sharpen`, `report` (y `party` y `engine`, que ya están en la barra superior del móvil): se pueden elegir (aparecen marcados «Solo TV»), **se conservan en la lista guardada** y no se dibujan. «Ajustes de vídeo» y «Enviar intro», propios del móvil, van siempre tras «Más».
- **Portado de la tele:** `NotflixPlayerActions` (normalizar, alternar, mover, máximo 5, valores por defecto) y los textos. No se porta `layout` (mide anchos en dp de la tele); aquí lo hace el desplazamiento horizontal de NuvioMobile.
- **Código propio:** `com/notflix/mobile/player/` (`NotflixPlayerButtons.kt` modelo y almacén, `NotflixPlayerUi.kt` editor, fila con texto y ordenación). **Archivo de Nuvio nuevo: 1** (`PlayerControlActions.kt`: id de TV por acción y la fila). **Total: 20.** `FoldControls.kt` (plegables) no se toca.
- **Pruebas:** 9 de reglas (ids, valores por defecto, normalizar, formato guardado, máximo, orden, «lo que no tiene el móvil se conserva», fila) y **2 de interfaz** con Robolectric sobre la fila real del reproductor (orden y textos en el orden elegido, lo no elegido oculto hasta pulsar «Más controles», un botón «solo TV» guardado y no dibujado, y la fila original con Nuvio): pasan.
- **En pantalla (emulador):** el editor con los 4 botones por defecto, las demás opciones y los «(Solo TV)» (`f4-13`); elegir, mover y quitar; el contador de la fila pasa a «6»; la preferencia guardada en el aparato es `notflix_player_buttons = audio_subtitles,speed,episodes,skip_segment,sources` (con `skip_segment`, que el móvil no dibuja).
- **No visto: el reproductor real con los botones. Esperando al promotor.** Motivo: la cuenta de prueba solo ofrece torrents y no tiene servicio debrid. «La Odisea» (2026): copias de una película en cartelera (no las lanzo). Con una película de dominio público («La noche de los muertos vivientes», 1968) la reproducción P2P se quedó en «Fetching torrent metadata… 0 seeds · 11 peers» durante más de un minuto y no arrancó (la red del emulador); no quedó progreso guardado. Hace falta una fuente HTTP o debrid para verlo.
- **Incidente corregido:** un toque mío mal dirigido cambió el color del tema de Nuvio de «White» a «Violet» en Ajustes → Apariencia; lo vi y lo devolví a «White». La lista de botones del reproductor queda en el emulador con 5 elegidos (local, no se sincroniza).
- **Sin hacer:** estilo Notflix de otras partes del reproductor (cabecera, centro, barra de progreso): solo se cambia la fila de acciones; la barra ya sale roja por el tema.

### 11.5 Paso 5: «¿Sigues viendo?», recomendaciones al terminar y «Porque viste…»

**«¿Sigues viendo?»**
- **Regla portada de la tele** (`shouldEnterStillWatchingPrompt`, `nextConsecutiveAutoPlayCount`): tras N episodios seguidos que **empezaron solos**, en lugar de reproducir el siguiente se pausa y se pregunta con una pantalla completa: «¿Sigues viendo?», el siguiente episodio, **Reproducir** y **Salir**, y «Se detiene en N» (60 s; al acabar, sale del reproductor). Reproducir pone la cuenta a 0 y arranca el siguiente; un episodio que el usuario inicia a mano también la pone a 0. Solo con apariencia Notflix.
- **Claves (mismos nombres que la tele, por perfil):** `still_watching_enabled` (por defecto desactivado) y `still_watching_episode_threshold` (2 a 6, por defecto 3). Ajustes → Apariencia → «Notflix»: «¿Sigues viendo?» y, si está activo, «Umbral de episodios».
- **Diferencia con la tele:** la cuenta vive en memoria durante el visionado (se pone a 0 al cerrar el reproductor); en la tele la guarda el controlador del reproductor.

**Recomendaciones al terminar**
- La tele tiene una función enorme (2.300 líneas con tráiler, cuenta atrás y carrusel). En el móvil se porta **lo esencial**: al acabar una película, o el último episodio de una serie (regla `shouldUsePostPlayRecommendation` portada tal cual), aparece «Recomendado para ti» / «Porque viste …» con los títulos similares de la ficha y «Volver al reproductor». Tocar uno sale del reproductor y abre su ficha. Se filtran por ocultos y edad. **No se porta:** tráiler automático, cuenta atrás, carrusel con detalles, umbral de película (`post_play_movie_threshold_percent`).
- **Clave:** `post_play_recommendations_enabled` (por defecto activado, como la tele). Ajustes → Apariencia → «Notflix» → «Recomendaciones al terminar».
- Los similares salen de Simkl, Trakt o TMDB (ver «Porque viste…»).

**«Porque viste…»**
- Ya estaba en Inicio desde la fase 2 (similares del título empezado más reciente de «Seguir viendo», sin repetir lo que ya está en progreso). En este paso pasa también por el filtro de ocultos y edad (paso 3).
- **No visto en pantalla:** necesita un título en progreso (hay que reproducir) y un origen de similares (Simkl, Trakt o TMDB). La cuenta de prueba no tiene ninguno y `TMDB_API_KEY` está vacía en `local.properties`. **Esperando al promotor:** la clave TMDB (solo en `mobile/local.properties`, nunca se sube) y un título reproducible.

- **Código propio:** `com/notflix/mobile/personal/` (`NotflixStillWatching.kt` reglas, claves y cuenta; `NotflixPostPlayUi.kt` las dos pantallas; `NotflixPersonalSettings.kt` ajustes). **Archivos de Nuvio nuevos: 4** (`PlayerScreenRuntimeState.kt`: dos indicadores; `PlayerScreenRuntimeEffects.kt`: preguntar en vez de reproducir el siguiente; `PlayerScreenRuntimeSourceActions.kt`: contar; `PlayerScreenRuntimeUi.kt`: pintar las pantallas) y un gancho nuevo en `MainAppContent.kt` (abrir una ficha desde el reproductor). **Total: 24.**
- **Pruebas:** 12 de reglas (5 de la puerta, 3 de la cuenta, 4 de recomendaciones, umbral 2–6, cuenta de la sesión) y 4 de interfaz con Robolectric (la pregunta se dibuja y sus dos botones responden; las recomendaciones se dibujan, el botón de volver responde, y sin títulos no se dibuja nada): pasan.
- **En pantalla (emulador):** las filas de ajustes (`f4-14`: «¿Sigues viendo?», «Umbral de episodios» al activarlo y «Recomendaciones al terminar»), y la clave `still_watching_enabled` guardada. **No visto:** las dos pantallas en el reproductor real (no hay reproducción posible en la cuenta de prueba; ver 11.4). Dejado como estaba: «¿Sigues viendo?» desactivado.

### 11.6 Paso 6: textos

- **Comparación con Notflix TV** (textos en inglés y español de la tele):
  | Texto en el móvil (antes) | Ahora, como la tele | Dónde |
  |---|---|---|
  | Continue Watching / Seguir viendo | Continue watching / **Continuar viendo** | Fila de Inicio |
  | My List / In My List | My list / In my list (Mi lista / En mi lista) | Cabecera y ficha |
  | Details / Ficha (botón ⓘ) | View details / **Ver detalles** | «Seguir viendo» |
  | S1:E2 / T1:E2 | S1 · E2 / T1 · E2 | «Seguir viendo» |
  | Library / Biblioteca (título de la pestaña) | **My Notflix / Mi Notflix** | Mi Notflix |
  | Your library is empty… / Tu biblioteca está vacía… | Your list is empty — Add titles with the + button on any card or detail page / **Tu lista está vacía — Añade títulos con el botón + de cualquier tarjeta o ficha** | Mi Notflix vacía |
  | Search movies, shows… / Discover | Search / Explore (**Buscar / Explorar**) | Buscar |
- **Sin cambio, con motivo:** «Who's watching? / ¿Quién está viendo?» y «Manage Profiles / Administrar perfiles» son **exactamente los textos de la tele** (`profile_selection_title`, `profile_manage_button`). «View Details» de NuvioMobile solo sale en el Inicio de Nuvio, que con apariencia Notflix no se dibuja.
- **Cómo:** los textos propios están en `notflix_strings.xml`; los de pantallas de NuvioMobile que la apariencia Notflix sí enseña (Mi Notflix y Buscar) se eligen con `notflixText(nuvio, notflix)`: con apariencia Nuvio no cambia nada. **Archivos de Nuvio nuevos: 2** (`LibraryScreen.kt`, `SearchDiscoverContent.kt`; `SearchScreen.kt` ya estaba). **Total: 26.**
- **En pantalla:** inglés (`f4-15` Inicio, `f4-16` Buscar «Explore», `f4-17` Mi Notflix «Your list is empty») y español (`f4-18` Inicio «Continuar viendo», `f4-19` Buscar «Explorar», `f4-20` Mi Notflix «Tu lista está vacía»). Idioma devuelto a «Idioma del dispositivo».
- **Quedan textos que no son de Notflix pero tampoco de Nuvio:** géneros y nombres de catálogo que manda el complemento de metadatos (p. ej. «Action & Adventure», «Películas Tendencia», «Day»), y las pantallas de Ajustes, que son las de NuvioMobile en las dos apariencias (como en la tele).
- **Observado:** al volver a Inicio hay dos títulos en «Seguir viendo» («Barrio Sésamo» T1·E1 y «La Odisea», 168 min). **No los ha creado este agente** (la reproducción de la 1968 no llegó a arrancar); vienen de la cuenta (tele o promotor).

### 11.7 Paso 7: Mi Notflix completo

- **Boceto:** en `mobile/bocetos/` no hay boceto de Mi Notflix (solo aparece el nombre en la barra). Se ha hecho con las piezas de Inicio y la ficha ya aprobadas y la estructura de «My Netflix» descrita en el apartado 1 (perfil, descargas, ajustes, lo que estás viendo, tu lista).
- **Pantalla propia** (`com/notflix/mobile/library/NotflixMyNotflix.kt`), que sustituye a la biblioteca de NuvioMobile con apariencia Notflix: título «MI NOTFLIX» en la tipografía de la marca, tarjeta del perfil (avatar, nombre, «Cambiar de perfil»), **Descargas** (abre las descargas de NuvioMobile), **Ajustes**, **Continuar viendo** (las mismas tarjetas y acciones de Inicio: reproducir, ⓘ, ⋮) y **Mi lista** en cuadrícula de 3 (o «Tu lista está vacía — Añade títulos con el botón +…»). Ocultos y límite de edad aplicados. El engranaje de arriba a la derecha se mantiene.
- **Archivo de Nuvio nuevo: 0** (`LibraryScreen.kt` ya contado en el paso 6: ahora además desvía a Mi Notflix con apariencia Notflix). **Total: 26.** Con apariencia Nuvio la biblioteca es la de NuvioMobile (pestañas Guardado/Nube, listas de Trakt…); con Notflix esas pestañas no se ven (ver «Pendiente»).
- **Atajo anotado en el código:** «Continuar viendo» de Mi Notflix lo publica Inicio al dibujarse (Inicio es siempre la primera pestaña).
- **Corregido:** en horizontal el contenido y el engranaje quedaban bajo la barra del sistema de la derecha; ahora respetan ese margen (mismo arreglo que Inicio).
- **Pruebas:** 2 de interfaz (Descargas, Ajustes y abrir un título responden; lista vacía con su mensaje).
- **En pantalla:** vertical (`f4-21`) y horizontal con carril lateral (`f4-22`); Descargas abre «Downloads» y Ajustes abre los ajustes. «Mi lista» con títulos no se ha visto (la cuenta tiene la lista vacía y no se añaden títulos a su biblioteca); cubierto por la prueba de interfaz.
- **Pendiente:** las listas en la nube (Trakt/Simkl/MDBList) no tienen sitio en Mi Notflix; con esos servicios la lista sale de `items` igual que en Inicio.

### 11.8 Paso 8: diferencias con los bocetos y el traspaso (apartado 5)

| Diferencia | Ahora | Motivo |
|---|---|---|
| Avatar redondo (boceto cuadrado) | **Hecho:** cuadrado con esquinas suaves en toda la apariencia Notflix (Inicio, Mi Notflix, «¿Quién está viendo?») | Forma del avatar en los tokens del tema Notflix; con Nuvio sigue redondo |
| Títulos de fila «Trending Movies - Movies» | **Hecho:** «catálogo · complemento» como en el boceto («Trending Movies · Nuvio Catalog Addon») | Regla `NotflixHomeRules.rowTitle` con prueba. El complemento de la cuenta se llama «Nuvio Catalog Addon»: es dato de la cuenta, no texto de la app |
| Etiqueta «HD» | **Pendiente** | Ni el catálogo ni la ficha traen la calidad; solo se conoce al cargar las fuentes (al pulsar Reproducir). Inventarla sería engañosa |
| Duración por episodio | **Sin cambio** | Ya se muestra cuando el complemento la da; si no, no hay dato |
| Similares (B2) | **Pendiente (otra fase)** | Necesita TMDB, Trakt o Simkl; el promotor decide dejar la clave TMDB para otra fase |
| Elegir fuente (B3, hoja inferior) | **Pendiente** | Con datos ya se ve la lista de fuentes de NuvioMobile a pantalla completa; rehacerla como hoja Notflix es una pantalla nueva, no un retoque |
| Texto del botón grande («Reproducir T1 E1» de NuvioMobile frente a «Seguir · T1:E4») | **Pendiente** | No estaba en la lista de este paso |
| Descargar | **Decisión del promotor (16-11): se deja como está** | Abre la lista de fuentes de NuvioMobile; el funcionamiento definitivo se decide en otra fase |
| Alias de edad «A», «T», «L» | **Decisión del promotor (16-11): igual que la tele** | Paridad con la tele |

- **En pantalla:** `f4-23` (avatar cuadrado y títulos de fila nuevos).
- **Pruebas:** 1 nueva de la regla de títulos.

### 11.9 Paso 9: cierre de la fase

**Compilación y pruebas (17-11-2026, emulador apagado):** `:androidApp:assembleFullDebug` correcto. `:composeApp:testAndroidHostTest -Pnuvio.android.distribution=full`: **2.237 pruebas, 8 fallos**, los mismos 8 de NuvioMobile del traspaso (`AndroidDownloadLifecycleTest` 4, `DownloadSubtitlesTest` 2, `SubtitleFontImportTest` 1, `WatchProgressIdentityTest` 1). Pruebas nuevas de Notflix en esta fase: **108**, todas pasan.

**Incumplimiento a declarar:** durante los pasos 1 a 7 lancé las pruebas de Notflix (`--tests "com.notflix.mobile.*"`) con el emulador `Notflix_Test` encendido, contra la norma 7 del traspaso. Todas pasaron; la batería completa final sí se ha corrido con el emulador apagado.

**Archivos de Nuvio tocados (26, comprobado con `git diff --name-only f94f701 HEAD`):**
`androidApp/build.gradle.kts`, `AndroidManifest.xml`, `MainActivity.kt`, `App.kt`, `DetailsDestinations.kt`, `MainAppContent.kt`, `MainTabsDestination.kt`, `FolderDetailScreen.kt`, `MetaDetailsScreen.kt`, `HomeScreen.kt`, `LibraryScreen.kt`, `PlayerControlActions.kt`, `PlayerScreenRuntimeEffects.kt`, `PlayerScreenRuntimeSourceActions.kt`, `PlayerScreenRuntimeState.kt`, `PlayerScreenRuntimeUi.kt`, `SearchDiscoverContent.kt`, `SearchScreen.kt`, `AppBrandWordmark.kt`, `AppearanceSettingsPage.kt`, `PlaybackStreamDialogs.kt`, `PlaybackStreamSettings.kt`, `StreamAutoPlayModels.kt`, `StreamAutoPlayPolicy.kt`, `StreamAutoPlaySelector.kt`, `StreamsRepository.kt`. Todos los enganches nuevos llevan comentario `// Notflix`.

**Claves guardadas (por perfil, mismos nombres que la tele):** `stream_auto_play_priority_config`, `stream_auto_play_priority_list` (lectura), `hidden_keys`, `hidden_metadata`, `hidden_changes`, `level`, `notflix_player_buttons`, `still_watching_enabled`, `still_watching_episode_threshold`, `post_play_recommendations_enabled`. Ninguna sincronización propia conectada.

**Tabla final**

| Paso | Estado | Motivo |
|---|---|---|
| 1. Prioridad del Play directo | **Hecho y visto en pantalla** (ajustes, guardado, persistencia) · aplicado al reproducir: **solo prueba unitaria** | La cuenta de prueba no tiene una fuente que se pueda reproducir |
| 2. Títulos ocultos | **Hecho y visto en pantalla** | Colecciones solo por prueba unitaria (la cuenta no tiene) |
| 3. Límite de edad | **Hecho y visto en pantalla** (+12 y TP en Inicio y Buscar) · PIN y ficha bloqueada: **solo prueba unitaria** | El perfil principal no tiene PIN; con límite no hay ruta a un título por encima |
| 4. Botones del reproductor | Editor y guardado: **hecho y visto en pantalla** · fila del reproductor: **prueba de interfaz** · reproductor real: **pendiente (esperando al promotor)** | Sin fuente reproducible (torrents sin debrid; P2P no arranca en el emulador) |
| 5. ¿Sigues viendo?, recomendaciones, Porque viste… | Ajustes: **hecho y visto en pantalla** · pantallas: **prueba de interfaz y unitaria** · «Porque viste…» y Similares: **pendiente (otra fase)** | Sin reproducción; el promotor deja la clave TMDB para otra fase |
| 6. Textos | **Hecho y visto en pantalla** en inglés y español | — |
| 7. Mi Notflix | **Hecho y visto en pantalla** en vertical y horizontal | «Mi lista» con títulos solo por prueba de interfaz (lista de la cuenta vacía) |
| 8. Diferencias con bocetos | Avatar y títulos de fila: **hecho y visto en pantalla** · «HD», hoja «Elegir fuente», texto del botón grande: **pendiente** · Similares: **otra fase** · Descargar: **se queda como está (promotor)** | Ver 11.8 |
| 9. Cierre | **Hecho** | — |

**Estado del emulador:** `Notflix_Test` apagado, con la sesión del promotor iniciada; idioma «Idioma del dispositivo»; tema «White»; modo de selección de fuente «Manual»; sin límite de edad; sin ocultos; «¿Sigues viendo?» desactivado; lista de botones del reproductor con 5 elegidos (local). En «Seguir viendo» de la cuenta hay «Barrio Sésamo» y «La Odisea», que no ha creado este agente.

## 12. Revisión de los pasos 1–9 (17-11-2026)

Revisión rápida de los commits `75f1fea25..b9e912f7f` con la skill `ponytail-review`, comparando con el código de la tele (raíz del repositorio).

### 12.1 Bien
- Solo se ha tocado `mobile/` (ningún archivo fuera). Ningún secreto en el diff.
- Mismos nombres que la tele: `stream_auto_play_mode` (valor nuevo `PRIORITY_LIST`), `stream_auto_play_priority_config` y `stream_auto_play_priority_list` (mismo serializador copiado), `hidden_keys`, `hidden_metadata` (mismo JSON `{"clave":{"title","poster"}}`), `level` (nombres de `AgeLevel`), `notflix_player_buttons` (ids separados por comas, mismos 14 ids y «more» fijo).
- Lógica portada igual que la tele (comparada con `StreamAutoPlayPriority.kt`, `StreamAutoPlaySelector.kt`, `HiddenTitlesStore.kt`, `AgeRatingScale.kt`, `AgeFilter.kt`, `AgePinRule.kt`, `ProfileAgeLimitStore.kt`, `NotflixPlayerActions.kt`, `PlayerRuntimeControllerStillWatching.kt`, `PostPlayRecommendationState.kt`). La tele también guarda por número de perfil, no por cuenta: mismo comportamiento.
- Giro: `MainActivity` gestiona la orientación (`configChanges`), así que las pantallas y diálogos no se reconstruyen al girar.
- Lo que el informe da por «visto en pantalla» tiene su captura de esta misma sesión.

### 12.2 Corregido (con prueba)
1. **Tipos de valor distintos de la tele (lo más importante).** El nombre de las claves coincidía, pero el móvil guardaba todo como texto. La tele usa `stringSetPreferencesKey("hidden_keys")`, `booleanPreferencesKey("still_watching_enabled")`, `intPreferencesKey("still_watching_episode_threshold")` y `booleanPreferencesKey("post_play_recommendations_enabled")`; el móvil guardaba `"[\"movie:tt1\"]"`, `"true"`, `"3"`. Ahora `NotflixProfileStorage` guarda con el tipo nativo (conjunto, sí/no, número) y esas claves lo usan. Un valor antiguo guardado como texto se lee como «sin valor» (por defecto), sin cierre. Solo había datos de prueba en el emulador. Prueba: `NotflixStoredTypesTest` lee el archivo de preferencias real y comprueba nombre y tipo de cada clave.
2. **La apariencia Nuvio enseñaba la opción «Lista de prioridad»** en el selector de modo, que es de NuvioMobile. Ahora sale solo con apariencia Notflix, o si ya está elegida (para poder quitarla). Prueba: `NotflixPriorityOptionTest`.
3. **Consultas de edad relanzadas una y otra vez.** Cada respuesta redibujaba las filas y volvía a lanzar una tarea por cada título pendiente (muchas tareas inútiles con un perfil limitado). Ahora cada título se pide una vez; si la consulta falla, se puede volver a pedir. Cubierto por las pruebas de edad existentes.
4. **Comentarios de enganche**: todos los nuevos en archivos de Nuvio llevan ya «// Notflix:».

Pruebas tras las correcciones (emulador apagado): **2.242, 8 fallos**, los 8 conocidos de NuvioMobile.

### 12.3 Dudoso (decisión del promotor; no cambiado)
- Los errores al guardar se ignoran sin aviso (`runCatching`). Solo pasa si el almacén no está inicializado, y en Android siempre lo está.
- «¿Sigues viendo?» suma el episodio cuando se pide el siguiente, no cuando arranca de verdad (la tele suma al arrancar la fuente). Si la fuente falla, cuenta igualmente.
- Si se elige «Lista de prioridad» con Notflix y se pasa a Nuvio, el modo sigue activo con Nuvio, porque es un ajuste de NuvioMobile (y viaja con su sincronización de ajustes).

## 13. Paso 10: paridad con la tele y cambios del promotor (17-11-2026)

Plan y skills: revisión con `ponytail-review` (apartado 12); 10.0, 10.1 y 10.7 con `frontend-design` como guía de interfaz; 10.2 con `media-playback-footguns`; 10.3 con `jetpack-compose-performance`; reglas portadas con `test-driven-development`; cierre con `verification-before-completion`. No ha hecho falta instalar ninguna skill.

### 13.0 Regla general: pantallas, no ventanas emergentes
- **Pantalla común nueva** `NotflixFullScreen` (`shell/NotflixFullScreen.kt`): ocupa toda la pantalla, con la cabecera ← de NuvioMobile; ←, el gesto de volver y el botón Atrás vuelven. Es una capa dibujada dentro de la app desde el tema Notflix (`NotflixFullScreenHost`), no una ventana ni una ruta de la navegación de Nuvio, así gira con el teléfono y no se toca ningún archivo de Nuvio (anotado como `shortcut`). `NotflixChoiceScreen` es la misma pantalla con una lista de opciones. Qué pantalla está abierta se guarda fuera de la página que la abre (`NotflixOpenScreens`): al girar, Ajustes pasa de una a dos columnas y la página se reconstruye; con el estado dentro, la pantalla se cerraba (visto y corregido).
- **Cambiado de ventana a pantalla:**
  | Sitio | Antes | Ahora |
  |---|---|---|
  | Ajustes → Selección de fuente → Lista de prioridad | ventana con Guardar/Cancelar | pantalla; al volver se guarda (como el panel lateral de la tele) solo si algo ha cambiado |
  | Ajustes → Apariencia → Límite de edad | ventana | pantalla (el PIN sigue siendo ventana: es una confirmación) |
  | Ajustes → Apariencia → Botones del reproductor | ventana con Guardar/Cancelar/Restablecer | pantalla; al volver se guarda si ha cambiado; «Restablecer» dentro |
  | Ajustes → Apariencia → Umbral de episodios | ventana | pantalla |
  | Inicio → Categorías | menú desplegable | pantalla con la lista (como en la app de referencia) |
  | Ficha → selector de temporada | menú desplegable | pantalla con la lista |
  | Ajustes → Títulos ocultos | ventana | ver 13.1 |
- **Se quedan como ventana (permitido por la regla):** el PIN (confirmación); la barra «"Título" oculto · Deshacer» (aviso, no tapa la pantalla); las hojas de pulsación larga de NuvioMobile (póster, episodio, ⋮ de «Seguir viendo», «Elige dónde guardar»).
- **Ventanas de NuvioMobile que siguen apareciendo con la apariencia Notflix (no cambiadas; decisión del promotor):** los diálogos de los ajustes de NuvioMobile (modo de selección de fuente, alcance, complementos permitidos, idioma de la app, tema…), la hoja «Valorar» y el reproductor de tráileres (ver 13.2). Cambiarlas obliga a tocar más archivos de Nuvio o a duplicar sus pantallas.
- **En pantalla:** Categorías (`f5-01`) y elegir «Drama» filtra Inicio; Límite de edad (`f5-02`); Botones del reproductor en vertical (`f5-03`) y horizontal (`f5-04`). **Corregido al verlo:** el texto salía casi negro dentro de la pantalla nueva; ahora la pantalla da su color claro a todo su contenido.
- **No visto:** la pantalla de Lista de prioridad y la de Umbral (usan la misma pantalla común; su fila solo sale con el modo Lista de prioridad o con «¿Sigues viendo?» activo).

### 13.1 Títulos ocultos: pantalla propia con pósteres
- Ajustes → Apariencia → «Títulos ocultos (n)» abre una pantalla propia: rejilla de pósteres con el título debajo (como la biblioteca), el último ocultado primero. Sin póster guardado, una tarjeta con el nombre. Tocar el póster cierra la pantalla y abre su ficha; «Volver a mostrar» bajo cada póster lo devuelve. Sin ocultos: «No hay títulos ocultos» y cómo ocultar uno («Mantén pulsado su póster y elige "Ocultar este título"»).
- Usa `hidden_metadata` (título y póster) y la fecha de `hidden_changes` para el orden. Regla pura `HiddenTitlesData.asPreviews()` con prueba.
- **En pantalla:** con dos títulos ocultos, vertical (`f5-05`) y horizontal (`f5-06`); tocar «Other Mommy» abre su ficha («La otra madre»); «Volver a mostrar» los devuelve y queda el texto vacío (`f5-07`). También visto que Categorías sigue abierta al girar. Todo restaurado (sin ocultos).
- **Pruebas:** Notflix, todas correctas (con el emulador apagado).

### 13.2 Tráiler: pantalla completa y en tu idioma
- **Pantalla completa:** con apariencia Notflix el tráiler se abre directamente en el reproductor de tráileres de NuvioMobile a pantalla completa y en horizontal (antes, una hoja inferior con botón de ampliar). ← o «Atrás» lo cierra y vuelve a la ficha donde estaba. Con Nuvio sigue como en NuvioMobile. Gancho: parámetro `startFullscreen` en `TrailerPlayerPopup.kt` (archivo de Nuvio nuevo) y una línea en `MetaDetailsScreen.kt`.
- **Idioma (regla de la tele):** el idioma de TMDB sigue al de la app mientras el usuario no elija otro (`defaultTmdbLanguage`, portado con su tabla de códigos y sus casos de prueba); si TMDB no tiene vídeos en ese idioma, se vuelve a pedir en inglés (`en-US`, `TMDB_TRAILER_FALLBACK_LANGUAGE`), como `TrailerService` de la tele. Además, al elegir el tráiler de ▶ y en la pestaña Tráileres: primero el del idioma de la app, luego inglés, luego el resto. Solo con apariencia Notflix (Nuvio mantiene su «en»). Ganchos en `TmdbSettingsRepository.kt` y `TmdbMetadataService.kt` (archivos de Nuvio nuevos).
- **«Si no, el que haya»:** la tele no hace un tercer intento (solo idioma → inglés) y no se ha añadido; los tráileres que da el complemento de metadatos (sin TMDB) se muestran todos y el orden pone primero los del idioma.
- **En pantalla:** ▶ en la ficha de «Resident Evil» abre el reproductor a pantalla completa en horizontal (`f5-08`); «Atrás» vuelve a la ficha en vertical (`f5-09`). **No visto reproduciéndose:** YouTube devolvió 429 (demasiadas peticiones desde esta red: `InAppYouTubeExtractor … (429)`), así que el reproductor mostró «Unable to play trailer». Es un límite externo; el mismo reproductor sí reprodujo en la fase 2. El idioma por TMDB no se puede ver sin la clave (10.5).
- **Pruebas:** 6 nuevas (`NotflixTmdbLanguageTest`: los casos de `DefaultTmdbLanguageTest` de la tele y el orden de tráileres).
- **Archivos de Nuvio nuevos: 3** (`TrailerPlayerPopup.kt`, `TmdbSettingsRepository.kt`, `TmdbMetadataService.kt`). **Total: 29.**

### 13.3 Banner rotatorio de Inicio
- **Como la tele:** hasta 6 títulos destacados distintos (regla `notflixBillboardItems`), que pasan solos cada 10 s (`NotflixBillboardClock.PERIOD_NANOS`), con puntos de posición debajo, y también se pasan con el dedo. Gira solo con más de un título, sin que nadie lo toque y con la app en primer plano (regla `notflixBillboardRotates`). Respeta los chips (Series, Películas, categoría), los ocultos y la edad. Si con un chip no queda ningún destacado, sale el primer título de las filas, solo.
- **Código:** `NotflixHomeRules.heroes` y `billboardRotates` (reglas puras) y `NotflixBillboard` (paginador con temporizador) en `NotflixHome.kt`. Sin archivos de Nuvio.
- **Corregido al verlo:** el temporizador dependía de la página «actual», que cambia a mitad del deslizamiento; reiniciarse cancelaba la animación y el banner se quedaba entre dos títulos. Ahora depende de la página ya asentada.
- **En pantalla:** primer título y, 12 s después, el segundo, bien asentado, con 6 puntos (`f5-10`, `f5-11`); horizontal (`f5-12`); con el dedo encima 13 s no pasa y al soltar vuelve a pasar; 25 s en segundo plano, no pasa; deslizar con el dedo lo cambia.
- **Pruebas:** 2 nuevas (hasta 6 distintos y filtrados; cuándo gira).

### 13.4 Idiomas
- **Comparación:** la tele tiene 38 idiomas (37 carpetas + inglés). NuvioMobile trae 28 (27 + inglés), con ~2.500 textos cada uno. **Faltan en el móvil 12 idiomas de la tele:** español de Latinoamérica (es-419), serbio latino, bosnio, danés, hindi, lituano, esloveno, albanés, sueco, ucraniano, chino simplificado y chino tradicional. El urdu lo tiene el móvil y no la tele. **Decisión del promotor: «Dejarlos para otra fase».**
- **Hecho:** los textos de Notflix (138) en los 27 idiomas del móvil (`values-*/notflix_strings.xml`). Primero, la traducción de la tele cuando la tiene (misma clave, o mismo texto inglés); después, los 46 textos propios del móvil traducidos a todos. Lo que la tele deja sin traducir (p. ej. la lista de prioridad, «¿Sigues viendo?» en casi todos los idiomas) sale en inglés, igual que en la tele. El español sigue completo y revisado a mano. «Cómo ocultar» usa la traducción que la tele tiene de «Ocultar este título», para que coincida con el botón.
- **Derecha a izquierda (árabe, hebreo, urdu):** Inicio, la barra y Mi Notflix se reflejan bien (`f5-13`, `f5-14`). **Corregido al verlo:** la marca se daba la vuelta («OTFLIXИ»); ahora va siempre de izquierda a derecha.
- **TMDB sigue el idioma de la app** sin configurar nada (hecho en 13.2, regla `defaultTmdbLanguage` de la tele, solo con apariencia Notflix).
- Idioma del emulador devuelto a «Idioma del dispositivo». Pruebas de Notflix correctas.

### 13.5 Claves «enchufar y listo» (Trakt y TMDB)
- **Trakt, Client ID:** el de la app «NotFlix» de Trakt va por defecto en la compilación del móvil (`composeApp/build.gradle.kts`, al generar `TraktConfig`). Si `mobile/local.properties` trae otro `TRAKT_CLIENT_ID`, gana ese (igual que la tele, que lo lee de sus propiedades). `TRAKT_CLIENT_SECRET` se queda vacío. **Comprobado en la compilación:** el `TraktConfig` generado lleva el ID de Notflix y el secret vacío (se miró solo si coinciden, sin mostrar valores).
- **Trakt, forma de entrar (diferencia importante):** NuvioMobile entra con «enlace de vuelta + secret» (`nuvio://auth/trakt`). La app «NotFlix» de Trakt **no acepta ningún enlace de vuelta**: probé 11 direcciones (`nuvio://`, `notflix://…`, `http://localhost`, `urn:ietf:wg:oauth:2.0:oob`…) y Trakt responde «invalid redirect uri» a todas. Sí acepta el **código de dispositivo sin secret**, que es lo que usa la tele (`TraktAuthService`): pedir código → abrir `trakt.tv/activate` → la app pregunta cada pocos segundos hasta que se aprueba. Eso es lo que hace ahora el móvil cuando no hay secret (`com/notflix/mobile/trakt/NotflixTraktDevice.kt`), con las mismas respuestas que la tele a cada estado de Trakt (pendiente, caducado, ya usado, denegado, código no válido, ir más despacio +5 s hasta 60 s). Al renovar o cerrar la sesión tampoco se manda secret (como la tele). Con un secret en `local.properties`, el móvil vuelve a la forma de NuvioMobile.
- **Si en la app de Trakt se registra un enlace de vuelta** (p. ej. `notflix://auth/trakt`), se podría entrar con PKCE sin escribir el código; hoy no es posible. Cambiarlo es fácil: `NotflixTraktDevice.active()` decide la forma.
- **Visto en pantalla:** «Conectar Trakt» activo (`f5-15`); al pulsarlo se abre la página de Trakt con el código ya puesto (`f5-16`, se paró en la pantalla de inicio de sesión: entrar es cosa del promotor); al volver, la tarjeta muestra «Ve a trakt.tv/activate e introduce este código:» y el código (`f5-17`); pasados 10 minutos sin aprobar, sale «El código de dispositivo caducó. Empieza de nuevo.» (texto de la tele). **Entrar de verdad con la cuenta: esperando al promotor.**
- **Textos:** los 7 de la tele (`trakt_awaiting_instruction`, `trakt_error_*`) con su traducción de la tele en los 27 idiomas; donde la tele no la tiene (noruego, rumano) salen en inglés, como en la tele; urdu traducido aparte.
- **TMDB:** la clave se lee de `mobile/local.properties` (`TMDB_API_KEY`) al compilar, como ya hacía NuvioMobile (`TmdbConfig`); no está ni en el repositorio ni en el informe. Como la tele (TMDB activado por defecto), con apariencia Notflix **TMDB queda activado por defecto si la compilación tiene clave**; sin clave queda apagado y la app funciona solo con los complementos (es lo que hay ahora: la compilación actual no tiene clave). Si el usuario lo cambia en Ajustes, manda su elección.
- **Similares, «Porque has visto…» y entrar en Trakt con ambas claves: esperando al promotor** (tiene que copiar `TMDB_API_KEY` en `mobile/local.properties` y entrar en Trakt).
- Archivos de Nuvio tocados nuevos: `TraktAuthRepository.kt` (enganches; `onConnectRequested` pasa a `suspend` para pedir el código antes de abrir el navegador; el guardado del token se separa en `saveToken` para usarlo en los dos caminos), `TrackingProviderCards.kt` (texto y código en la tarjeta de Trakt) y `composeApp/build.gradle.kts` (ID por defecto). Van **32**.
- Pruebas: `NotflixTraktDeviceTest` (5) y 1 más en `NotflixTmdbLanguageTest` (sin clave, TMDB apagado). Pruebas de Notflix + TMDB + Trakt de NuvioMobile: 238, 0 fallos (emulador apagado).

### 13.6 Filas del Inicio y colección «Notflix Inicio»
- **Orden como la tele** (`notflixRows`): Continuar viendo → **En emisión esta semana** → Mi lista → primera fila de catálogo → **Porque has visto…** → resto de filas (sin filas de catálogo, «Porque has visto…» va sola).
- **Porque has visto… (ya existía desde el paso 5; ahora con la lógica de la tele, `NotflixPersonalRows.kt`):** el ancla es **lo último que se vio, película o serie, terminado o no** (antes era lo primero de «Continuar viendo»). Fuente de similares: la de Nuvio (Simkl, Trakt o TMDB según Ajustes), que es la misma regla que la tele. Quita el propio título, **lo ya visto** (película vista o serie vista entera; antes quitaba lo «en curso»), repetidos; máximo 20. Los no estrenados ya los quita el detalle de Nuvio si «ocultar no estrenados» está activo. Ancla oculta o por encima del límite de edad: no hay fila. Además se aplican los chips del Inicio del móvil.
- **En emisión esta semana (nuevo, `home/NotflixAiring.kt`, regla `airingThisWeek` de la tele):** próximos episodios de series que sigues, de hoy a hoy + 7 días (hoy entra, el día 8 no) en la zona del teléfono; sin fecha no entra; el más cercano primero, uno por serie, máximo 20. Bajo el póster: «Hoy», «Mañana» o el día de la semana, y el episodio («Hoy · T1 · E2»). Como en la tele, sale de la lista «Próximamente» de Nuvio, que **solo existe con el orden «Separar próximos»** de Continuar viendo. Pulsar abre la ficha. Día de la semana con el idioma de la app (Android: `java.time`; iOS: `NSDateFormatter`, sin compilar).
- **Colección «Notflix Inicio» (nuevo, `home/NotflixHomeCollection.kt`, de `NotflixHomeCollectionPreset/Creator` de la tele):** fila «Crear Notflix Inicio» en Ajustes → Apariencia → Notflix (`f5-18`). Mismo identificador (`notflix-inicio`), las 11 carpetas con los mismos catálogos de Cinemeta (populares, animación, novedades del año, familia, acción, comedia, ciencia ficción, drama, destacadas), fijada arriba, en filas, sin pestaña «Todo». Si ya hay una colección con ese identificador o nombre, no toca nada. **Sin cuenta:** se guarda en el teléfono. **Con cuenta:** baja la lista de la cuenta, añade, sube, y si la subida falla la quita (como la tele). Para saber si la subida fue bien, `CollectionSyncService` ahora devuelve si subió (`pushNow`).
- **Diferencia con la tele:** la bajada previa de Nuvio móvil no avisa si falla (la de la tele sí y entonces no crea). Si fallara, se subiría la lista local, que es lo que Nuvio móvil hace con cualquier cambio de colecciones.
- **Visto en pantalla:** la fila «Crear Notflix Inicio» con su texto y «Con sesión iniciada: la colección se guarda en tu cuenta» (`f5-18`); el Inicio sigue bien. **No pulsada:** Prueba1 tiene sesión y crearía la colección en la cuenta (también la vería la tele). **Esperando al promotor:** ¿la creo en Prueba1 para comprobarla?
- **No visto en pantalla (solo prueba unitaria):** «En emisión esta semana» (la cuenta no usa «Separar próximos» ni tiene series con episodio esta semana) y «Porque has visto…» (sin TMDB ni Trakt no hay similares; **esperando al promotor**, ver 13.5).
- Textos: 24 de la tele (título, 11 carpetas, mensajes de la colección, «En emisión esta semana») con sus traducciones de la tele; urdu traducido aparte.
- Archivos de Nuvio tocados nuevos: `HomeScreen.kt` (ya estaba en la lista; pasa los próximos), `CollectionSyncService.kt` (`pushNow`). Van **33**.
- Pruebas: `NotflixHomeRowsTest` (4) y las de «Porque has visto…» rehechas (2). Notflix + colecciones + Inicio de NuvioMobile: 262, 0 fallos (emulador apagado).

### 13.7 Ficha: logo, Wikipedia, episodio aleatorio y temporada vista
- **Logo del título en vez del texto** (como la tele): si la ficha trae logo, se ve la imagen; sin logo o si no carga, el nombre en texto como antes. **Visto en pantalla** (`f5-19`, también en Breaking Bad `f5-22`).
- **Bloque «Lo que dijo la crítica · Wikipedia»** (`detail/NotflixWikipedia.kt`, `NotflixWikipediaUi.kt`; lector en `fullCommonMain/.../NotflixWikipediaHtml.kt`), portado de la tele (`WikipediaFullRepository`, `WikipediaHtmlParser`, `WikipediaExtractCache`, `WikipediaLabBudget`, `NotflixWikipediaBlock`): solo con identificador IMDb exacto; Wikidata da el artículo; primero Wikipedia en español y luego en inglés; sección de recepción/crítica; se quitan párrafos con citas, taquilla, premios, consenso de terceros; máximo 3 párrafos y 900 caracteres; crédito CC BY-SA 4.0 y «Fuente y atribución» (en el móvil, pantalla propia, no ventana). Mismo agente de usuario, mismos tiempos de caché (3 días encontrado, 15 min ausente, 2 min error) y **el mismo límite de evaluación de la tele: 30 peticiones y 6 títulos por dispositivo, sin reinicio**. Igual que la tele, solo en la compilación «full» (la de Play Store no tiene lector de HTML y no lo ofrece).
- **Interruptor en Ajustes → Apariencia → Notflix: «Extracto de Wikipedia»** (clave `wikipedia_enabled`, por perfil, activado por defecto como la tele) con el texto de la tele que explica las consultas externas.
- **Diferencias con la tele:** las frases completas se cortan por «. ! ? …» (la tele usa las reglas de frases del sistema); los acentos se quitan para comparar títulos de sección solo en letras latinas; la caché va en el almacén de Notflix del perfil (la tele usa archivos).
- **Visto en pantalla:** con «El padrino» sale el bloque en inglés (`f5-20`) y la pantalla de fuente y atribución (`f5-21`). Con «Cadena perpetua» no sale nada: comprobado con la respuesta real de Wikipedia que todos sus párrafos de crítica llevan citas, y la regla de la tele los quita; la tele tampoco lo mostraría. El límite del emulador va por 2 títulos de 6.
- **Temporada vista:** pulsación larga en el selector de temporada → la hoja de Nuvio «Marcar la temporada 1 como vista» (y las anteriores). **Visto en pantalla** (`f5-22`), cerrada sin marcar (cambiaría el progreso de Prueba1).
- **Episodio aleatorio:** botón «Aleatorio» en la fila de acciones de la ficha Notflix (usa el aleatorio de Nuvio; activo, lo para). Como en la tele, solo aparece con el ajuste «Aleatorio» encendido (Ajustes → Diseño → Ficha), **apagado por defecto en los dos**. **No visto:** no lo encendí en Prueba1 sin preguntar. **Esperando al promotor.**
- Textos: 12 de la tele (bloque y ajuste) con sus traducciones; urdu traducido aparte. Los de aleatorio y temporada son los de Nuvio.
- Archivo de Nuvio tocado: `MetaDetailsScreen.kt` (ya en la lista; pasa aleatorio y temporada). Siguen **33**.
- Pruebas: `NotflixWikipediaTest` (5, comunes) y `NotflixWikipediaHtmlTest` (3, compilación full). Notflix + detalle de NuvioMobile: 226, 0 fallos (emulador apagado).

### 13.8 Reproducción: revisión frente a la tele
Las cuatro funciones vienen de Nuvio en los dos lados; comparado código y valores por defecto (tele: `PlayerSettingsDataStore`; móvil: `PlayerSettingsRepository`).

| Función | Tele | Móvil | Qué se ha hecho |
|---|---|---|---|
| Reutilizar el último enlace | activado, 168 h | **desactivado, 24 h** | Con apariencia Notflix, por defecto como la tele (activado, 168 h) hasta que el usuario elija (`player/NotflixPlaybackDefaults.kt`). Con Nuvio, igual que NuvioMobile. |
| Saltar intro/créditos | botón activado; saltos automáticos vacíos; IntroDB pública sin clave (la tele permite poner otra dirección en su página de claves) | botón activado; saltos automáticos vacíos (salvo el antiguo «saltar créditos de películas»); IntroDB con clave opcional en Ajustes; AniSkip/Anime-skip en Ajustes | Igual en lo esencial. Diferencia: la página web de claves de la tele no existe en el móvil (anotado, no portado). |
| Siguiente episodio y umbral | porcentaje, 99 %, o 2 min antes del final; reproducción automática del siguiente desactivada | igual (99 %, 2 min, desactivada) | Nada. El «¿Sigues viendo?» de la tele ya se portó en el paso 5. |
| Guía parental en pantalla | activada (`parental_guide_enabled`) | activada (`showParentalGuide`) | Nada. |

- **Visto en pantalla: no** (en el emulador no arranca ninguna fuente de la cuenta: solo torrents sin servicio de depuración; anotado en el paso 4). Revisión de código y valores.
- Archivo de Nuvio tocado nuevo: `PlayerSettingsRepository.kt`. Van **34**.

### 13.9 Calendario de estrenos
- **Portado de la tele** (`CalendarRepository`, `CalendarViewModel`, `NotflixCalendarScreen`, `CalendarNuvioMapping`) a `calendar/NotflixCalendar.kt` y `NotflixCalendarUi.kt`: **Trakt si hay cuenta conectada** (`calendars/my/shows/{hoy}/30`); sin cuenta o si Trakt falla, **los próximos episodios que ya calcula Nuvio** (los mismos que «En emisión esta semana»). Ventana de 30 días (hoy entra, el día 30 no); agrupado por día local; por hora y luego por serie; una fecha sin hora se queda en su día (no pasa al día anterior al oeste de UTC). «Hoy», «Mañana» o «día de la semana, fecha»; hora cuando la hay; «T2:E3 · título». Se quitan títulos ocultos y por encima del límite de edad. Pulsar abre la ficha.
- **Dónde está:** en la tele es una pestaña; en el móvil, una fila **«Calendario» en Mi Notflix** (entre Descargas y Ajustes), para no cambiar las tres pestañas de la maqueta. Pantalla propia, no ventana.
- **Diferencias:** sin TMDB no hay póster para estrenos de Trakt que no estén en las series de Nuvio (la tele lo pide a TMDB); se ve el nombre en su lugar. El error se reintenta tocando el texto.
- **Visto en pantalla:** la pantalla con «De tus series de Notflix» y «No hay estrenos de tus series en los próximos 30 días» (`f5-23`): Prueba1 no tiene Trakt ni próximos episodios. **Con estrenos reales: solo prueba unitaria** (y esperando a Trakt, ver 13.5).
- Textos: 8 de la tele con sus traducciones; urdu aparte. Ningún archivo de Nuvio nuevo (siguen **34**).
- Pruebas: `NotflixCalendarTest` (3). Notflix: 170, 0 fallos (emulador apagado).

### 13.10 Novedades y actualizador
- **Actualizador (regla M54 de la tele, `updater/NotflixUpdateSource.kt`):** el móvil consultaba siempre `NuvioMedia/NuvioMobile`. Ahora: si la compilación trae el repositorio público de Notflix, **siempre consulta ese**; si no lo trae, con apariencia Notflix **no consulta nada** y con apariencia Nuvio sigue con el de NuvioMobile (igual que la tele con NuvioTV). El repositorio se pone al compilar con la propiedad de Gradle `notflixGithubOwner`/`notflixGithubRepo` o las variables `NOTFLIX_GITHUB_OWNER`/`NOTFLIX_GITHUB_REPO` (mismos nombres que la tele), **nunca** desde `local.properties`. Hoy está vacío, como en la tele: **esperando al promotor** (cuando exista el repositorio público de Notflix).
- **Pantalla «Novedades» (regla M58 de la tele, `updater/NotflixWhatsNew.kt`):** una vez por versión tras actualizar, desde el Inicio Notflix; una instalación nueva solo guarda su versión; se guarda en la clave de la tele `notflix_whats_new_version_code` (por dispositivo). En el móvil es pantalla propia, no panel. Lista: las 5 novedades de la tele que el móvil también tiene (prioridad por idioma, títulos en el idioma de la app, traducciones, ajustes en listas, Trakt con código), con las traducciones de la tele; urdu aparte. Para cada versión nueva hay que cambiar la lista (`notflix_whats_new.xml`, script descrito aquí: elige los elementos de la lista de la tele por posición).
- **Visto en pantalla:** «Novedades de Notflix» con versión y lista (`f5-24`); «Entendido» vuelve al Inicio; al reabrir no sale otra vez. **Corregido al verlo:** el título salía con «'».
- **Actualizador: solo prueba unitaria** (en la compilación de depuración no busca actualizaciones).
- Archivos de Nuvio tocados nuevos: `AppUpdaterRepository.kt` (y `composeApp/build.gradle.kts`, ya en la lista). Van **35**.
- Pruebas: `NotflixUpdaterTest` (3). Notflix + actualizador de NuvioMobile: 193, 0 fallos (emulador apagado).

### 13.11 Cierre del paso 10
**Corregido en el cierre (10.2):** al repetir la prueba del tráiler, YouTube sí dejó reproducir «El padrino» (tráiler en español primero, como pide la regla de idioma): **visto reproduciéndose a pantalla completa** (`f5-25`). En horizontal, a la izquierda del vídeo se veía la ficha de detrás: el diálogo de pantalla completa de NuvioMobile no tiene fondo. Con apariencia Notflix ahora es negro y cubre también el hueco de la cámara (`player/NotflixCutout.android.kt`; enganche en `PlayerPlatformEffects.android.kt`). **Visto** (`f5-26`, toda la pantalla negra); en esa segunda prueba YouTube volvió a negar el vídeo (fuera de la app). Archivos de Nuvio tocados: **36**.

| Punto | Estado | Motivo / capturas |
|---|---|---|
| 10.0 Pantallas, no ventanas | hecho y visto en pantalla | 13.0; `f5-01`…`f5-04` |
| 10.1 Ocultos con pósteres | hecho y visto en pantalla | vertical `f5-05`, horizontal `f5-06`, vacío `f5-07` |
| 10.2 Tráiler a pantalla completa | hecho y visto en pantalla | horizontal reproduciendo `f5-25`, fondo negro `f5-26`, sin vídeo `f5-08`; vuelta a la ficha en vertical `f5-09`. El reproductor siempre gira a horizontal |
| 10.3 Cartel rotatorio | hecho y visto en pantalla | vertical `f5-10`, `f5-11`; horizontal `f5-12` |
| 10.4 Idiomas | hecho y visto en pantalla (27 idiomas) | árabe `f5-13`, `f5-14`. Los 12 que faltan: el promotor dijo «Dejarlos para otra fase» |
| 10.5 Claves Trakt y TMDB | hecho; inicio de sesión visto hasta Trakt | `f5-15`…`f5-17`. **Pendiente (promotor):** entrar en Trakt con la cuenta; copiar `TMDB_API_KEY` en `mobile/local.properties` y comprobar Similares y «Porque has visto…» |
| 10.6 Filas del Inicio y colección | hecho; fila de ajustes vista; filas solo prueba unitaria | `f5-18`. **Pendiente (promotor):** ¿crear «Notflix Inicio» en Prueba1? (sube a la cuenta). Las filas necesitan datos (Trakt/TMDB, «Separar próximos») |
| 10.7 Ficha | logo, Wikipedia y temporada vista: vistos; aleatorio: pendiente | `f5-19`…`f5-22`. **Pendiente (promotor):** encender «Aleatorio» en Prueba1 para ver el botón |
| 10.8 Reproducción | revisado (código y valores) | tabla 13.8; no hay fuente que arranque en el emulador |
| 10.9 Calendario | hecho y visto (vacío); con estrenos solo prueba unitaria | `f5-23` |
| 10.10 Novedades y actualizador | novedades vistas; actualizador solo prueba unitaria | `f5-24`. **Pendiente (promotor):** repositorio público de Notflix para el actualizador |

- **Pruebas finales** (emulador apagado): **2.276 pruebas, 8 fallos**, los 8 conocidos de NuvioMobile (`AndroidDownloadLifecycleTest` 4, `DownloadSubtitlesTest` 2, `SubtitleFontImportTest` 1, `WatchProgressIdentityTest` 1). De Notflix: 147. La compilación Play Store (`compileAndroidMain` con `playstore`) también compila.
- Emulador `Notflix_Test` apagado al terminar. El de la tele no se ha tocado. Ningún secreto en commits ni informe (el ID de Trakt es público y lo dio el promotor).
- **Gasto de Wikipedia en el emulador:** 2 títulos de 6 (regla de la tele, no se reinicia).

### 13.12 Comprobaciones autorizadas por el promotor (17-11-2026)
El promotor dijo «Sí a los dos»: crear «Notflix Inicio» en Prueba1 y encender «Aleatorio».
- **«Notflix Inicio» creada en Prueba1:** «Creada y sincronizada con tu cuenta» (subida a la cuenta: la tele también la verá).
- **Fallo encontrado y corregido:** el Inicio Notflix del móvil solo cogía filas de catálogo y tiraba las colecciones, así que la colección no se veía. Ahora las colecciones van en su sitio del Inicio, como en la tele, como fila de carpetas (portada, emoji o nombre) que abren la carpeta de Nuvio; con un chip de tipo o género activo solo quedan las filas de catálogo. Enganche en `HomeScreen.kt` (ya en la lista). **Visto en pantalla** (`f5-27`).
- **Las carpetas salen vacías** (`f5-28`): la plantilla de la tele usa el complemento Cinemeta (`com.linvo.cinemeta`) y Prueba1 solo tiene AIOMetadata, Nuvio Catalog Addon y Torrentio. En la tele, con esta cuenta, pasará lo mismo. No he instalado nada. **Esperando al promotor.**
- **«Aleatorio» encendido en Prueba1** (Ajustes → Diseño → Ficha). **Visto:** el botón «Aleatorio» en la ficha de Breaking Bad y, al pulsarlo, la hoja de Nuvio «Episodios sin ver / Todos los episodios» (`f5-29`), cerrada sin elegir. Se queda encendido.
- Pruebas: Notflix + Inicio + colecciones de NuvioMobile: 276, 0 fallos (emulador apagado). Emulador apagado.

### 13.13 «Notflix Inicio» como filas propias y Cinemeta (17-11-2026)
El promotor: «Instálalo… las colecciones de populares, series, etc. se deben ver como sus líneas independientes, no como carteles en los que entrar… y lo de NOTFLIX Home no se debería ver».
- **Cinemeta instalado en Prueba1** (Ajustes → Complementos → `https://v3-cinemeta.strem.io/manifest.json`, «validado y añadido»). Los complementos van con la cuenta: también lo tendrá la tele.
- **«Notflix Inicio» se abre en filas, como en la tele** (`NotflixCollectionRows` de la tele: una fila por carpeta, sin cabecera de colección, máximo 16 filas y 40 títulos): en el sitio de la colección del Inicio salen «Películas populares», «Series populares», «Películas de animación», «Novedades», «Familia», «Acción», «Comedia», «Ciencia ficción», «Series de drama», «Destacadas», cada una con sus títulos; el título «Notflix Home» ya no sale. Cada fila carga el catálogo de su carpeta como la pantalla de carpeta de Nuvio (`NotflixHomeCollection.loadFolder`), pasa por ocultos, edad y chips, quita no estrenados si el ajuste lo pide, y su «›» abre la carpeta. Una carpeta que no da nada no muestra fila. Las demás colecciones siguen como fila de carpetas (igual que la tele).
- **Visto en pantalla:** las filas con sus títulos y sin cabecera (`f5-30`); «›» de «Películas populares» abre la carpeta con títulos.
- Pruebas: Notflix + Inicio + colecciones de NuvioMobile: 276, 0 fallos (emulador apagado). Emulador apagado.

## 14. M1 — revisión general y correcciones locales (17–18-11-2026)

| Campo | Valor |
|---|---|
| Ejecutor | Sol |
| Fecha | 17–18-11-2026 |
| Encargo | M1, revisión general del móvil, autorizada por «móvil sí» |
| Estado | Candidata local entregada; pendiente de revisión/promotor y dispositivo. Sin commit ni push |
| Base | `movil/notflix-mobile`, `7b28a7440`; NuvioMobile fijo, importación `f94f701` |

### 14.1 Entorno y alcance

Worktree independiente `C:\Users\Usuario\Desktop\Notflix\code\Notflix-mobile`; cambios exclusivamente dentro de `mobile/`. El árbol de la tele se conserva en su carpeta y no se compila, instala ni controla para M1. No se ha arrancado el emulador del móvil, usado la cuenta real, reproducido contenido ni cambiado progreso. No se han añadido dependencias.

Este worktree empieza sin configuración privada. Se ha creado un archivo local vacío e ignorado para que el generador existente pueda compilar, sin abrir ni copiar los archivos de configuración de otros árboles. El APK obtenido aquí no acredita acceso a Supabase o TMDB y no debe sustituir la instalación con la cuenta del promotor para probar esas funciones.

Revisión por código: capa `com/notflix/mobile` de las plataformas Android/iOS, lector Full de Wikipedia y los 36 archivos originales modificados respecto a la importación. Se revisan sus llamadores, los repositorios de Nuvio que reutilizan, la reconstrucción de páginas y las operaciones suspendidas. Las reglas de prioridad y la tabla de idiomas de audio son iguales a las de la tele, salvo el paquete Kotlin. Las fechas, el presupuesto de Wikipedia y las políticas de reproducción se contrastan con la implementación de la tele, en lectura.

### 14.2 Hallazgos y solución

- **Edad:** un tipo incorrecto de preferencias podía convertir el límite en «sin límite». Ahora falla de forma conservadora a TP, como indica la política existente.
- **Trakt:** las respuestas de código, aprobación y nombre podían llegar después de cambiar de perfil o retirar la sesión. Se reutiliza la generación de perfil y se identifica cada intento de código; los trabajos se retiran al cambiar de contexto. Las respuestas tardías no publican ni guardan en otro perfil. La conexión normal sigue cubierta con un transporte simulado.
- **Crear Notflix Inicio:** un fallo al descargar las colecciones de la cuenta se ocultaba y permitía subir una lista local incompleta. La descarga devuelve éxito/fallo; el creador se detiene ante errores o datos malformados. Un fallo de subida solo deshace su inserción intacta en el mismo contexto; conserva las ediciones realizadas durante la espera y las colecciones de otro perfil. No se crea otro almacén ni protocolo de sincronización.
- **Editores:** los borradores de prioridad y botones se conservan junto con el estado de la pantalla abierta al reconstruir las columnas de Ajustes. Se guardan al volver únicamente en su perfil original; se descartan al cambiar de perfil, cuenta o apariencia. Se mantiene la decisión de guardar al volver.
- **Navegación:** los enganches liberan sus acciones al salir de su composición, comprobando que no sean acciones publicadas por un anfitrión posterior.
- **Inicio vacío:** las colecciones, próximos y recomendaciones también cuentan como contenido. Se respetan los filtros que excluyen las colecciones genéricas.
- **Datos publicados por Inicio:** «Mi Notflix» y el calendario solo leen los datos y acciones del contexto que los publicó. Cambiar de perfil/cuenta los invalida; salir del anfitrión de navegación libera esas referencias. Se reutilizan los dos estados existentes, sin otro repositorio de progreso o calendario.
- **Reproducción:** el contador de «¿Sigues viendo?» espera a una instantánea de reproducción de la fuente y episodio elegidos. Una petición fallida o una instantánea de la fuente anterior no suma; las publicaciones repetidas no duplican el conteo y una selección manual lo reinicia.
- **Valores automáticos:** cambiar apariencia actualiza los valores no elegidos explícitamente; Nuvio conserva sus valores originales. TMDB sigue el idioma de la app mientras no haya una elección guardada. No se escriben valores inferidos en preferencias.
- **Calendario y Wikipedia:** se rechazan fechas civiles imposibles y presupuestos desconocidos o corruptos; un tiempo de espera remoto muy grande no desborda el contador. La reserva de cuota debe guardarse con `commit()` fuera del hilo principal antes de enviar una petición; si falla, no se envía. Las pruebas usan preferencias de Robolectric y un transporte interceptado, no el presupuesto del dispositivo. El análisis de Wikipedia se desplaza fuera del hilo de interfaz. iOS conserva el lector no disponible que ya tenía; su reserva durable devuelve fallo de forma conservadora hasta verificarse en M6.
- **Cancelación:** las cargas de similares, el Play del banner, las filas de colección y el bloque Wikipedia conservan la cancelación; los productores vacían el resultado anterior al iniciar otra carga. El trabajo y el estado ocupado del banner pertenecen al contexto de perfil/cuenta; cambiarlo deja responder al perfil nuevo mientras termina el transporte antiguo. La respuesta antigua no puede navegar. Esto cancela el trabajo de interfaz; no afirma que un transporte bloqueante aborte físicamente su petición.

### 14.3 Comprobaciones registradas hasta ahora

Todos los comandos Gradle se ejecutan desde `mobile/` con `--offline --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process' '-Pnuvio.android.distribution=full'`.

| Ejecución | Resultado real leído de XML |
|---|---|
| Base: `:composeApp:testAndroidHostTest :androidApp:assembleFullDebug` | 2.276 pruebas, 8 fallos, 0 errores, 0 omitidas; la tarea de APK posterior no se ejecutó al fallar las pruebas |
| Reproducción inicial, seis clases nuevas/extendidas | 15 pruebas, 11 fallos esperados que reproducen los problemas; 0 errores |
| `:composeApp:testAndroidHostTest --tests 'com.notflix.mobile.*'`, segunda pasada | 198 pruebas, 5 fallos pendientes reproducidos; Trakt, colecciones, edad y reconstrucción pasan |
| Mismo comando, tercera pasada | 202 pruebas, 5 fallos: tres reproducciones nuevas (dos de aislamiento y una de escritura de cuota) y dos fallos de visibilidad por datos compartidos entre pruebas; se añade limpieza del estado publicado |
| Mismo comando, cuarta pasada | 205 pruebas, 1 fallo que reproduce seleccionar explícitamente el idioma que coincide con el automático; los demás casos pasan |
| `:androidApp:assembleFullDebug :composeApp:testAndroidHostTest`, primera batería completa corregida | APK generado; 2.305 pruebas en 332 suites, 8 fallos, 0 errores, 0 omitidas; 205 pruebas Notflix correctas. Los ocho nombres de casos fallidos coinciden exactamente con la base |
| `:androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixHeroRequestLifetimeTest'` | 1 prueba, 1 fallo que reproduce el bloqueo del Play nuevo mientras espera la ficha del perfil anterior; HTTP interceptado, sin reproducción |
| `:androidApp:assembleFullDebug :composeApp:testAndroidHostTest`, comprobación final tras corregir el banner | **APK generado; 2.306 pruebas en 333 suites, 8 fallos, 0 errores y 0 omitidas. Las 206 pruebas del paquete Notflix pasan, incluidas las 30 añadidas respecto a la base.** Los ocho casos fallidos coinciden exactamente con la base |

La orden final termina con salida **1 por los ocho fallos previos**; no se presenta como batería completa verde. Pasan `:composeApp:compileAndroidMain`, `:androidApp:compileFullDebugKotlin`, `:composeApp:compileAndroidHostTest` y `:androidApp:assembleFullDebug`. Comprobación de nombres de fallos contra la base: **0 diferencias**. El último caso del banner pasa también después de liberar la respuesta antigua con el perfil nuevo aún en pantalla.

APK local: `androidApp/build/outputs/apk/full/debug/androidApp-full-debug.apk`; `com.notflix.mobile.debug`, variante `fullDebug`, versión base `0.6.13`/156, 160.452.915 bytes, generado el 18-11-2026 a las 08:10:35 (Europe/Madrid). SHA-256: `934812A7542AED5807F794A72FBDF8C7EDB68BA52857E9CE83392EA9C2826C40`. No se instala ni se publica.

Evidencia final: `final-confirmed.log`, carpeta `final-xml` y `summary.json` en el directorio local de evidencia indicado abajo. El resumen incluye las cifras, los ocho nombres de casos y el hash del APK. Las pasadas anteriores se conservan por separado. `git diff --check` pasa; no cambian dependencias, versiones de herramientas, recursos traducibles ni archivos fuera de `mobile/` en este worktree.

Los XML de base contienen **176 pruebas del paquete `com.notflix.mobile`**, todas correctas. La cifra histórica de 147 en el traspaso no coincide con esta base y no se reutiliza para calcular el resultado actual. Los ocho fallos de base son cuatro en `AndroidDownloadLifecycleTest`, dos en `DownloadSubtitlesTest`, uno en `SubtitleFontImportTest` y uno en `WatchProgressIdentityTest`.

Durante la preparación hubo incidencias de compilación en pruebas nuevas (importación de `assertExists`, extensión `activePlaybackKey` y acceso `snapshot` inexistente). Se corrigieron antes de contar cada pasada como prueba de comportamiento. No se cuentan como reproducciones de fallos de la app. Los logs y copias de XML se conservan en `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m1-20261117`.

### 14.4 Archivos tocados

Rutas relativas a `mobile/`; la línea señala la entrada de la parte revisada. La comparación general parte de 36 archivos de Nuvio modificados previamente. M1 añade un enganche en `PlayerScreenRuntimePlaybackActions.kt`: el total acumulado pasa a 37, sin actualizar NuvioMobile.

| Parte | Archivo:línea |
|---|---|
| Edad | `composeApp/src/commonMain/kotlin/com/notflix/mobile/age/NotflixAgeGate.kt:97` |
| Apariencia y valores automáticos | `composeApp/src/commonMain/kotlin/com/notflix/mobile/appearance/NotflixAppearance.kt:51` |
| Contexto de pantallas | `composeApp/src/commonMain/kotlin/com/notflix/mobile/appearance/NotflixTheme.kt:205` |
| Calendario y estado publicado | `composeApp/src/commonMain/kotlin/com/notflix/mobile/calendar/NotflixCalendar.kt:43` |
| Calendario, carga por perfil | `composeApp/src/commonMain/kotlin/com/notflix/mobile/calendar/NotflixCalendarUi.kt:74` |
| Wikipedia, cuota y espera | `composeApp/src/commonMain/kotlin/com/notflix/mobile/detail/NotflixWikipedia.kt:162` |
| Wikipedia, carga y ajuste por perfil | `composeApp/src/commonMain/kotlin/com/notflix/mobile/detail/NotflixWikipediaUi.kt:48` |
| Inicio, publicación, vacío y cancelación | `composeApp/src/commonMain/kotlin/com/notflix/mobile/home/NotflixHome.kt:140` |
| Colección de Inicio | `composeApp/src/commonMain/kotlin/com/notflix/mobile/home/NotflixHomeCollection.kt:113` |
| Mi Notflix y acciones publicadas | `composeApp/src/commonMain/kotlin/com/notflix/mobile/library/NotflixMyNotflix.kt:90` |
| Ajustes personales por perfil | `composeApp/src/commonMain/kotlin/com/notflix/mobile/personal/NotflixPersonalSettings.kt:30` |
| Borrador de botones | `composeApp/src/commonMain/kotlin/com/notflix/mobile/player/NotflixPlayerUi.kt:147` |
| Borrador y resumen de prioridad | `composeApp/src/commonMain/kotlin/com/notflix/mobile/settings/NotflixPriorityDialog.kt:66` |
| Enganches de navegación | `composeApp/src/commonMain/kotlin/com/notflix/mobile/shell/NotflixActions.kt:20` |
| Ciclo de borradores y pantallas | `composeApp/src/commonMain/kotlin/com/notflix/mobile/shell/NotflixFullScreen.kt:43` |
| Propietario compartido de borradores/resultados | `composeApp/src/commonMain/kotlin/com/notflix/mobile/streams/NotflixProfileContext.kt:7` |
| Contrato de escritura durable | `composeApp/src/commonMain/kotlin/com/notflix/mobile/streams/NotflixStreamPriority.kt:149` |
| Escritura Android en IO | `composeApp/src/androidMain/kotlin/com/notflix/mobile/streams/NotflixProfileStorage.android.kt:28` |
| Reserva conservadora iOS no habilitada | `composeApp/src/iosMain/kotlin/com/notflix/mobile/streams/NotflixProfileStorage.ios.kt:15` |
| Descarga de colecciones y cancelación | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/collection/CollectionSyncService.kt:49` |
| Confirmación del contador | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerScreenRuntimePlaybackActions.kt:31` |
| Selección automática/manual de episodio | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerScreenRuntimeSourceActions.kt:369` |
| Intención pendiente de episodio | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerScreenRuntimeState.kt:225` |
| Similares al final, cancelación | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerScreenRuntimeUi.kt:873` |
| Valores de reproducción por apariencia | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/player/PlayerSettingsRepository.kt:252` |
| Idioma automático y elección explícita | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/tmdb/TmdbSettingsRepository.kt:31` |
| Propiedad de respuestas Trakt | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/trakt/TraktAuthRepository.kt:373` |
| Pruebas: perfiles de memoria | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/ReviewProfileFixture.kt:11` |
| Pruebas: valores automáticos | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/appearance/NotflixLiveDefaultsTest.kt:24` |
| Pruebas: escritura de cuota y red | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/detail/NotflixWikipediaStorageFailureTest.kt:27` |
| Pruebas: transacción de colección | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/home/NotflixCollectionCreationSafetyTest.kt:39` |
| Pruebas: Inicio con colecciones | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/home/NotflixCollectionOnlyHomeTest.kt:23` |
| Pruebas: Mi Notflix/calendario entre perfiles | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/home/NotflixPublishedHomeIsolationTest.kt:32` |
| Pruebas: banner pendiente y perfil nuevo | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/home/NotflixHeroRequestLifetimeTest.kt:49` |
| Pruebas: contador en el runtime | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/personal/NotflixAutoPlayCounterIntegrationTest.kt:28` |
| Pruebas: desmontaje, reconstrucción y Atrás | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/shell/NotflixScreenLifetimeTest.kt:36` |
| Pruebas: preferencias corruptas | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/streams/NotflixStoredTypesTest.kt:28` |
| Pruebas: Trakt tardío y conexión correcta | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/trakt/NotflixTraktRequestOwnershipTest.kt:35` |
| Pruebas: fechas civiles | `composeApp/src/commonTest/kotlin/com/notflix/mobile/calendar/NotflixCalendarTest.kt:9` |
| Pruebas: cuota corrupta | `composeApp/src/commonTest/kotlin/com/notflix/mobile/detail/NotflixWikipediaTest.kt:9` |

Se actualizan este informe y `mobile/TRASPASO-notflix-mobile.md`. No se cambian textos de recursos ni su orden en M1; los idiomas restantes corresponden a M2.

### 14.5 Límites y decisiones conservadoras

- **Solo pruebas:** Robolectric/Compose, JVM, red interceptada de Trakt/Wikipedia y servidor HTTP de bucle local para colecciones. No son sesiones reales de esos servicios, vídeo real ni mediciones de fluidez/memoria de un teléfono.
- **Capturas históricas inspeccionadas:** `f5-30-notflix-inicio-filas.jpg`, `f5-13-arabic-home.jpg` y `f3-09-home-nuvio.jpg`. Sirven para revisar la dirección visual y RTL. No acreditan el APK de M1 ni un recorrido actual; en `f5-30` falta el contenido visual del banner y debe contrastarse en vivo antes de publicar.
- **Sin probar:** APK final en teléfono/emulador, giro/recreación reales, restauración después de muerte de proceso, entrada real en Trakt, subida de colecciones a una cuenta, reproducción, descargas y métricas en hardware. Los casos de disposición/reconstrucción de pantallas son pruebas Compose sobre JVM.
- El contexto se invalida también ante una actualización del estado de perfil, aunque conserve su número. Se prefiere descartar un borrador pendiente a atribuirlo a otra sesión; no se cambia la política de guardar al volver.
- Una colección editada mientras falla la subida se conserva localmente. El mensaje sigue indicando fallo de la operación; no se afirma que se haya sincronizado.
- iOS no se ha compilado ni ejecutado. El calendario debe contrastarse también al retomar la app después de medianoche. La presentación de compartir en iPad y los encabezados/Atrás con navegación nativa requieren revisión en M6; no se dan por validados por leer el código.
- Los ocho fallos previos de Nuvio se mantienen fuera de estas correcciones. Descargas se revisa en su paso específico; la sincronización propia de Notflix sigue siendo M5. No se añade otro almacén ni se dan por sincronizadas las preferencias propias.

### 14.6 Qué debe mirar la revisión en un dispositivo

1. Abrir prioridad/botones, editar, girar y volver: mismo borrador y guardado al regresar; repetir cambiando de perfil y saliendo/entrando en la app.
2. Conectar Trakt, cancelar y cambiar de perfil durante las esperas: ningún código o usuario aparece en otro perfil. La cuenta y su contraseña las maneja el promotor.
3. Crear la colección con red caída y con una lista ya existente en la cuenta; comprobar conservación y recuperación. Pedir autorización antes de operar sobre la cuenta real.
4. Inicio solo con colecciones, filtros de tipo/género, imagen y rotación del banner; Mi Notflix/calendario al alternar perfiles y tras volver del fondo.
5. Idioma de app y apariencia con valores automáticos y elecciones explícitas, también elegir el valor que ya aparece seleccionado. Contrastar el aspecto Nuvio con su base.
6. Episodio siguiente que no encuentra fuente, que falla al arrancar y que arranca: el contador suma una vez al reproducir. Comprobar selección manual, P2P, descarga local y resolutores externos cuando haya fuentes autorizadas. Preguntar antes de reproducir o cambiar progreso.

**Cierre local:** 27 archivos de producción, 13 de pruebas y los dos documentos de traspaso/informe; revisión del diff y comprobaciones anteriores terminadas. No hay una decisión de producto nueva que bloquee esta candidata M1. La aceptación corresponde al circuito del promotor/Claude; se conserva la reserva de dispositivo y de servicios reales. Commit y push requieren autorización expresa. M2 no se inicia como extensión de M1.

## 15. M2 — idiomas de la tele en el móvil (18-11-2026)

| Campo | Resultado |
|---|---|
| Ejecutor | Sol |
| Fecha | 18-11-2026 |
| Encargo | M2, apartado 6.4 del traspaso general |
| Estado | Candidata local implementada y comprobada; pendiente de revisión y teléfono/iOS |
| Base | `movil/notflix-mobile`, `7b28a7440d`; M1 local conservada |

El promotor pidió «Pues sigue con lo siguiente» tras la entrega de M1 y la observación sobre la batería excesiva de pruebas. Esta autorización inicia M2; no autoriza commit, push, publicación ni M3. No se repite la batería general de 2.306 casos.

### 15.1 Solución e inventario

El móvil tenía **27 variantes** y la tele **38**, contando inglés. Se añaden las doce que faltaban: albanés, bosnio, chino simplificado, chino tradicional, danés, hindi, lituano, serbio latino, esloveno, español latinoamericano, sueco y ucraniano. **Se conserva urdu**, que ya tenía el móvil; quedan **39 variantes y «Idioma del dispositivo»**, sin retirar ninguna elección previa.

Se completan los **194 recursos traducibles propios** (192 cadenas, un plural y una lista de novedades) en las 38 variantes distintas de inglés. Se conservan las traducciones existentes, se reutilizan las de la tele cuando el texto coincide y se traducen los huecos, también en idiomas que ya figuraban en el selector pero tenían textos propios sin traducir. Los nombres de idiomas que faltaban se obtienen del CLDR del JDK instalado. Los textos genéricos usados directamente por la capa Notflix se completan en un suplemento, sin duplicar claves presentes en `strings.xml`. No se introducen nuevas claves inglesas.

Los recursos siguen el orden del inglés y sus marcadores. Los plurales de temporadas incluyen las formas de árabe, hebreo, bosnio/serbio, esloveno, lituano, polaco, ruso, rumano y ucraniano. En árabe, las formas cero/uno/dos pueden expresar el número con palabras, como en los recursos originales de Nuvio; «other» conserva el argumento numérico.

Se reutilizan el enum, selector, almacenamiento y aplicación de idioma existentes. Android e iOS declaran las 39 variantes; Android omitía además bengalí y hebreo. Los códigos antiguos `iw/in/no` mantienen su correspondencia; se admiten `pt_PT`, `zh-Hans/Hant` y `sr`. Las carpetas de serbio latino y español latinoamericano usan los calificadores de escritura/región que ya soporta Compose. Se mantiene el alias indonesio `values-in`; chino dispone también de base y calificadores Hans/Hant para dispositivos sin región.

Con apariencia Nuvio se conservan sus 27 idiomas originales y dispositivo. Si se vuelve a Nuvio con un idioma nuevo seleccionado, se mantiene visible esa elección para poder cambiarla; no se fuerza otro idioma. La duración de un episodio deja de escribir «min» directamente y usa el recurso traducible ya existente. No cambian pantallas, motores, proveedores, almacenes ni dependencias.

### 15.2 Comprobaciones realizadas

Todas las órdenes de Gradle se ejecutan desde `mobile/`, precedidas de `.\gradlew.bat`, con los argumentos comunes:

```text
'-Pnuvio.android.distribution=full' --offline --console=plain --max-workers=1
'-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8'
'-Pkotlin.compiler.execution.strategy=in-process'
```

| Comando / comprobación | Resultado real |
|---|---|
| `:androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixAppLanguageTest'`, antes de implementar | Tres casos fallidos: faltan idiomas, alias y reconocimiento de las nuevas variantes; XML conservados en `red-xml`. |
| `:androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixAppLanguageTest' --tests '*NotflixTranslationsTest'` | **APK generado, nueve casos correctos**: cuatro de selección/alias/RTL/paridad Nuvio y cinco de cobertura/orden/argumentos/duplicados/plurales/metadatos. XML en `green-xml`. |
| `:composeApp:testAndroidHostTest --tests '*NotflixLanguagePickerUiTest'` | **Dos casos correctos**, selección de chino simplificado y conservación de urdu, usando el selector original. XML finales en `picker-xml`. |
| `:androidApp:assembleFullDebug -I C:/Users/Usuario/Desktop/Notflix/.local/mobile-m2-20261118/qa/locale-preview.init.gradle --no-configuration-cache` | APK `com.notflix.mobile.localeqa` generado. Su manifiesto usa `android.app.Application`, sin el arranque de cuentas. Inicialización y actividad temporales fuera del árbol del producto. |
| Comprobación visual ES/EN/AR/ZH | **Vistos los cuatro idiomas** en el editor de prioridades real, en Notflix_Test, Android 14/API 34, 1080×2400; también desplazamiento y texto largo en árabe. PNG y árboles de accesibilidad en `screens`. |
| `:androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixTranslationsTest'`, sin inicialización temporal | **Correcta**, APK normal restaurado y cinco pruebas de recursos correctas, ampliadas a los cuatro alias de carpetas. XML en `final-xml`. Sin actividad ni clases temporales en el APK. Sus archivos internos coinciden con los del APK normal previo a la vista visual. |
| SHA-256 de los cuarenta archivos Kotlin de producción/pruebas de M1 | **Cuarenta iguales, cero diferencias.** Los documentos reciben esta actualización, conservando el informe histórico de M1. |
| `git diff --check` y alcance | Correcto. Cambios de producto únicamente dentro de `mobile/`. M2 añade/modifica 117 rutas de código/recursos/pruebas y actualiza los dos documentos; 109 de esas rutas son recursos. |

**Total M2 leído de XML: 11 casos distintos, 0 fallos, 0 errores, 0 omitidos** (4 de idioma, 5 de recursos y 2 de interfaz). Los cinco casos de recursos de la pasada final sustituyen a su pasada inicial al consolidar; no se cuentan dos veces. La batería general no se ha vuelto a ejecutar. El primer ensayo del selector falló porque la prueba buscaba filas aún no compuestas por LazyColumn; se corrigió el desplazamiento del ensayo, sin cambiar la pantalla para resolverlo. Sus XML se conservan en `picker-first-xml`. Los ocho fallos previos registrados por M1 no se declaran corregidos ni se vuelven a contar como resultado de M2.

APK normal: `androidApp/build/outputs/apk/full/debug/androidApp-full-debug.apk`, `com.notflix.mobile.debug`, `fullDebug`, `0.6.13`/156, **159,147,080 bytes**; SHA-256 `c64ff6cf71dea6662f72eb2490dcd66dbfa01c546714e96eea84aa20a3e22885`. Copia idéntica en `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m2-20261118\androidApp-m2-full-debug.apk`. No se ha instalado sobre `com.notflix.mobile.debug` ni se publica. El APK de M1 se conservó antes de compilar M2, con su hash original verificado.

Evidencias locales: `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m2-20261118`: logs, XML de rojo/verde/selector, inventario, procedencia de traducciones, capturas, verificación de M1 y `summary.json`. Las herramientas temporales de generación/comprobación quedan fuera de Git y no añaden una vía alternativa de ejecución al producto.

### 15.3 Archivos de M2

Rutas relativas a `mobile/`. No incluyen los cuarenta archivos Kotlin pendientes de M1.

| Parte | Archivo:línea |
|---|---|
| Idiomas, códigos y conservación Nuvio | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/AppLanguage.kt:47` |
| Selector existente | `composeApp/src/commonMain/kotlin/com/nuvio/app/features/settings/AppearanceSettingsPage.kt:170` |
| Duración traducible | `composeApp/src/commonMain/kotlin/com/notflix/mobile/detail/NotflixDetail.kt:758` |
| Declaración Android | `composeApp/src/androidMain/res/xml/locale_config.xml:3` |
| Declaración iOS | `iosApp/iosApp/Info.plist:7` |
| Pruebas de códigos, RTL y paridad | `composeApp/src/commonTest/kotlin/com/notflix/mobile/settings/NotflixAppLanguageTest.kt:9` |
| Pruebas de recursos/metadatos | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/settings/NotflixTranslationsTest.kt:13` |
| Recorridos del selector real | `composeApp/src/androidHostTest/kotlin/com/notflix/mobile/settings/NotflixLanguagePickerUiTest.kt:32` |
| Informe y continuidad | Este apartado y `TRASPASO-notflix-mobile.md:6` |

Los recursos modificados/añadidos están bajo `composeApp/src/commonMain/composeResources/`. Cada celda enumera archivo:línea dentro de su carpeta. Los archivos de novedades existentes cuyo contenido ya coincidía se conservan sin cambios.

| Carpeta | Archivos:línea |
|---|---|
| `values-ar` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-b+es+419` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-b+sr+Latn` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-b+zh+Hans` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-b+zh+Hant` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-bg` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-bn` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-bs` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-cs` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-da` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-de` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-el` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-es` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-fr` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-he` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-hi` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-hr` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-hu` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-id` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-in` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-it` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-ja` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-lt` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-nb` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-nl` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-pl` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-pt` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-pt-rBR` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-ro` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-ru` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-sk` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-sl` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-sq` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-sv` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-ta` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-tr` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-uk` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-ur` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-vi` | `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-zh` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-zh-rCN` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |
| `values-zh-rTW` | `notflix_shared_strings.xml:4`, `notflix_strings.xml:4`, `notflix_whats_new.xml:4` |


### 15.4 Evidencia visual y límites

**Visto en pantalla:** `NotflixPriorityDialog` de producción, con el tema real Notflix y los recursos compilados de M2, dentro de un paquete aislado. Español (`es.png`), inglés (`en.png`), árabe (`ar.png`, `ar-bottom.png`) y chino simplificado (`zh-CN.png`). El encabezado y las filas cambian de sentido en árabe, los caracteres aparecen unidos y los textos se ajustan sin cuadrados de sustitución observados. Se ha desplazado la lista árabe hasta la explicación larga de fuentes en caché. Los nombres de idiomas de audio conservan sus nombres nativos, como en el editor original.

La vista usa preferencias vacías de su propio paquete; no inicia la aplicación normal ni sus cuentas. Las primeras capturas de transición no se dan por válidas: se espera a que aparezca el encabezado traducido en el árbol y se captura después. El paquete temporal se desinstaló y Notflix_Test se apagó; la comprobación final de ese serial devuelve «no encontrado». Identificador, versión, primera instalación y última actualización de `com.notflix.mobile.debug` son idénticos antes/después. No se ha abierto la cuenta original ni se certifica su estado autenticado actual.

Esto acredita la representación de esos componentes en Android, **no un recorrido completo de la aplicación normal ni una sesión real de servicios**.

- **Solo pruebas:** lógica de códigos/alias/RTL, recursos y dos recorridos Compose del selector sobre Robolectric. No equivalen a probar todos los idiomas en un teléfono.
- **Sin probar:** iOS (no hay Mac; M6), cierre/muerte del proceso en un teléfono real, servicios de cuentas, sincronización, fuentes y reproducción. No se inicia una reproducción, cambia progreso o cierra sesión.
- La traducción nativa de cada idioma sigue pendiente de revisión lingüística. La cobertura y los marcadores están comprobados automáticamente; eso no certifica la calidad de cada frase.
- M2 completa la capa propia Notflix y sus etiquetas genéricas directas. Las pantallas originales extensas de Nuvio que carecen de traducción en uno de los doce idiomas nuevos pueden conservar su fallback inglés. No se ha traducido por extensión todo NuvioMobile ni se modifica su aspecto.
- No se ha usado la tele ni su ADB. No se han abierto ni copiado configuraciones secretas, actualizado herramientas o añadido dependencias.
- No hay decisión de producto bloqueante. La conservación de urdu y de la elección activa al volver a Nuvio son las opciones conservadoras. M3 sigue requiriendo boceto y decisión del promotor antes de programar.

### 15.5 Qué revisar en un dispositivo

1. Cambiar idioma desde el selector real; salir, volver y recrear la actividad. Comprobar las 39 variantes y dispositivo, incluidos chino tradicional, serbio latino y español latinoamericano.
2. Árabe, hebreo y urdu: dirección de filas, encabezados/Atrás, textos largos, números, plural de temporadas y listas que requieren desplazamiento.
3. Ficha con duración, prioridades, límite de edad/PIN y novedades: sin textos propios que caigan al inglés, sin argumentos visibles ni caracteres sustituidos.
4. Apariencia Nuvio: sus elecciones habituales y su aspecto se conservan; al llegar con un idioma nuevo, la elección sigue visible y es reversible.
5. Revisar iOS después de compilar M6. No dar por comprobado su cambio en caliente o reinicio por compartir recursos con Android.

**Cierre:** implementación, once casos del área, cuatro idiomas vistos y reconstrucción normal completados. Los cuarenta archivos Kotlin de M1 permanecen intactos. Sin commit, push ni publicación. M3 no se empieza en esta entrega.

## 16. M3 — boceto del árbol de Ajustes (18-11-2026)

| Campo | Resultado |
|---|---|
| Ejecutor | Sol |
| Encargo | M3, rediseño de Ajustes como TV M72; primero boceto |
| Estado | Boceto entregado para aprobación. Rediseño de la app sin empezar. |
| Base | `movil/notflix-mobile`, `7b28a7440d`; M1 y M2 locales conservadas |

El promotor pidió «Sigue con el siguiente» y «Continúa» después de M2. Se prepara la fase de diseño de M3. El apartado 6.4 del traspaso general exige **mostrar el árbol y esperar el visto bueno antes de programarlo**. Esta tanda no inicia M4 ni autoriza commit, push o publicación.

### 16.1 Propuesta

Las siete secciones y su orden son los de la tele: **Perfil y cuenta, Reproducción, Subtítulos, Pantalla de inicio, Cuentas conectadas, Complementos y Sistema**. Se han leído el documento completo `AJUSTES-REDISENO-TV.md`, el catálogo real de TV y su prueba, y el modelo y las entradas de Ajustes actuales del móvil.

En móvil se propone una lista de siete entradas y páginas completas para las listas y los grupos. En tableta, menú a la izquierda y contenido a la derecha. Las filas muestran nombre, una ayuda breve y valor a la derecha; lo técnico termina en Opciones avanzadas. Volver conserva la fila y el desplazamiento. Se conserva la búsqueda existente y se propone adaptar sus destinos al árbol.

Lo propio del móvil se sitúa así:

- **Gestos:** Reproducción → Opciones avanzadas → Controles y gestos.
- **Descargas:** Sistema → Descargas, enlazando al mismo `DownloadsRoute` que ya abre Mi Notflix. Su acceso desde Mi Notflix permanece.
- **Historial de búsquedas:** Pantalla de inicio → Opciones avanzadas → Búsqueda; se reutiliza el ajuste actual de búsquedas recientes.
- **Avisos de episodios:** Sistema → Notificaciones, conservando permisos y disponibilidad del dispositivo.

La maqueta reúne los servicios en Cuentas conectadas. AnimeSkip tiene configuración actual; no se inventan campos de IntroDB. No se muestran como nuevas capacidades los controles de intro/tarjetas exclusivos de TV, una clave TMDB incluida en el móvil, sincronización propia ya conectada o un interruptor de solo wifi. La vía de descarga y la política de datos siguen siendo M4; la sincronización propia es M5.

El árbol conserva destinos para las **35 entradas actuales de `SettingsPage`**. Esta es una comprobación de páginas, no el inventario final de cada fila. Antes de ocultar cualquier control se revisarán sus consumidores; se conservan los permisos del móvil, los PIN y las condiciones de plataforma, motor y distribución. La apariencia Nuvio mantiene su presentación y sus datos. No se ha quitado ni ocultado ninguna opción de la app en esta tanda.

Se propone Restablecer al final de cada sección, con confirmación y limitado a sus preferencias. No borra cuentas, claves, perfiles, listas o progreso ni evita el PIN. Su lista exacta de claves y soporte de los almacenes se revisará antes de implementar; no se utilizará un borrado general.

### 16.2 Archivos de diseño

Rutas relativas a `mobile/`. Ninguno de estos archivos se carga como configuración de la aplicación.

| Archivo:línea | Contenido |
|---|---|
| `bocetos/ajustes-m3-arbol.md:1` | Árbol propuesto, mapa de las 35 páginas, límites y plan posterior al visto bueno |
| `bocetos/ajustes-m3-modelo.json:1` | Datos de diseño de la maqueta; estados y valores de ejemplo |
| `bocetos/ajustes-m3.html:1` | Boceto navegable independiente; fuente de marca ya existente, sin dependencias nuevas |
| `bocetos/ajustes-m3-movil.jpg` | Captura del árbol en la vista de móvil a 320 px |
| `bocetos/ajustes-m3-tableta.jpg` | Captura de las siete secciones y Reproducción en tableta a 760 px |
| `TRASPASO-notflix-mobile.md:6` | M3 queda esperando decisión sobre el boceto; histórico M1/M2 conservado |

La versión interactiva mostrada en el chat está en el directorio de visualizaciones de este chat. El archivo independiente y el modelo quedan en `mobile/bocetos/` para continuar sin depender de la conversación. La maqueta muestra ejemplos; no lee una cuenta ni controla una instalación.

### 16.3 Comprobaciones

| Comando / comprobación | Resultado observado |
|---|---|
| `node --check .local/mobile-m3-20261118/prototype-script.js` desde la raíz del proyecto | Sintaxis correcta del guion extraído de la versión final |
| Aserciones contra el enum de `SettingsModels.kt` y el modelo de diseño | **7 secciones, 35 páginas anteriores asignadas, 73 nodos de maqueta alcanzables, 0 ciclos y 40 opciones de idioma —39 variantes y dispositivo—** |
| Navegador, móvil a 320 px y tableta a 760 px | Siete apartados visibles, sin desbordamiento horizontal observado; contenido largo desplazable. Capturas indicadas arriba |
| Elegir un idioma de audio y volver | Se actualiza el valor del boceto; foco devuelto a `audio-languages:0`, comprobado en el DOM y en accesibilidad |
| Buscar «gestos» | Llega a Controles y gestos por su nuevo camino |
| Hashes previos de M1/M2 | Los **157 archivos de código, recursos y pruebas** previos se contrastan al cierre; no se modifican para este boceto |
| Gradle, JVM/Compose de la app, emuladores y ADB | **No ejecutados:** no hay cambios de aplicación. No hay XML nuevos de pruebas de la app ni se reutilizan los once casos de M2 como pruebas de M3 |

Evidencia local: `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m3-20261118`, con `design-checks.json`, el guion comprobado y los hashes de partida. La vista previa se sirvió solo en bucle local, se cerró al acabar y no se publicó.

### 16.4 Qué está y qué falta

- **Visto en pantalla:** la maqueta web de las dos distribuciones, navegación de ejemplo, búsqueda y retorno del foco. No son pantallas Android implementadas ni pruebas de rendimiento.
- **Solo comprobación estática:** cobertura del mapa de páginas, ausencia de ciclos y sintaxis. Los 73 nodos incluyen listas y referencias a pantallas existentes; no son 73 pantallas nuevas de la app.
- **Sin implementar/probar:** adaptación Kotlin de M3, inventario completo de filas, ocultación por consumidor, Restablecer, recreación Android/iOS, regresión Nuvio y rendimiento. La fuente de cuerpo del boceto puede usar la del sistema; no se presenta como comparación de píxeles.
- **Decisión pendiente del promotor:** aprobar o corregir el árbol y las dos distribuciones antes de programar. Esta espera procede de M3 en el traspaso general, no de una necesidad de más pruebas.

Después del visto bueno: completar el inventario por fila y sus consumidores, reutilizar las pantallas/filas/almacenes actuales, adaptar las entradas y la búsqueda, traducir los textos nuevos a las 39 variantes y comprobar solo el área afectada. Deben verificarse Atrás, fila y desplazamiento al volver, giro/recreación, cambios de cuenta/perfil y apariencia Nuvio antes de entregar la implementación.

**Cierre de esta tanda:** boceto disponible para decidir. M1/M2 conservadas. Sin commit, push o publicación; M3 no se da por implementada.


## 17. M3 — implementación de Ajustes (18-11-2026)

| Campo | Resultado |
|---|---|
| Ejecutor | Sol |
| Fecha | 18-11-2026 |
| Encargo | M3: implementar el árbol y las vistas aprobados de Ajustes |
| Base | `movil/notflix-mobile`, `7b28a7440d`; M1/M2 locales conservadas |
| Estado | Candidata local para revisión. Compilación y pruebas del área correctas. |

El promotor aprobó el boceto con «Si, continúa». No se inicia M4. No hay permiso de commit, push o publicación.

### 17.1 Solución

- Un espacio de presentación Notflix con las siete secciones, en el orden aprobado. No se crean almacenes, proveedores ni gestores alternativos. Se reutilizan el controlador de `SettingsScreen`, sus renderizadores y los callbacks externos existentes.
- Los 35 valores actuales de `SettingsPage` tienen destino. Las filas trasladadas llevan una identidad estable y un filtro de presentación; lo habitual queda arriba y lo técnico en Avanzadas. La búsqueda existente sigue esos destinos. Los tráilers reúnen visibilidad, reproducción y uso del módulo TMDB; no se inventa un idioma independiente de tráiler.
- Pantallas completas para elegir valores. Se conservan las explicaciones de las opciones, valores actuales, restricciones de reproductor externo, plataforma, distribución y servicios. Los selectores numéricos conservan valores personalizados y unidades. El tema Nuvio mantiene sus diálogos y controles originales.
- Ruta, desplazamiento, estado de selectores y memoria del foco guardados. Cambio de perfil/cuenta invalida el espacio y sus trabajos. La memoria de foco no es estado observable: mover el foco no reconstruye toda la pantalla.
- Tableta con menú lateral y sección activa; horizontal de poca altura con una sola página. Descargas abre la ruta existente; no se decide M4 ni se añade solo wifi.
- Restablecer confirma una lista explícita. Se excluyen credenciales, perfiles, PIN, títulos ocultos, biblioteca y progreso. El restablecimiento de catálogos mantiene las selecciones de cabecera y las preferencias de Inicio; el restablecimiento original Nuvio conserva su alcance.
- Catorce recursos propios nuevos en 39 variantes y cuatro alias, con orden y marcadores comprobados por la prueba de recursos. Persisten los textos heredados de Nuvio que aún muestran inglés en parte de los idiomas nuevos de M2.

### 17.2 Archivos

Rutas relativas a `mobile/composeApp/src/`, excepto donde se indica otra ubicación.

| Parte | Archivos y líneas principales |
|---|---|
| Árbol, navegación y foco | `commonMain/kotlin/com/notflix/mobile/settings/NotflixSettingsCatalog.kt:34`, `NotflixSettingsWorkspace.kt:91`, `NotflixSettingsRow.kt:27` |
| Reutilización de Ajustes y Descargas | `commonMain/kotlin/com/nuvio/app/features/settings/SettingsScreen.kt:480`, `SettingsComponents.kt:112`, `SettingsSearch.kt:45`, `commonMain/kotlin/com/nuvio/app/SettingsDestinations.kt:69`, `AppShellComponents.kt:175` |
| Selectores y apariencia | `commonMain/kotlin/com/notflix/mobile/shell/NotflixFullScreen.kt:87`, `settings/NotflixAppearanceSetting.kt:53` (bajo `com/notflix/mobile`), `commonMain/kotlin/com/nuvio/app/core/ui/Dialog.kt:57`, `BottomSheet.kt:51`, `features/settings/PlaybackSettingsComponents.kt:78` y `PlaybackSettingsDialogs.kt:37` (bajo `com/nuvio/app`) |
| Filas de catálogos, tráilers y cuentas | `commonMain/kotlin/com/nuvio/app/features/settings/HomescreenSettingsPage.kt:102`, `MetaScreenSettingsPage.kt:140`, `TmdbSettingsPage.kt:77`, `MdbListSettingsPage.kt:57`, `TrackingProviderCards.kt:199`, `TrackingSettingsPage.kt:148` |
| Restablecimiento | `commonMain/kotlin/com/notflix/mobile/settings/NotflixSettingsReset.kt:22`, `commonMain/kotlin/com/nuvio/app/features/home/HomeCatalogSettingsRepository.kt:262` |
| Traducciones | `commonMain/composeResources/values*/notflix_settings_strings.xml:3` (43 archivos) |
| Pruebas | `commonTest/kotlin/com/notflix/mobile/settings/NotflixSettingsCatalogTest.kt:6`, `NotflixSettingsCatalogResetTest.kt:4`, `androidHostTest/kotlin/com/notflix/mobile/settings/NotflixSettingsWorkspaceUiTest.kt:34`, `NotflixSettingsInventoryTest.kt:10`, `NotflixTranslationsTest.kt:12` |

El inventario completo de 101 rutas de producción, recursos y pruebas está en `.local/mobile-m3-20261118/m3-source-paths.json` en la raíz del proyecto. De los 157 archivos de código, recursos y pruebas previos de M1/M2, 154 conservan su hash y tres se amplían en M3: `NotflixFullScreen.kt`, `AppearanceSettingsPage.kt` y `NotflixTranslationsTest.kt`.

### 17.3 Comprobaciones

Comando final en `mobile/`:

```powershell
.\gradlew.bat :androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixSettings*' --tests '*NotflixTranslationsTest' --tests '*NotflixLanguagePickerUiTest' --tests '*NotflixScreenLifetimeTest' '-Pnuvio.android.distribution=full' --offline --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'
```

| Comprobación | Resultado leído de los XML finales |
|---|---:|
| Catálogo, inventario y restablecimiento | 11 correctas |
| Navegación, recreación, foco y controles de Ajustes en Compose | 12 correctas |
| Localización y selector de idioma | 7 correctas |
| Vida de pantallas y borradores | 3 correctas |
| Total | **33 correctas en siete suites**, 0 fallos, 0 errores, 0 omitidas |

La primera ejecución de cierre produjo el APK y detectó un fallo en el escenario de foco que carecía de un control en la segunda pantalla. Se añadió dicho control al escenario y se verificó que retiene el foco al cerrarse el selector inactivo. La ejecución final mantuvo el código de producción y pasó. Gradle compiló `:composeApp:compileAndroidMain`, `:androidApp:compileFullDebugKotlin` y `:composeApp:compileAndroidHostTest`. No se repitió la batería general de 2.306 casos.

APK normal `com.notflix.mobile.debug`, Full Debug `0.6.13`/156, 159.315.932 bytes. SHA-256 `4fe82e2e6db0d3b5e209cc32ef224829174664a81e6471b92cf5099c800dccaa`. El manifiesto normal no contiene la actividad temporal. Copia `androidApp-m3-full-debug.apk` junto a `final-normal.log`, `final-xml/` y `final-summary.json` en `.local/mobile-m3-20261118`.

### 17.4 Evidencia visual y límites

**Visto en pantalla.** En `Notflix_Test` (Android 14, API 34), con el paquete aislado `com.notflix.mobile.settingsqa`, se recorrieron las siete secciones en español y árabe, la selección de idioma de audio y el retorno con el nuevo valor, los dos paneles de tableta, la recreación con el selector abierto, una lista de tamaño de subtítulos y la confirmación y cancelación de Restablecer. Las capturas y los árboles de accesibilidad están en `screens/` dentro de la evidencia local.

**Solo pruebas para el foco.** Compose comprobó el retorno a la fila, la navegación con teclas dentro de la lista y que un selector inactivo no roba foco. En el recorrido final del emulador se vio el regreso a Reproducción, pero el árbol de accesibilidad no identificó ningún control enfocado ni tras Atrás ni tras pulsar Abajo. El foco nativo con teclas queda sin confirmar. Resultado explícito en `delivery-smoke.json`.

**Entorno restituido.** Se desinstaló la app temporal y se apagó el emulador. Coinciden el identificador, versión y fechas de instalación y actualización de `com.notflix.mobile.debug` antes y después.

Las capturas corresponden a una vista aislada de los componentes de producción, sin arranque de cuentas. Otras hojas de esta vista son marcadores: no acreditan autenticación, servicios o el recorrido completo de la aplicación normal. El APK normal no se instala sobre la cuenta del promotor. iOS, teléfono/tableta físicos, reproducción y sincronización real siguen sin probar.

### 17.5 Decisiones conservadoras y revisión pendiente

- Perfil y cuenta no ejecuta Restablecer: todos sus datos son personales o protegidos. No se afloja un límite de edad ni se elimina un PIN. Confirmar si se desea ampliar el restablecimiento mediante los controles de PIN existentes.
- El resto de Restablecer se limita a las preferencias enumeradas en su confirmación; no se deducen borrados o migraciones de fuentes de biblioteca. Confirmar cualquier ampliación de esta lista antes de programarla.
- Se conservan controles heredados de tema, diseño, carteles y ficha cuando no se ha acreditado que todos sus consumidores sean ajenos a Notflix. No se ocultan por una búsqueda superficial.
- La inspección completa de `PlaybackSkipSettings` contradice la conclusión inicial del boceto: existe un campo IntroDB condicionado por el envío de segmentos. Se conserva en configuración avanzada propia; no es una función nueva ni una clave incluida.
- No hay idioma independiente de tráiler: el idioma existente de TMDB afecta al proveedor y permanece en su página. No se duplica la preferencia.
- Validar visualmente con el promotor y revisar antes de M4. Probar las hojas no cubiertas por la vista aislada, permisos, formularios, fuentes y retornos con una cuenta de prueba autorizada. Reproducción, progreso y cierre de sesión necesitan permiso específico.

Referencia técnica: [foco agrupado de Compose](https://developer.android.com/develop/ui/compose/touch-input/focus/focus-group) y [petición de foco](https://developer.android.com/develop/ui/compose/touch-input/focus/request-focus).

## 18. M5 — sincronización móvil y TV (18-11-2026)

| Campo | Resultado |
|---|---|
| Ejecutor | Sol |
| Encargo | M5 según el traspaso general, §6.3 |
| Estado | Cliente local compilado. M5 abierto por integración en tiempo real, claves personalizadas y prueba con dos dispositivos. |
| Orden | M4 aplazado por el promotor |

El móvil lee y escribe `notflix_tv` con los RPC existentes de Nuvio. La sesión activa fija cuenta, servidor y perfil. Los cambios locales esperan 1,5 s, recuperan la copia remota y aplican solo los cambios conocidos. Se conservan campos de TV y extensiones desconocidas. Una respuesta incorrecta no se trata como copia inexistente. El servidor sustituye todo el paquete sin operación de comparación y escritura atómica. Dos escrituras simultáneas aún pueden competir en el servidor.

- `com/notflix/mobile/sync/NotflixSettingsSync.kt` coordina arranque, cambio de perfil, primer dispositivo, regreso a la app, consulta periódica y cancelación al salir. Reutiliza `SyncClientIdentity`. Los errores del RPC no imprimen el paquete.
- `NotflixSettingsWire.kt` traduce los nombres de subtítulos y la preferencia de grupo del siguiente episodio. Mezcla altas y bajas de ocultos por fecha y conserva los títulos antiguos sin fecha.
- `NotflixSettingsLocal.kt` usa los almacenes actuales, aplica apariencia y edad por perfil y conserva sin normalizar el tiempo de espera recibido. La decisión de la fuente sigue en el motor existente con la configuración de prioridades y los identificadores de la TV. Se conservan los botones aunque el móvil no tenga su acción.
- `ProfileSettingsSync.kt` mantiene separada la copia `mobile`. Su bajada conserva los campos compartidos para evitar que una copia anterior revierta la lectura de `notflix_tv`. `LocalAccountDataCleaner` cancela la sincronización y limpia las preferencias, la caché de ocultos y la credencial local de TMDB.
- La sesión Trakt se importa si el token trae un Client ID compatible con el configurado y una fecha más reciente. Una sesión sin token no desconecta otro aparato. Se reutiliza la preferencia de TMDB del móvil y se fecha cada edición. La URL de IntroDB y las credenciales personalizadas de Trakt se preservan en la copia remota. Su uso en el móvil y la paridad completa de claves por dispositivo quedan pendientes.

La TV de referencia tiene un receptor de `profile_settings`, pero no se encontró en el código local el canal que le entrega el aviso. Las lecturas de comienzo, perfil, regreso y consulta periódica quedan conectadas. La entrega en tiempo real sigue pendiente de confirmar con una referencia del servidor.

**Verificación de escritorio.** Full Debug generado, incluida la compilación principal de Android y la compilación de las pruebas. Los XML finales recogen 17 casos correctos en cuatro clases, sin fallos, errores ni omitidas: 4 de la copia compartida, 7 de ocultos, 3 de tipos persistidos y 3 de separación de credenciales. La suite general no se ejecutó.

```powershell
.\gradlew.bat :androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixSettingsWireTest' --tests '*NotflixHiddenTitlesTest' --tests '*NotflixStoredTypesTest' --tests '*ProfileSettingsCredentialPolicyTest' '-Pnuvio.android.distribution=full' --offline --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'
```

Evidencia local en `.local/mobile-m5-20261118/` de la raíz del proyecto. Incluye `final-build.log`, `xml/`, `summary.json` y `androidApp-m5-full-debug.apk` (`com.notflix.mobile.debug`, 0.6.13/156, SHA-256 `3af6a62b141ce8eaf0a377a6b5c6bee83ff24b9ac969d7269def84307a827299`). No se ha instalado el APK ni abierto una sesión. No se validó iOS.

Para el recorrido real se necesitan ambos dispositivos con una cuenta de prueba. Comprobar un cambio en cada sentido, ocultar y mostrar títulos distintos, cambiar edad, conservar botones exclusivos y revisar el cierre de sesión con autorización específica. M4 sigue aplazado. Sin commit ni push.

## 19. M4 — propuesta para Descargas (18-11-2026)

El promotor recuperó M4 y ordenó hacer M6 después. El traspaso general, §6.4, pide decidir una de las tres vías antes de programarla.

El botón de Notflix reutiliza hoy la acción de Play manual o normal. La pantalla de fuentes ya tiene una acción «Descargar archivo». Esa acción puede resolver un enlace mediante un servicio debrid compatible de la cuenta y, si obtiene un archivo HTTP(S), lo pasa al gestor existente. El motor también acepta enlaces directos y rechaza magnets, archivos torrent y manifiestos HLS y DASH que reconoce por URL. El planificador Android admite hoy cualquier red conectada y la sesión iOS permite datos móviles. La política de solo Wi‑Fi requiere intervenir en la transferencia, además del botón.

| Opción | Experiencia | Ventaja y coste |
|---|---|---|
| A. Descarga dedicada con debrid y enlaces directos | Descargar abre una pantalla con fuentes aptas para guardar el archivo. Se puede elegir calidad y ver el tamaño cuando consta. | Aprovecha el gestor y el debrid ya existentes. Requiere distinguir la intención de descarga de la de reproducir. |
| B. Lista de fuentes actual | Se conserva el flujo de Nuvio y se mejora su aspecto y la visibilidad de «Descargar archivo». | Menos cambios. Sigue mezclando las acciones de reproducción y descarga. |
| C. Aplazar el botón | Se oculta la entrada de descarga en la ficha. | Evita un acceso confuso. La ficha pierde la descarga. |

**Recomendación A.** Cada película o episodio abre una lista a pantalla completa que acaba en el gestor actual. Aceptar archivos HTTP(S) aptos, incluidos los que ya entrega un complemento sin debrid. Para torrents, ofrecer solo los que puedan resolverse a un archivo mediante un servicio debrid compatible configurado y disponible en caché. Si el estado de caché no se puede comprobar sin enviar el torrent, excluir esa fuente. Indicar cuando no haya una fuente apta.

**Red y espacio.** Solo Wi‑Fi por defecto durante la transferencia y al reanudar. Si se pierde Wi‑Fi, esperar a recuperarlo. Habilitar el uso de datos móviles mediante una preferencia explícita. Contrastar el tamaño o los bytes restantes con el espacio libre en cuanto se conozcan y gestionar el disco lleno cuando no haya tamaño anunciado. Llevar al gestor si el título o episodio ya está guardado, para evitar borrar la copia existente al tocar de nuevo Descargar. Android ofrece detección explícita del transporte Wi‑Fi. En iOS, desactivar datos móviles en la sesión es una barrera adicional, y su comportamiento quedará por verificar al compilar y probar en iOS. [Android NetworkCapabilities](https://developer.android.com/reference/android/net/NetworkCapabilities#TRANSPORT_WIFI) · [Apple URLSessionConfiguration](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/allowscellularaccess).

**Decisión.** El promotor autorizó la opción A y pidió que el botón lleve a una descarga efectiva. Se agrupan la compilación y las pruebas del área sin abrir un emulador.

### 19.1. Implementación local

En una película, en el episodio activo de una serie o en la fila de un episodio, «Descargar» abre un selector dedicado. Elegir un archivo lo pone en cola y abre el gestor existente. Se conserva un archivo ya guardado, en curso o pausado. El selector admite enlaces HTTP(S) a archivos y fuentes que el servicio debrid configurado haya identificado en su caché y pueda resolver. Muestra el nombre de la fuente y el tamaño si viene informado. Los manifiestos, los torrents sin caché confirmada y los enlaces externos quedan fuera del selector. Se informa si la búsqueda termina sin archivos elegibles.

La elección «Solo Wi-Fi» empieza activada en cada descarga y se guarda con la transferencia. En Android, el trabajo pide una red Wi-Fi desde API 28 y la transferencia restringida se vincula al transporte Wi-Fi, incluidos los subtítulos externos. Si se pierde esa red, se vuelven a programar los bytes pendientes. iOS desactiva los datos móviles tanto para el archivo como para los subtítulos. Si la sesión del archivo pierde la conexión, vuelve a pedir los bytes pendientes y espera conectividad sin datos móviles. El paso a segundo plano en iOS conserva el comportamiento existente de pausar las descargas y reanudarlas desde el gestor. Se comprueba el espacio antes de escribir si se conoce el tamaño y se muestra un aviso al detectar que el disco está lleno. Las tres cadenas propias se añadieron a los 43 recursos de idioma en el orden inglés. [Restricción de WorkManager](https://developer.android.com/reference/androidx/work/Constraints.Builder) · [Configuración de URLSession](https://developer.apple.com/documentation/foundation/urlsessionconfiguration/allowscellularaccess)

| Parte | Archivo y línea |
|---|---|
| Ficha, episodios y acceso al selector | `MetaDetailsScreen.kt:1167`, `NotflixDetail.kt:462`, `DetailsDestinations.kt:98`, `Routes.kt:138`, `StreamDestination.kt:91` |
| Selector, filtrado y envío al gestor | `NotflixDownloadSources.kt:57`, `NotflixDownloadPolicy.kt:7` |
| Conservación de archivos y política persistente | `DownloadsRepository.kt:113`, `DownloadsModels.kt:55`, `DownloadsScreen.kt:519` |
| Red, espacio y respuestas HTTP en Android | `AndroidDownloadScheduler.kt:93`, `DownloadsTransferWorker.kt:28`, `AndroidDownloadTransfer.kt:57` |
| Red, espacio y subtítulos en iOS | `DownloadsPlatformDownloader.ios.kt:69`, `DownloadSubtitles.kt:24`, `AddonSubtitleLoader.kt:111` |
| Textos | `composeResources/values*/notflix_strings.xml`, a continuación de `notflix_detail_download_episode` |

**APK Full Debug.** Rama `movil/notflix-mobile`, base `7b28a7440` más árbol local. Paquete `com.notflix.mobile.debug`, versión `0.6.13`/156, 161.112.487 bytes. SHA-256 `D653795D111B442D0A27A866B2431CB86D0CA0C4C2F5D43482EDFF4BCFA97677`.

### 19.2. Comprobación

```powershell
.\gradlew.bat :androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixDownloadPolicyTest' --tests '*AndroidDownloadTransferTest' --tests '*DownloadsTransferWorkerTest' --tests '*DownloadSubtitlesTest' --tests '*NotflixTranslationsTest' '-Pnuvio.android.distribution=full' --offline --no-daemon --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'
```

**Solo pruebas.** `:androidApp:assembleFullDebug` y `:composeApp:compileAndroidHostTest` completaron. Los XML de la misma ejecución recogen **24 aprobadas de 26**, cero errores y cero omitidas.

| Suite | Aprobadas | Fallos |
|---|---:|---:|
| `NotflixDownloadPolicyTest` | 3 | 0 |
| `AndroidDownloadTransferTest` | 9 | 0 |
| `DownloadsTransferWorkerTest` | 4 | 0 |
| `DownloadSubtitlesTest` | 3 | 2 |
| `NotflixTranslationsTest` | 5 | 0 |

La transferencia local comprueba escritura de bytes, reanudación, rechazo de un manifiesto y falta de espacio antes de tocar un archivo parcial. La prueba de red verifica la restricción del trabajo en API 34 y que sin una red elegible no se envía ninguna petición ni se consume un reintento. Gradle termina con salida 1 por los mismos casos de subtítulos de la base medida antes de M1, comprobados por nombre, mensaje y línea contra su XML: `backgroundDownloadSavesAddonAndStreamSubtitlesBeforeVideo` y `externalPlayersReceiveReadableLocalSubtitlesWithoutAddonRequests`. Se conservan los cinco XML, el APK y los registros en `.local/mobile-m4-20261118/`.

**Visto en pantalla:** sin comprobación visual. **Sin probar:** recorrido completo en teléfono, cambio de red real, fuente debrid autenticada, reutilización de un enlace firmado caducado y compilación e instalación iOS. M6 sigue pendiente.

**Para revisar en el teléfono.** Confirmar una película y un episodio, comprobar una descarga sin Wi-Fi y el retorno a Wi-Fi, revisar una copia ya guardada y volver a la ficha con Atrás. Verificar que la acción de reproducción habitual sigue abriendo sus fuentes. En iOS, comprobar además la reanudación al volver al primer plano y la restricción de datos móviles.

## 20. M8 — revisión del promotor (19-11-2026)

El promotor adelanta M8 y reserva la compilación de iPhone para después de aprobar la app. La descarga dedicada de M4 ya estaba implementada y se conserva. El alcance de TV en esta revisión es la fila «Para ti», incluida la sugerencia inicial de Buscar que usa el mismo origen.

| Parte | Cambio y archivo |
|---|---|
| Marca | Nombre visible «Иotflix», marca propia en icono y arranque, pie de Ajustes con «DaoeZ» y enlace al repositorio. `androidApp/src/main/res/values/notflix_app.xml`, `ic_notflix_launcher.xml`, `values-v31/themes.xml`, `iosApp/iosApp/Info.plist`, `AboutSettingsPage.kt`. |
| Ajustes | Al volver de otra pestaña se abre el índice general. La lista de idiomas de reproducción automática se abre como selector vertical. Diseño concentra idioma, tamaño de portadas, puntuaciones y tráileres. El móvil aplica la apariencia Notflix. `NotflixSettingsWorkspace.kt`, `NotflixPriorityDialog.kt`, `NotflixSettingsCatalog.kt`, `NotflixPosterSettings.kt`. |
| Servicios | «Trakt» se mantiene en español. MDBList ofrece acceso a clave, cuenta y puntuaciones en su sección. El generador móvil puede reutilizar los identificadores públicos de Simkl y Premiumize de la configuración local de TV cuando el móvil carece de ellos. `values-es/strings.xml`, `NotflixSettingsCatalog.kt`, `composeApp/build.gradle.kts`. |
| Inicio | Avatares redondos, firma «ИOTFLIX · PELÍCULA/SERIE» en el carrusel, géneros en español e inglés agrupados por su clave, y portadas con tamaño compacto, estándar o grande. La puntuación de Inicio tiene un interruptor separado. `NotflixTheme.kt`, `NotflixHome.kt`, `NotflixHomeGenres.kt`. |
| Portadas y tráileres | Se busca la portada en el idioma de la app cuando TMDB y sus imágenes están habilitados. Ante falta de coincidencia se conserva la portada disponible. El tráiler insertado rellena el marco y el resultado de resolver una fuente se reutiliza durante cinco minutos. La primera carga depende del proveedor. `TmdbImages.kt`, `TmdbMetadataService.kt`, `TrailerPlayerPopup.kt`, `TrailerPlaybackResolver.kt`. |
| «Para ti» | Se reúnen recomendaciones de películas vistas de distintas etapas, se priorizan las coincidencias entre fuentes y se excluyen los títulos ya vistos y los ocultos. Se consultan hasta seis películas repartidas a lo largo del historial y dos a la vez para limitar el coste. El filtrado por perfil se conserva. `NotflixHomeRules.kt`, `NotflixHome.kt`, TV `NotflixPersonalRows.kt`, `HomeScreen.kt` y `SearchScreen.kt`. |

**Límites constatados.** La configuración generada en esta máquina carece de identificadores de Simkl y Premiumize. El código de conexión y el acceso a MDBList quedan pendientes de comprobar con cuentas reales. Las portadas externas pueden seguir en el idioma del complemento si TMDB no ofrece una. iOS queda para M6. [Configuración de la pantalla de arranque de Apple](https://developer.apple.com/documentation/bundleresources/information-property-list/uilaunchscreen)

### 20.1. Evidencia de revisión

**Android móvil.** `:androidApp:assembleFullDebug` completó. El APK de revisión pesa 162.161.568 bytes. El SDK confirmó el nombre visible «Иotflix Debug», paquete `com.notflix.mobile.debug`, versión `0.6.13`/156. SHA-256 `4836857527526FDF007E0160AEF84DB6F4CFBDC9BA78E0B925AC46B7205BFB91`.

- `:composeApp:testAndroidHostTest --tests '*NotflixReviewHomeTest' --tests '*NotflixSettingsCatalogTest' --tests '*NotflixSettingsWorkspaceUiTest' --tests '*NotflixTranslationsTest' --tests '*TmdbImagesTest'`. Los XML registran 35 pruebas correctas. Incluyen la vuelta al índice general de Ajustes, afinidad entre varias referencias del historial y la categoría Historia en ambos idiomas.
- El empaquetado final, con el nombre corregido también en depuración, ejecutó `:composeApp:testAndroidHostTest --tests '*NotflixSettingsInventoryTest'`. Su XML registra una prueba correcta.
- Las órdenes de móvil usaron `-Pnuvio.android.distribution=full`. Todas las órdenes usaron `--offline --no-daemon --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8' -Pkotlin.compiler.execution.strategy=in-process`.

**TV.** Completaron `:app:compileFullDebugKotlin`, `:app:compileFullDebugAndroidTestKotlin` y `:app:testFullDebugUnitTest --tests '*NotflixPersonalRowsTest' --tests '*NotflixRecommendationsProfileTest'`. Los dos XML registran siete pruebas correctas. En las ocho suites de móvil y TV hubo cero fallos, errores u omitidas. APK, XML y registros de las órdenes en `.local/mobile-m8-20261119/`.

**Visto en pantalla:** revisado el recurso gráfico de la marca. **Solo pruebas:** resultados anteriores y comprobación del nombre dentro del APK. **Sin probar:** recorridos completos en móvil o TV, cuentas de los tres servicios, cambio real de idioma de las portadas, tiempo de arranque del tráiler, descarga de M4 con fuentes reales e instalación o compilación iOS. M6 espera el visto bueno del promotor.

### 20.2. Identidad copiada de la TV

Por indicación del promotor, el móvil usa la etiqueta «NotFlix» de `code/NuvioTV/app/src/main/res/values/strings.xml`. El icono Android, la marca de arranque y la miniatura de Ajustes copian el PNG de `mipmap-xxxhdpi/ic_launcher.png` de la TV. El wordmark de las pantallas Compose usa el vector de `drawable/notflix_wordmark.xml`, con el mismo color declarado en `values/notflix_colors.xml`. Los seis iconos de iOS conservan los colores de las variantes de TV y se ajustan a 1024 × 1024. Se mantuvo el identificador de instalación del APK de revisión.

**Comprobación.** Completó `:androidApp:assembleFullDebug` con los mismos parámetros de compilación móvil. El SDK leyó la etiqueta «NotFlix», el icono de 192 × 192 coincidió píxel a píxel con el de la TV y el APK contiene el logotipo completo. Archivo vigente `.local/mobile-m8-20261119/notflix-m8-tv-brand-android-full-debug.apk`, SHA-256 `259EC7F421EE74BDEC0D7B9DDB2CD1A4058BF2C972EEE31AF3A4E92CCB0BFBAE`. Sin instalación en dispositivo ni compilación de iOS.

### 20.3. Acceso de cuenta y avatares

El promotor vio fallos en el inicio con correo y con enlace, además de un catálogo de avatares vacío. La configuración generada del APK anterior tenía vacías tanto la URL como la clave pública. Los tres recorridos usan ese servidor.

Cuando el móvil no define ninguno de los dos valores, `:composeApp:generateRuntimeConfigs` usa la pareja pública completa de la configuración local de TV. Un ajuste explícito del móvil sigue teniendo prioridad. El generador avisa al compilar si falta un valor. El registro de la comprobación no contiene credenciales.

**Comprobación sin cuenta.** `:composeApp:generateRuntimeConfigs` completó. El servidor oficial respondió HTTP 200 a la consulta pública de configuración de autenticación y a `get_avatar_catalog`, que devolvió 42 avatares. La descarga de una imagen pública devolvió HTTP 200 y 215.604 bytes. Queda pendiente el recorrido de correo y código completo en un móvil. [Configuración pública de clientes de Nuvio](https://github.com/NuvioMedia/self-host/blob/main/docs/self-hosting.md)

**Android.** Completó `:androidApp:assembleFullDebug` con los parámetros de M8. Se verificó que el APK contiene la misma pareja pública utilizada en las consultas y mantiene el paquete `com.notflix.mobile.debug`. APK vigente `.local/mobile-auth-20261119/notflix-m8-android-auth-full-debug.apk`, 163.357.493 bytes, SHA-256 `7C410E8F6FA1DC7B0331447C7B78E605BC644FB95A3C8434B084C5C85C3DC545`. Sin instalación en dispositivo ni compilación de iOS.

### 20.4. Revisión por fragmentos

- Carrusel de Inicio móvil: las capturas mostraban nombres de archivos de vídeo y tarjetas sin arte. El selector usa los metadatos que Inicio ya carga para recuperar el título y la imagen de la misma ficha. Omite los casos sin título válido o sin arte, incluso al recurrir al catálogo. Si falla la primera imagen, prueba la alternativa disponible. Cambios en `NotflixHomeRules.kt` y `NotflixHome.kt`. Casos de regresión añadidos a `NotflixScreenRulesTest.kt`. Compilación y pruebas de la app agrupadas para una tanda posterior, según el promotor.
- Selector «Descargar»: se aplica el color de texto claro de Notflix al título, a «Solo Wi‑Fi» y a las fuentes. Los detalles y el tamaño usan el color secundario claro. En Inicio, los distintivos de los pósteres de «Mi lista» y del resto de las filas redondean a un decimal con el formateador existente y ocupan una sola línea. Cambios en `NotflixDownloadSources.kt` y `NotflixHome.kt`. Pendiente de comprobar en la tanda conjunta.
- Fuentes de seguimiento: título y servicio seleccionado arriba, descripción debajo a todo el ancho y etiquetas españolas más breves. Se conserva la acción de cada fila y su restauración de foco. Los pósteres muestran una nota si su ficha de catálogo aporta un valor válido en escala de diez. Las capturas no permiten distinguir entre un título sin votos y un catálogo que omite la nota. Los pósteres sin dato quedan sin distintivo. Pendiente de comprobación visual conjunta.
- Botón «Valorar»: el mensaje anterior sugería conectar Trakt, aunque el registro móvil solo implementa el envío de notas mediante Simkl y MDBList. La ficha ahora indica qué servicios son compatibles si falta una cuenta, orienta al selector de fuente si hay una cuenta compatible, y muestra indisponibilidad si ningún servicio conectado admite la ficha. Si la fuente elegida admite la ficha, abre el selector de nota existente. Cambio en `NotflixDetail.kt`. Sin envío de notas con cuentas reales ni compilación de este fragmento.
- Descargas en Android. La captura muestra 5G y 0 B, un estado compatible con la espera de una tarea configurada con «Solo Wi-Fi». La app muestra «En espera de Wi-Fi» y permite autorizar datos móviles para esa descarga, conservando el archivo parcial. Mientras espera el primer byte muestra «Preparando descarga». El vídeo y los subtítulos empiezan en paralelo para que los subtítulos no bloqueen el inicio de la transferencia. Se comprobó la estructura de los 43 archivos de recursos y `git diff --check`. La prueba de regresión con un servidor local y subtítulos pendientes queda para la tanda conjunta. Pendiente comprobar en Android con Wi-Fi, 5G y una fuente Debrid real.
- Fuentes automáticas al pulsar Reproducir. La lista almacena nombres de manifiesto (Peerflix RD, Torrentio RD), pero los resultados pueden usar el nombre mostrado (Peerflix | RD, Torrentio | RD). El selector resuelve el nombre al leer las reglas y conserva el formato guardado y su orden. En Lista de prioridad, Ilimitado espera a los complementos de la lista, con el límite existente de 60 s. Se conserva la espera configurada para los tiempos finitos y se mantiene la evaluación de idioma, calidad y caché. Se añadieron casos de regresión para la selección con alias y la espera. Compilación, pruebas y reproducción real pendientes de la tanda conjunta.
- Explorar en el móvil. Se prioriza el póster de TMDB en el idioma de la app y después una imagen sin texto. Como alternativa se usa la carátula del catálogo sin barras de servicios RPDB reconocidos, o el título si no hay imagen utilizable. La misma estrella de Inicio aparece con la nota del catálogo o con la media de TMDB si hay votos y los metadatos de TMDB están activos. Se respeta el ajuste de puntuaciones. Se añadieron casos de regresión para idioma, RPDB y validez de las notas. Pendiente la compilación y la comprobación visual conjunta.

### 20.5. APK Android de revisión con Simkl

- Simkl hereda el identificador público de la configuración de compilación de TV cuando falta una configuración móvil explícita. Con el identificador heredado, la tarjeta muestra un PIN y abre simkl.com para aprobarlo. Usa el intervalo y la caducidad que devuelve el servidor y guarda el token en el almacén por perfil existente. Una configuración móvil explícita conserva el acceso por navegador con PKCE.
- **Solo pruebas.** Simkl devolvió HTTP 200 y un PIN válido con el identificador generado. Se ejecutó :androidApp:assembleFullDebug y la selección de seis suites en :composeApp:testAndroidHostTest. Según los XML, 91 de 93 casos pasaron, incluidos los nuevos. Los dos fallos de DownloadSubtitlesTest coinciden por nombre y mensaje con el XML de M4. El empaquetado y la compilación terminaron. Gradle devolvió salida 1 por esos dos fallos.
- **APK.** build/notflix-artifacts/notflix-m8-feedback-android.apk, 165.153.998 bytes, SHA-256 70AB8808D2D57D4FA592FE3DABDE149401C682BBAAEDFAFFD5580899EDAE5797. Paquete com.notflix.mobile.debug, versión 0.6.13/156 y misma firma que el APK de revisión anterior. Se compartió como borrador privado de GitHub para que el promotor lo descargue antes de retirarlo.
- **Sin probar.** Vinculación completa de una cuenta Simkl en un teléfono, recorridos visuales del APK y descarga con una cuenta Debrid real. iOS queda pendiente.

### 20.6. Perfiles Kids, edad y PIN

- El borrador privado anterior y su APK adjunto se borraron tras confirmar el promotor la descarga. GitHub ya no devuelve ese borrador.
- Añadir y editar perfil ofrece el modo Kids de la TV (nivel TP) y el selector de edad. El distintivo con la K invertida se dibuja con la tipografía de Notflix en los avatares. «Seguridad», al principio del editor, permite configurar, cambiar o quitar el PIN de perfiles existentes, incluido el principal.
- El PIN del perfil principal, si está configurado, protege los cambios de edad y las acciones de gestión o cambio desde un perfil con límite. Se reutilizan la verificación y el almacenamiento de PIN existentes. Como en TV, un perfil puede tener límite sin PIN y la interfaz indica que el adulto debe configurar el del perfil principal para impedir que se cambie.
- El límite inicial se guarda para el índice real después de que se acepte la creación y antes de publicar el perfil en la lista local. Si el perfil editado está inactivo, su cambio se conserva hasta que el perfil se sincronice. El fondo de carga de Notflix usa rojo y mantiene las imágenes de fondo personalizadas.
- **Sin probar en pantalla.** Crear un Kids, cambiar el límite de un perfil normal y verificar el PIN correcto/incorrecto por el selector de arranque y por el cambio rápido. Pendientes también la sincronización con una cuenta real y el aspecto del fondo rojo en un móvil. No se generó ni se subió otro APK.
- **Solo pruebas.** :composeApp:testAndroidHostTest completó con 29 casos aprobados, cero fallos, errores u omisiones según los cinco XML de edad, filtros, rutas de perfil, traducciones y sincronización de ajustes. XML de recursos válidos y claves en el mismo orden en las 43 carpetas.
- Volver desde «¿Quién está viendo?» en Notflix. El selector y el editor cubren la navegación activa sin desmontarla cuando se abren desde una sesión ya iniciada. Atrás mantiene la misma pestaña, posición y perfil. Al confirmar otro perfil se reconstruye la navegación como antes. El recorrido inicial sigue pasando por el selector. Se añadieron dos casos de la política de navegación, pendientes de ejecución con la tanda conjunta. Pendiente validar en un móvil.

### 20.7. Carátulas y fluidez

- Inicio y Explorar mostraban primero la imagen del catálogo mientras llegaba la localizada. Ahora se elige una carátula antes de pedir la imagen. Si no hay respuesta a tiempo, tras tres segundos se utiliza la del catálogo para esa tarjeta. Un fallo al descargar la imagen localizada permite usar la alternativa. Una consulta opcional de puntuación conserva la carátula ya escogida. En el carrusel ancho se evita la consulta de póster si ya hay fondo.
- La consulta de imágenes y la conversión de IMDb a TMDB usan cancelación de red. Las consultas simultáneas del mismo título e idioma comparten el resultado. Se conserva la caché de 256 entradas y se posponen treinta segundos los reintentos por fallos. Inicio prepara como máximo las dos imágenes siguientes de la fila cuando deja de desplazarse la lista, con dos precargas simultáneas como tope. Coil reutiliza su caché de disco sin decodificar imágenes por adelantado. [Precarga de Coil](https://coil-kt.github.io/coil/faq/#how-do-i-preload-an-image)
- Inicio reutiliza el orden de las filas y evita deduplicar las mismas listas en cada actualización. Los cambios de precarga y de selección visible se aplican a Notflix.
- **Sin medir en teléfono.** Pendientes el tiempo hasta la primera carátula, el desplazamiento de Inicio y Explorar con caché fría y caliente, el regreso desde el selector de perfiles y el consumo de memoria durante varios desplazamientos. No se generó otro APK para este fragmento.
- **Tamaño del APK de prueba anterior.** El archivo universal ocupa 157,5 MiB. Las bibliotecas de las cuatro arquitecturas ocupan 96,8 MiB comprimidos. La variante Release ya configura APK por ABI y reducción de código y recursos. El tamaño real de esa variante queda pendiente de medir.
- **Solo pruebas.** :composeApp:testAndroidHostTest con NotflixScreenRulesTest, TmdbImagesTest, ProfileSelectionRoutingTest y NotflixHeroRequestLifetimeTest completó con 43 aprobadas, cero fallos, errores u omisiones según los XML. El caso del carrusel usa una carátula local para cumplir la regla de selección y comprueba que una respuesta pendiente del perfil anterior no abre contenido al cambiar de perfil.

## 21. M6 de iOS y revisión de la TV (19-11-2026)

### iOS

El workflow de origen estaba bajo mobile/.github/workflows. GitHub solo encuentra workflows en .github/workflows de la raíz. El repositorio privado tiene la rama de TV como rama predeterminada, y no tiene un workflow iOS disponible. Se añadió .github/workflows/notflix-ios-test.yml. El primer push a la rama privada ios/m6-ipa puede lanzar el trabajo sin tocar la rama de TV. El trabajo reutiliza los dos scripts iOS del móvil, obtiene MPVKit en la revisión fijada por Git y verifica y empaqueta el .app arm64 como Notflix.ipa sin firma. Se eligió Debug para esta primera comprobación y un máximo de 45 minutos. La app y su widget usan identificadores de prueba de Notflix en Debug. El artefacto queda en Actions durante siete días.

**Solo comprobación local.** Git resolvió la revisión de MPVKit y se verificaron la sintaxis de los bloques de shell y de los scripts, el esquema iOS y las rutas esperadas. La imagen xcode-27 ofrece Xcode 27.1. El repositorio privado no tiene configurado el secreto de propiedades de ejecución que admite el workflow. Si se añade por el procedimiento autorizado, el trabajo toma solo los campos públicos permitidos y los limpia al terminar. Desde este entorno no se ha abierto ningún archivo de configuración protegido. [Imagen oficial de Xcode](https://github.com/actions/runner-images/blob/main/images/macos/xcode-27-arm64-Readme.md)

**Primera ejecución privada.** Con autorización, se subió `d040070c4b8409133936a7fd7e00c7aa165cdd84` a `ios/m6-ipa`, con los cambios de M8 y de fluidez. Se excluyeron el APK suelto, los bocetos, los informes y la configuración privada. La [ejecución 44549971792](https://github.com/DaoeZ/notflix-dev/actions/runs/44549971792) falló antes de compilar. Al retirar sus credenciales, `actions/checkout` recorrió los submódulos del repositorio y encontró el enlace `libmpv-android` sin declaración en la raíz.

La corrección local descarga el SHA exacto con credenciales de solo lectura limitadas al paso de descarga y conserva la preparación explícita de MPVKit. Los seis bloques de shell pasaron la comprobación de sintaxis. La selección automática de iPhone pasó una prueba local con iPad y varios modelos y versiones de iOS. El trabajo compila una app separada para el simulador, la instala, comprueba que el proceso sigue activo y guarda una captura privada. El primer intento todavía no ha producido una IPA ni una captura. El inicio de sesión y la prueba física de iPhone siguen pendientes.

La corrección `47772c1bc5065cc960b6dcd8f4ad7112d518c0d7` cambió solo el workflow en la rama privada. La [ejecución 44551337095](https://github.com/DaoeZ/notflix-dev/actions/runs/44551337095) superó la descarga, el arranque de la herramienta de Apple y la preparación de MPVKit y Nuvio Engine. Gradle detuvo la compilación porque la propiedad declarada de entrada exige que el archivo exista. `239875ee82bd7fc772b530bdc4a5c6b9fe3be431` genera el archivo vacío dentro del entorno desechable de GitHub y lo retira al acabar. La [ejecución 44552629441](https://github.com/DaoeZ/notflix-dev/actions/runs/44552629441) repite la prueba con ese cambio.

Al entrar en la compilación nativa, Kotlin encontró en `NotflixCalendar.kt` un `toSortedMap()` exclusivo de JVM. `5d981fceecbe8403477b90f0949486bd4c2b8d00` ordena las entradas del calendario por día con Kotlin multiplataforma y conserva el orden anterior. La [ejecución 44554193505](https://github.com/DaoeZ/notflix-dev/actions/runs/44554193505) vuelve a compilar desde esa revisión.

**IPA de iPhone físico compilada y comprobada.** `Notflix.ipa`, NotFlix 0.6.13 (156), `com.notflix.mobile.debug`, 90.849.977 bytes, SHA-256 `c6f8be71ad0ebe4b2261bad60277452c4ecc9d6a4e22b112f570d947f4c37dd6`. El script verificó binarios arm64 y widget sin firma. La descarga local verificó el ZIP completo, la plataforma iPhoneOS, el identificador y el widget. [Artefacto privado de iOS](https://github.com/DaoeZ/notflix-dev/actions/runs/44554193505/artifacts/14544599855)

La ejecución conjunta agotó los 45 min mientras compilaba para el simulador, después de subir la IPA. `f274bec077107746fb0e9e00e2763edf9c605ef7` permitió repetir solo la prueba del simulador, con los mismos cambios de la app. La [ejecución 44562926262](https://github.com/DaoeZ/notflix-dev/actions/runs/44562926262) compiló la app del simulador, pero falló antes de instalarla: uno de los identificadores de runtime de Apple llevaba un sufijo `iPhone19`. `825c108085f3add9d4851b62409072005cfb9f4f` separa la versión numérica del sufijo y deja el arranque en manos de `simctl bootstatus`. La prueba local cubre identificadores con ese sufijo. [Reintento privado del simulador](https://github.com/DaoeZ/notflix-dev/actions/runs/44568304366)

**Visto en pantalla en un iPhone 18 Pro simulado.** La instalación, el arranque, la comprobación de proceso tras 12 segundos y la subida de la captura terminaron con éxito. La captura descargada muestra el logo rojo de Notflix y la pantalla inicial, con acceso y opción de continuar sin cuenta. GitHub marcó el trabajo global como cancelado al agotar el tiempo en el guardado posterior de caché, después de guardar la evidencia. Quedan por probar la navegación tras esa pantalla, la reproducción, la sincronización y la instalación en hardware. [Captura privada](https://github.com/DaoeZ/notflix-dev/actions/runs/44568304366/artifacts/14556131809)

### TV

Revisión de solo lectura de notflix/nf-003-m0, HEAD d9ffdbc71 más los cambios locales. Contrastado con §§4.2–4.4 del traspaso y las notas de la 1.0.

| Punto | Estado |
|---|---|
| Inicio y foco del mando, controles del reproductor y Ajustes de siete secciones | Los recorridos y su código están presentes. La fluidez y la memoria con el mando quedan pendientes en Xiaomi. |
| Kids, límite de edad y PIN parental | Están la creación y edición, el límite TP y la validación del PIN principal. Pendiente el recorrido real y las páginas 2–3 de Kids. |
| Para ti | Presente en Inicio y Buscar en cambios locales de TV. Usa hasta seis películas repartidas por el historial disponible. No forma parte del HEAD de laboratorio ni de la release pública. |
| TMDB, Trakt y sincronización | Existen los puntos de configuración, los servicios y el espacio compartido notflix_tv. La evidencia S6 anterior corresponde al emulador. Pendiente APK firmado con la configuración oficial, QR y cruce TV↔móvil con cuenta de prueba. |
| Colecciones y pruebas anteriores | Constan 3.143 pruebas JVM, cero fallos, una omitida en el informe anterior. Hay corrección local de la copia de seguridad y una prueba de regresión. Queda confirmar guardado, borrado y retorno en Android TV. |
| Versión, Novedades y audiovisual | El Gradle de laboratorio todavía marca 1.0.0-beta.4/1075. La release pública latest es 1.0.0-beta.4.1/1076. La 1.0 necesita 1077 o superior. Novedades tiene 38 archivos localizados con el texto beta. Dolby Vision, HDR10, 4K y paso de audio siguen pendientes de comprobación física. |

Se verificó por la API pública de GitHub que latest tiene los tres activos fijos de TV (Notflix-armeabi-v7a.apk, Notflix-arm64-v8a.apk y Notflix-universal.apk). Esos nombres, DaoeZ/notflix y los tres códigos de Downloader quedan como referencia para la fase posterior de publicación. No se modificó el árbol de la TV ni se hizo una publicación. [Última release pública de TV](https://github.com/DaoeZ/notflix/releases/latest)
