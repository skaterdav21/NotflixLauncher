# Notflix Mobile — traspaso a otro agente (18-11-2026)

Este documento es para el agente que continúe el trabajo. Léelo entero antes de tocar nada.
El detalle está en `mobile/INFORME-notflix-mobile.md`. M1 está en el **apartado 14**, M2 en el **15**, M3 en el **16** y el **17**, M5 en el **18** y M4 en el **19**.

## Repaso en el teléfono (20-11-2026)

### Cuadrícula de catálogo para adultos y Kids

- «Ver todo» en las filas de Inicio abre el catálogo de la fila en la cuadrícula existente, con las tarjetas de Explorar. La colección «Notflix Inicio» usa su fuente y su género directamente. La cuadrícula pide páginas adicionales al acercarse al final, independientemente del número de pósters de la fila.
- Kids usa las mismas fuentes paginadas para sus avances y para la cuadrícula. Los avances buscan hasta 20 títulos por fila con un máximo de cinco páginas. Las películas no tienen mínimo de votos. La fila animada prioriza series marcadas como infantiles y el catálogo puede ampliar la búsqueda y recurrir al complemento. El filtro sigue exigiendo clasificación TP conocida a cada título. Tras tres páginas seguidas sin títulos nuevos, la cuadrícula conserva «Mostrar más» para continuar sin encadenar peticiones vacías indefinidamente.
- **Visto en el teléfono.** Se abrió cada pantalla desde «Ver todo» y se recorrió hacia abajo. Se observaron 53 títulos distintos en «Películas de animación» de Kids, 13 en «Series de animación» de Kids y 72 en «Películas populares» del perfil adulto. Son recuentos del recorrido y no el límite de cada catálogo. Se comprobó el regreso a Inicio con Atrás.
- **Solo pruebas.** `:androidApp:assembleFullDebug` y `:composeApp:testAndroidHostTest --tests '*NotflixReviewHomeTest' --tests '*NotflixAgeGateTest'` correctos. Los XML registran 14 pruebas correctas, cero fallos, errores u omitidas. Registro en `entregas/notflix-updater-qa/mobile-catalog-grid-build.log`.
- APK instalado y verificado por SHA-256 en el teléfono, `entregas/notflix-updater-qa/notflix-mobile-catalog-grid-full-debug.apk`, SHA-256 `BC9E1A056F0070D97A254B006D4F8521E80953640E5737DDD321C760F0A80C61`, versión `0.6.13` (156), paquete `com.notflix.mobile.debug`.

### Correcciones de Inicio tras probar el APK en el teléfono

- El promotor confirmó la creación del perfil Kids, las marcas de episodios vistos y las puntuaciones. Quedaban la escasez de series y el carrusel infantil, y el botón «Categorías» del perfil adulto.
- Las filas de series Kids buscan hasta tres páginas y prueban Cinemeta si aún hay pocas series aptas. Los resultados sin clasificación reconocida o por encima de TP se descartan. El carrusel usa los títulos ya aceptados de distintas filas y el mismo temporizador que en el perfil adulto.
- Cuando Inicio consiste en la colección Notflix, «Categorías» incluye los géneros de sus carpetas, también si los catálogos generales vienen vacíos. Los filtros de año del catálogo de novedades no son categorías.
- **Visto en el teléfono.** El APK anterior carecía del botón en el perfil adulto. En la compilación de comprobación apareció, abrió su lista y se pudo aplicar «Familia». En Kids aparecieron ambas filas de series, con varias series en «Series para ver en familia» y una en «Series de animación». Se comprobó «Series» y se observó un cambio automático de serie a película en el carrusel, sin pulsaciones. Durante la prueba se detectó y corrigió la entrada «2026» en el menú adulto.
- **Pruebas y APK final.** `:androidApp:assembleFullDebug` y `:composeApp:testAndroidHostTest --tests '*NotflixReviewHomeTest' --tests '*NotflixAgeGateTest'` correctos. Los XML dan 14 pruebas correctas, cero fallos, errores u omitidas. Registro en `entregas/notflix-updater-qa/mobile-kids-home-final-build.log`. APK instalado y verificado por SHA-256 en el teléfono, `entregas/notflix-updater-qa/notflix-mobile-kids-home-final-full-debug.apk`, SHA-256 `450A980CF675257F7C8C7020C0C90E06C6EF4344DC5C80E445667D000A0CE0D7`, versión `0.6.13` (156), paquete `com.notflix.mobile.debug`.
- En el APK final volví a abrir «Categorías» en el perfil adulto. Vi Acción, Animación, Ciencia ficción, Comedia, Drama y Familia. El año ya no aparecía y se volvió a Inicio.

### Primera tanda

- **Visto en pantalla en la compilación anterior.** En *Tierra de mafiosos*, «Saltar intro» apareció abajo a la derecha con los controles cerrados. Al tocarlo, la posición pasó de 298.723 a 324.261 ms. Tras dos avances automáticos se mostró «¿Sigues viendo?» con la reproducción pausada y «Salir» volvió a Inicio. Se restauraron la reproducción automática y el umbral originales. La retirada de la tarjeta de siguiente episodio detrás del aviso entra en la siguiente compilación.
- **Cambios del último repaso.** El editor superpuesto conserva el bloqueo de toques hacia Inicio detrás del formulario y deja que el formulario reciba el arrastre. Inicio Kids usa cuatro filas específicas, como la TV, con Cinemeta si TMDB no devuelve el catálogo. Cada candidato sigue pasando el filtro de edad y los títulos sin clasificación reconocida quedan fuera. Las filas infantiles son transitorias y se abren por título.
- La ficha de series toma las marcas de episodios vistos del historial que ya emplea el menú de episodios. Buscar ordena por coincidencia del título y desempata con los datos de popularidad, votos o valoración disponibles. Inicio consulta TMDB para los pósters visibles cuya fuente no trae una puntuación, si la opción está activada. Los títulos sin valoración válida conservan el cartel sin estrella.
- **Solo pruebas.** `:androidApp:assembleFullDebug` y `:composeApp:testAndroidHostTest` terminaron correctamente en la rama `movil/notflix-mobile`, base `7b28a7440` con cambios locales. Los XML de `composeApp/build/test-results/testAndroidHostTest` suman 21 correctas, cero fallos, errores u omitidas. Se comprobó el orden de las dos etiquetas Kids en los 43 archivos de recursos. Registro `entregas/notflix-updater-qa/mobile-feedback-final-build.log`.
- APK local `entregas/notflix-updater-qa/notflix-mobile-feedback-full-debug.apk`, paquete `com.notflix.mobile.debug`, versión `0.6.13` (156), SHA-256 `E0DE0B8D76294E6642503A27C53E73459F14BDDC44F5496017E8C3F621C7BA20`. Firma verificada e igual a la compilación anterior instalada en el teléfono.
- **Pendiente en el teléfono.** Crear y desplazar un perfil Kids, comprobar sus filas con el catálogo real, abrir la temporada de *Breaking Bad* con el historial del promotor y repetir la búsqueda con sus complementos. La última comprobación por USB no encontró el teléfono. iOS y el intercambio de progreso con la TV física siguen pendientes.

## Continuación vigente — M8 antes de M6

- El promotor aprobó la opción A para M4. La ficha Notflix abre un selector de archivos para la película o el episodio y envía la selección al gestor existente. «Solo Wi-Fi» está activado al abrir el selector y se guarda con la descarga. El apartado 19 registra el alcance y las comprobaciones.
- M4 es candidata local. Full Debug generado. De las 26 pruebas del área, 24 pasan y dos repiten los fallos de subtítulos de la base. APK, XML y registros en `.local/mobile-m4-20261118/`. El recorrido en teléfono y la compilación de iOS siguen pendientes.
- El promotor adelantó su revisión M8 y pidió compilar para iPhone cuando apruebe la app. El apartado 20 del informe reúne los cambios de marca, Ajustes, portadas, tráileres y la fila «Para ti» en móvil y TV. El promotor comunicó que M7 compila.
- M8 queda lista como candidata local para el repaso del promotor. APK Android y evidencias en `.local/mobile-m8-20261119/`. Resultado de XML, 36 pruebas móviles y 7 de TV correctas. Los servicios con cuenta y los recorridos en dispositivo siguen pendientes. No se ha compilado iOS.
- El repaso de marca quedó comprobado en `notflix-m8-tv-brand-android-full-debug.apk`. Reutiliza la etiqueta «NotFlix» y la identidad gráfica de la TV. El apartado 20.2 registra la comparación del icono empaquetado.
- El APK anterior se sustituyó tras detectar que le faltaba la conexión para las cuentas y los avatares. La revisión vigente es `.local/mobile-auth-20261119/notflix-m8-android-auth-full-debug.apk`. El apartado 20.3 recoge las comprobaciones públicas y el acceso con cuenta pendiente.

## 0. M5 — sincronización móvil y TV (18-11-2026)

- El promotor indicó aplazar M4 y pasar a M5. El alcance es la copia compartida `notflix_tv` del contrato de la TV. M3 sigue como candidata local para revisión.
- El cliente móvil usa los RPC de Nuvio, compara los cambios por perfil con la última copia aplicada y conserva los campos desconocidos. Pide la copia al entrar, al cambiar de perfil, al volver a la app y en la consulta periódica de Nuvio. Las escrituras locales se agrupan durante 1,5 s.
- La prueba con cuenta y ambos aparatos sigue pendiente. El código local no muestra cómo se suscribe la TV al aviso `profile_settings`. Los campos remotos de URL de IntroDB y aplicación personalizada de Trakt se conservan para la TV. El apartado 18 del informe describe qué admite el móvil.
- Full Debug compilado y 17 pruebas del área correctas, según XML. APK y resultados en `.local/mobile-m5-20261118/`. Sin instalación, validación con cuenta, commit ni push.

## 0.0 Entrega de M3 — candidata local para revisión (18-11-2026)

- El promotor aprobó el árbol y las vistas con **«Si, continúa»**. M3 está autorizada para código y pruebas. No volver a pedir aprobación del boceto. Commit, push y publicación siguen sin permiso.
- Se implementa un único espacio de Ajustes Notflix con las siete secciones aprobadas. Reutiliza el estado, páginas, repositorios, callbacks y permisos existentes. La rama Nuvio conserva su presentación. Listas en pantalla completa, menú lateral de tableta, búsqueda adaptada y acceso al `DownloadsRoute` existente.
- **Estado actual: candidata local para revisión.** El APK normal Full Debug compila. El apartado 17 del informe incluye el hash, el comando, las comprobaciones y los límites de esta entrega.
- **Visto en pantalla:** paquete temporal `com.notflix.mobile.settingsqa`, `Notflix_Test`/API 34: siete secciones en español/árabe, lista de audio, selección y retorno, recreación con un selector abierto, dos paneles de tableta, lista numérica de subtítulos y confirmación/cancelación de Restablecer. Es una vista aislada de la navegación y controles de reproducción reales; otras hojas se sustituyen por un marcador y no prueban su integración completa.
- **Solo pruebas:** 33 casos correctos en siete suites. Compose comprobó el retorno de foco a la fila, el límite de foco del selector y la navegación con teclas. En el recorrido nativo se vio el regreso a Reproducción, pero el árbol de accesibilidad no identificó el control enfocado. Queda sin confirmar ese aspecto con teclas en Android.
- El promotor pidió implementar primero y comprobar los recorridos principales, agrupando las pruebas al final. Reservar una batería más amplia para integración o publicación si aporta una comprobación necesaria.
- Restablecer usa una lista explícita de preferencias y confirmación. No toca credenciales, perfiles, PIN, ocultos, biblioteca ni progreso. Perfil y cuenta no tiene preferencias elegibles. Los catálogos preservan los ajustes de Inicio y sus fuentes de cabecera. La ampliación de esta lista es una decisión pendiente; no añadir borrados generales.
- La inspección posterior al boceto encontró **un campo IntroDB ya existente**, condicionado por el envío de segmentos. Se conserva en configuración propia avanzada; no se añade un servicio o credencial nueva. TMDB/MDBList conservan sus campos y las condiciones originales.
- Evidencia en `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m3-20261118`. Se trabajó con las preferencias aisladas de la app de prueba. Se retiró el paquete temporal y se apagó Notflix_Test. La app original conserva versión y fechas de instalación y actualización. La cuenta y la TV quedaron fuera del recorrido.

## 0.1 Entrega histórica M2 (18-11-2026)

- Tras entregar M1, el promotor pidió «Pues sigue con lo siguiente». Autoriza **M2**; M1 se conserva local y no se ha hecho commit ni push. El circuito de revisión y los permisos expresos siguen vigentes para la siguiente entrega.
- **M2 candidata local:** los 194 recursos traducibles propios están completos en las 39 variantes (38 de la tele más urdu, conservado del móvil). Doce variantes añadidas; no se quita ninguna. Se reutilizan selector/almacén/aplicación de idioma. El selector Nuvio conserva sus elecciones originales y puede revertir una nueva elección activa.
- **Solo pruebas:** once casos distintos del área, todos correctos: cuatro de códigos/RTL/paridad, cinco de cobertura/orden/marcadores/plurales/metadatos y dos Compose sobre el selector real. Los cinco de recursos se ampliaron a los alias de escritura/idioma y pasaron en la reconstrucción final. No se ha repetido la batería general de 2.306 casos ni se declaran corregidos sus ocho fallos previos.
- **Visto en pantalla:** editor de prioridades de producción en español, inglés, árabe y chino simplificado, más desplazamiento del texto largo en árabe. Emulador Notflix_Test/API 34, paquete aislado `com.notflix.mobile.localeqa`, preferencias vacías y arranque de cuentas desactivado. No equivale a recorrer toda la aplicación normal. El paquete se retiró y el emulador está **apagado**. La app original conserva identificador, versión y fechas de instalación; no se ha consultado su sesión.
- APK normal final restaurado: `com.notflix.mobile.debug`, Full Debug `0.6.13`/156, sin código de la vista temporal, sin instalar sobre la cuenta. SHA-256: `c64ff6cf71dea6662f72eb2490dcd66dbfa01c546714e96eea84aa20a3e22885`; `159,147,080` bytes. Copia en `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m2-20261118\androidApp-m2-full-debug.apk`. El APK anterior de M1 está preservado en su carpeta de evidencia.
- Evidencia M2: `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m2-20261118`: `summary.json`, `visual-summary.json`, logs y XML (`green-xml`, `picker-xml`, `final-xml`), PNG/árboles de accesibilidad en `screens`. **Los cuarenta archivos Kotlin de M1 mantienen su hash.** Informe 15 enumera las 117 rutas de código/recursos/pruebas de M2 y estos dos documentos compartidos.
- **Sin probar:** teléfono real, iOS y revisión lingüística nativa de todos los idiomas; servicios, fuentes, reproducción y sincronización reales. En las pantallas extensas heredadas de Nuvio puede quedar inglés en los doce idiomas nuevos: M2 completa los textos propios y etiquetas directas de Notflix.
- La siguiente tarea prevista es **M3: boceto del rediseño de Ajustes**, antes de programarlo. Requiere revisión/decisión del promotor según el circuito vigente. M4 Descargas mantiene su decisión de producto. No hay autorización de commit, push o publicación.
- Para cambios acotados ejecutar las pruebas del área; no repetir la batería general salvo una necesidad nueva de integración o publicación.

## 0.2 Entrega histórica M1 (17–18-11-2026)

- El promotor autorizó continuar el móvil con «móvil sí» y después «Continúa». **Solo M1**, revisión general: M2–M9 mantienen el orden del traspaso general. Sin commit, push ni publicación sin permiso expreso para cada acción.
- Worktree actual: `C:\Users\Usuario\Desktop\Notflix\code\Notflix-mobile`, rama `movil/notflix-mobile`, base `7b28a7440d`. El árbol tiene cambios locales de M1; no revertirlos ni confundirlos con el árbol de la tele.
- Se corrigen respuestas tardías de Trakt, creación insegura de la colección tras fallar su descarga, borradores al reconstruir Ajustes, edad corrupta, acciones de navegación retenidas, datos de Inicio entre perfiles, contador de episodios, valores automáticos y cuota de Wikipedia. Se reutilizan los servicios existentes. No hay recursos traducibles nuevos ni dependencias nuevas.
- **M1 candidata local entregada, pendiente de revisión y dispositivo.** Resultado final leído de XML: **2.306 pruebas en 333 suites, los mismos ocho casos fallidos que la base, 0 errores y 0 omitidas; 206 pruebas `com.notflix.mobile`, todas correctas** (30 añadidas). La orden completa termina con salida 1 por esos fallos previos. APK Full Debug generado; el caso que reproduce el bloqueo del banner entre perfiles pasa tras ligar el trabajo a su contexto. No hay commit ni push.
- M1 no ha arrancado ni conectado el emulador, instalado APK, usado la cuenta real, reproducido contenido o cambiado progreso. Los casos de red usan transporte interceptado o un servidor de bucle local, con perfiles de prueba de memoria. Las capturas inspeccionadas son históricas. **No confundir pruebas JVM/Compose con visto en un dispositivo.**
- Evidencia: `C:\Users\Usuario\Desktop\Notflix\.local\mobile-m1-20261117\final-confirmed.log`, `final-xml` y `summary.json`. Hash del APK y archivos: informe 14. APK `com.notflix.mobile.debug`, `0.6.13`/156; no es una publicación 1.0. Árbol de M1: 27 archivos de producción, 13 de pruebas y estos dos documentos.
- La revisión visual, reproducción real y sincronización real siguen pendientes. iOS no está compilado: mantiene su lector Wikipedia no disponible y no concede reservas de cuota sin verificar almacenamiento durable.
- Tras revisar y autorizar el commit de M1, el siguiente paso previsto es **M2, inventario y ampliación de idiomas**. El rediseño de Ajustes M3 requiere boceto y decisión del promotor antes de programarlo; Descargas M4 también requiere su decisión. No encadenar por el mero hecho de que una compilación pase.
- Respetar el circuito de revisión de la raíz: recibir y valorar a Claude antes de emitir la siguiente entrega. El permiso de commit no sustituye esa revisión.

## 1. Qué es esto

- Repositorio privado `github.com/DaoeZ/notflix-dev`. En la raíz está la app Notflix de la tele (**no se toca ni se comprueba**). La app del móvil vive en `mobile/`.
- `mobile/` es NuvioMobile `0.6.13-beta` (subtree, commit `6b7f15e`) más una capa propia Notflix. La versión de NuvioMobile queda fija.
- Rama de trabajo: `movil/notflix-mobile` (base histórica `notflix/nf-003-m0`). La base de M1 está subida; **los cambios de M1 y M2 son locales y aún no tienen commit**.
- La rama `movil/fase-1` es un intento anulado: no se borra, no se fusiona, no se continúa. En este ordenador no existe.
- El usuario habla español; responde en español.

## 2. Normas del usuario (vigentes)

1. Todo va en `movil/notflix-mobile` y solo dentro de `mobile/`. Commit y push necesitan permiso expreso cada vez; push solo de esa rama. Sin merges, rebases, tags ni releases.
2. La tele no se toca ni se comprueba. No compiles `:app:...`.
3. Ningún secreto en el repositorio, commits ni informes. No leer, mostrar ni subir `local.properties`, keystores ni `signing.clixml`.
   - En el worktree nuevo se creó un archivo local vacío e ignorado para que el generador existente pudiera compilar. No se abrieron ni copiaron configuraciones de otros árboles. La descripción histórica del apartado 9.1 no acredita configuración en este worktree. No instalar este APK sobre la instalación con la cuenta para comprobar servicios sin preparar antes su configuración mediante el mecanismo autorizado.
4. Pantallas nuevas en archivos propios (`com/notflix/mobile/...`). Los archivos de Nuvio solo se tocan para enganchar, con un comentario `// Notflix:`. Con apariencia **Nuvio** la app debe quedar idéntica a NuvioMobile. Van **40 archivos originales de Nuvio tocados** (lista en el apartado 3). El usuario dijo: «si hay que cambiar archivos, cambia los que haga falta».
5. Los bocetos aprobados (`mobile/bocetos/`) mandan. Descargar, Valorar y Compartir deben estar puestos aunque su funcionamiento definitivo se decidirá más adelante (idea del usuario: descargar mediante un servicio debrid).
6. Capturas de Netflix que mande el usuario son solo referencia: nunca entran en el repositorio.
7. Emulador: usar `Notflix_Test`. Apagarlo al acabar y no tenerlo abierto mientras corren las **pruebas** de Gradle (compilar con él abierto no da problemas). El emulador de la tele del usuario (`emulator-5580`, AVD `abuel34`) **no se toca**, aunque esté abierto.
8. No decir que algo funciona si no se ha visto en pantalla.
9. Cuenta de Nuvio: el usuario usa su propia cuenta. No tocar ajustes, perfiles, complementos ni biblioteca; solo mirar. La contraseña la escribe él. Antes de cambiar el progreso de un título o de cerrar sesión, preguntar.
10. **La marca se escribe «ИOTFLIX»**: la primera N en espejo (pedido el 15-11-2026). Ya está hecho en `NotflixWordmark`; cualquier marca nueva debe usar ese composable.

## 3. Cómo está hecho

Código propio (todo bajo `mobile/composeApp/src/`):

| Archivo | Qué hace |
|---|---|
| `commonMain/.../com/notflix/mobile/appearance/` | Apariencia Notflix/Nuvio: tema, `isNotflixAppearance`, repositorio y almacenamiento (actuals en `androidMain` e `iosMain`) |
| `.../shell/NotflixShell.kt` | Barra de tres pestañas, carril lateral en horizontal, `NotflixWordmark` (marca con la N girada), `rememberNotflixMovableTabs` |
| `.../shell/NotflixActions.kt` | `LocalNotflixSwitchProfile`, `NotflixNavigationActions` (reproducir y cerrar fichas), `expect fun notflixShareText` |
| `.../home/NotflixHome.kt` + `NotflixHomeRules.kt` | Inicio Notflix y sus reglas puras |
| `.../detail/NotflixDetail.kt` + `NotflixDetailRules.kt` | Ficha Notflix y sus reglas puras |
| `.../settings/NotflixAppearanceSetting.kt` | Selector de apariencia en Ajustes |
| `commonMain/composeResources/values*/notflix*.xml` | Textos propios completos para 39 variantes; archivos y alias en informe 15 |
| `.../streams/` | Paso 1: lista de prioridad del Play directo (`NotflixStreamPriority.kt`, copias de la tele `NotflixStreamAutoPlayPriority.kt` y `NotflixAudioLanguages.kt`, almacén por perfil `NotflixProfileStorage`). Editor en `settings/NotflixPriorityDialog.kt` |
| `.../hidden/` | Paso 2: títulos ocultos (`NotflixHiddenTitles.kt` datos y almacén, `NotflixHiddenUi.kt` barra Deshacer, lista y acción de la hoja). Filtro: `rememberHiddenTitles()` |
| `.../age/`, `.../filter/` | Paso 3: límite de edad (`NotflixAgeRating.kt` copia de la tele, `NotflixAgeGate.kt`, `NotflixAgeUi.kt`) y **`NotflixTitleFilter`**, el único filtro (ocultos + edad) que usan Inicio, búsqueda, colecciones y ficha: `rememberTitleFilter()` |
| `.../player/` | Paso 4: botones del reproductor (`NotflixPlayerButtons.kt` modelo de la tele + almacén `notflix_player_buttons`, `NotflixPlayerUi.kt` editor y fila con texto) |
| `.../personal/` | Paso 5: «¿Sigues viendo?» y recomendaciones al terminar (`NotflixStillWatching.kt`, `NotflixPostPlayUi.kt`, `NotflixPersonalSettings.kt`). «Porque viste…» está en `NotflixHome.kt` |
| `.../library/` | Paso 7: Mi Notflix (`NotflixMyNotflix.kt`), dibujada desde `LibraryScreen.kt` con apariencia Notflix |
| `commonTest/.../com/notflix/mobile/` | Pruebas de Notflix: reglas (29), prioridad (43), ocultos (6), edad (22), filtro (7), botones (9), «¿Sigues viendo?» (12) y 8 de interfaz (reproductor, fin de reproducción, Mi Notflix) en `androidHostTest` |

Idea central: las pantallas de Nuvio (`HomeScreen`, `MetaDetailsScreen`) siguen cargando los datos y decidiendo qué hace cada acción; en un único punto, si `isNotflixAppearance`, entregan datos y callbacks al composable Notflix y no dibujan lo suyo.

Archivos de Nuvio tocados (40 acumulados): `AppLanguage.kt`, `locale_config.xml` e `iosApp/iosApp/Info.plist` (M2), `PlayerScreenRuntimePlaybackActions.kt` (M1), `PlayerPlatformEffects.android.kt` (10.11), `AppUpdaterRepository.kt` (10.10), `PlayerSettingsRepository.kt` (10.8), `CollectionSyncService.kt` (10.6), `TraktAuthRepository.kt`, `TrackingProviderCards.kt`, `composeApp/build.gradle.kts` (10.5), `TrailerPlayerPopup.kt`, `TmdbSettingsRepository.kt`, `TmdbMetadataService.kt` (10.2), `LibraryScreen.kt`, `SearchDiscoverContent.kt` (paso 6), `PlayerScreenRuntimeState.kt`, `PlayerScreenRuntimeEffects.kt`, `PlayerScreenRuntimeSourceActions.kt`, `PlayerScreenRuntimeUi.kt` (paso 5), `PlayerControlActions.kt` (paso 4), `SearchScreen.kt`, `FolderDetailScreen.kt` (paso 2), `StreamAutoPlayModels.kt`, `StreamAutoPlaySelector.kt`, `StreamAutoPlayPolicy.kt`, `StreamsRepository.kt`, `PlaybackStreamSettings.kt`, `PlaybackStreamDialogs.kt` (paso 1, fase 3) y `App.kt`, `MainTabsDestination.kt`, `HomeScreen.kt`, `MetaDetailsScreen.kt`, `AppearanceSettingsPage.kt`, `AppBrandWordmark.kt`, `MainActivity.kt`, `androidApp/build.gradle.kts`, `AndroidManifest.xml`, `MainAppContent.kt`, `DetailsDestinations.kt`.

Comandos (desde `mobile/`):

- Compilar y probar desde PowerShell: `.\gradlew.bat :androidApp:assembleFullDebug :composeApp:testAndroidHostTest --tests '*NotflixAppLanguageTest' --tests '*NotflixTranslationsTest' --tests '*NotflixLanguagePickerUiTest' '-Pnuvio.android.distribution=full' --offline --console=plain --max-workers=1 '-Dorg.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1024m -Dfile.encoding=UTF-8' '-Pkotlin.compiler.execution.strategy=in-process'`. Poner el APK primero permite generarlo aunque después fallen las pruebas previas. Mantener esta combinación evita regenerar la configuración de compilación entre variantes.
- APK: `androidApp/build/outputs/apk/full/debug/androidApp-full-debug.apk`, variante `fullDebug`, identificador `com.notflix.mobile.debug`, versión base `0.6.13`/156. **No se ha instalado en M1 ni M2 sobre la app original.** M2 usó y retiró un paquete de comprobación separado.
- Base medida antes de M1: 2.276 pruebas, 8 fallos, 176 del paquete `com.notflix.mobile` correctas (la cifra histórica de 147 no coincidía con sus XML). Los ocho fallos son `AndroidDownloadLifecycleTest` (4), `DownloadSubtitlesTest` (2), `SubtitleFontImportTest` (1) y `WatchProgressIdentityTest` (1). Comparar también los nombres de los casos, no solo el número de fallos. Resultado actual: apartado 0 e informe 14.
- Git: este ordenador no tiene `user.name`/`user.email`. Los commits se hacen con `git -c user.name=... -c user.email=...` copiando el autor del commit anterior (`git log -1 --format='%an %ae'`), sin cambiar la configuración.

Pruebas en emulador:

- Arrancar: `emulator -avd Notflix_Test -port 5554`; fijar siempre `ANDROID_SERIAL=emulator-5554` (hay otro dispositivo, el de la tele).
- Leer pantalla con `adb shell uiautomator dump` y tocar por coordenadas. El texto de la marca ya no aparece como texto sino como descripción «NOTFLIX».
- Girar: `adb shell settings put system accelerometer_rotation 0` y `user_rotation 1` (vuelve a vertical con `0`). El primer ajuste se pierde al reiniciar el emulador.
- En Git Bash, las rutas de Windows para `adb install` van como `C:/...` si se usa `MSYS_NO_PATHCONV=1`.
- Idioma: Ajustes → Apariencia → Idioma de la app. Ahora está en inglés («Device language»).

## 4. Estado al cerrar esta sesión

**Estado comunicado en la sesión anterior:** emulador `Notflix_Test` apagado, con la sesión del usuario iniciada dentro (perfil «Prueba1»). M1 no lo ha consultado con ADB ni lo ha arrancado; no acredita su estado actual, biblioteca o complementos. No se ha cerrado sesión.

Hecho y visto en pantalla (detalle en el informe, apartado 10):

- Inicio: marca ИOTFLIX, avatar que abre el cambio de perfil, filtros (Series solo, Películas, Categorías), cabecera, «Mi lista», filas de catálogos de la cuenta, horizontal.
- «Seguir viendo»: vista con un título que el usuario había empezado (barra, minutos, ⓘ, ⋮).
- Ficha: ← y ✕, Compartir, Valorar (solo el aviso), Visto, Mi lista, Dirección/Creación, pestañas, temporadas, horizontal, pulsaciones largas; con cuenta, «Resume», edad, duración y Descargar abriendo la lista de fuentes.
- Textos en español, apariencia Nuvio sin nada de Notflix.

Fallos corregidos en esta sesión (todos vistos después): «Reproducir» de la cabecera sin fuentes abre la ficha; Inicio ya no aparece desplazado al abrir en frío; margen de la barra lateral en horizontal (ficha e Inicio); ⤓ por episodio solo si hay fuente; etiqueta de minutos de «Seguir viendo» sin cortar.

## 5. Lo que falta

1. **Reproductor (reproducir, pausar, salir) y progreso de principio a fin.** El agente anterior no lo hizo: todas las fuentes de la cuenta eran torrents de una película en cartelera y no las lanzó. Lo tiene que hacer el usuario en el emulador; el agente solo comprueba después que el progreso aparece en «Seguir viendo».
2. **Duda abierta: el progreso de «La Odisea» desapareció.** El 15-11 la fila «Seguir viendo» la mostraba (0:21 de 2 h 53) y sobrevivió a reinstalar y reabrir la app. El 16-11, tras reiniciar el emulador, la fila no sale y la ficha dice «Play». El agente no pulsó ⋮ ni quitó nada. No se sabe si lo quitó el usuario, si la sincronización descarta progresos tan cortos o si se perdió al apagar el emulador. Comprobar con un progreso más largo antes de darlo por fallo.
3. **«Reproducir» de la cabecera con fuentes reales**: no visto (cambia el progreso de un título; preguntar antes).
4. **«Porque viste…» y pestaña Similares**: no vistas. Los similares salen de Simkl, Trakt o TMDB (`MetaDetailsRepository`); TMDB necesita clave (`TMDB_API_KEY` en `local.properties`, hoy vacía, o la que el usuario ponga en Ajustes). Hace falta una de las tres cosas en la cuenta.
5. **Hoja de valoración**: necesita Trakt o Simkl conectado. **✕ con varias fichas apiladas**: depende de Similares.
6. **Cerrar sesión de la cuenta** y comprobar que no queda nada: preguntar antes.
7. **Descargar definitivo**: hoy abre la lista de fuentes de Nuvio. Falta la decisión del usuario (idea: debrid).
8. Diferencias con los bocetos que quedan: avatar redondo (boceto cuadrado), sin etiqueta «HD», sin duración por episodio si el complemento no la da, títulos de fila y texto del botón grande los pone NuvioMobile. B2 (Similares) y B3 (elegir fuente) sin comparar.
9. No verificado: iOS (el actual de compartir está escrito sin compilar; la marca girada tampoco se ha visto en iOS), compilación `release`, tableta. La variante `playstore` **sí compila** en debug (`:androidApp:assemblePlaystoreDebug`), pero no se ha instalado ni abierto.
10. El informe y este traspaso hay que mantenerlos al día: nuevo apartado en el informe por cada tanda, capturas en `mobile/capturas/` a mitad de tamaño en JPG (`ffmpeg -i x.png -vf scale=iw/2:ih/2 -q:v 4 x.jpg`).

## 6. Fase 3 (16-11-2026): normas añadidas y estado

- **Mismos nombres que la tele** para todo lo portado (claves, identificadores, valores). Almacén propio por perfil: `NotflixProfileStorage` (Android: preferencias `notflix_profile_<id>`; las claves dentro son las de la tele). No conectar ninguna sincronización propia de Notflix todavía.
- **Cuenta:** «Prueba1» es una cuenta de prueba, no la personal. La contraseña la escribe el usuario; antes de cambiar progreso o cerrar sesión, preguntar. El progreso de «La Odisea» lo borró Claude desde la tele (15-11); **no era un fallo del móvil** (punto 2 del apartado 5, cerrado).
- Tocar el perfil ya activo en «¿Quién está viendo?» no hace nada; la flecha ← vuelve a la app.
- Al probar en el emulador, `adb` con rutas: `MSYS_NO_PATHCONV=1`. Coordenadas de `uiautomator` = pantalla real (1080×2400); las miniaturas guardadas son la mitad.
- **Paso 1 (lista de prioridad): hecho.** Pruebas sí; pantalla sí (ajustes y persistencia); aplicada al reproducir: esperando al promotor.
- **Paso 2 (ocultos): hecho.** `hidden_changes` no existe en la tele; formato del promotor. Pruebas sí, pantalla sí. Los ajustes propios de Notflix (ocultos; edad y botones del reproductor después) están en Ajustes → Apariencia → sección «Notflix» (`NotflixAppearanceSetting.kt`). Textos de la tele: se copian a `notflix_strings.xml` (en y es) con prefijo `notflix_tv_<nombre de la tele>`; las comillas `\"` se escriben sin barra (Compose no las desescapa).
- **Paso 3 (edad): hecho.** Clave `level`. Pruebas sí; pantalla sí (límites +12 y TP); PIN y ficha bloqueada solo por prueba unitaria. La clasificación sin dato en el catálogo se pide a la ficha del título en segundo plano (sin caché de 30 días: diferencia con la tele). Nuevo almacén: `NotflixProfileStorage.remove`.
- **Paso 4 (botones del reproductor): hecho salvo verlo en el reproductor real (esperando al promotor: sin fuente reproducible en la cuenta de prueba).** Clave `notflix_player_buttons`. Ajustes → Apariencia → «Notflix».
- **Seguridad (revisión automática del paso 3):** el PIN del perfil principal se pide al cambiar el límite, al pasar a apariencia Nuvio con límite y al cambiar de perfil desde cualquier sitio (el origen es `MainAppContent.kt`). Pendiente de decisión del promotor: alias de una letra («A», «T», «L») que mapean a TP (igual que la tele).
- **Cuidado con los toques por coordenadas en Ajustes → Apariencia:** un toque mal dirigido cambió el tema una vez (restaurado a «White»). Usa siempre `ui.sh`/uiautomator para localizar antes de tocar.
- **Paso 5 (¿Sigues viendo?, recomendaciones, Porque viste…): hecho en reglas, ajustes y pantallas con pruebas.** Claves `still_watching_enabled`, `still_watching_episode_threshold`, `post_play_recommendations_enabled`. **Esperando al promotor** para verlo en el reproductor real y para «Porque viste…»/Similares: clave TMDB en `mobile/local.properties` (nunca se sube) y un título reproducible.
- **Paso 6 (textos): hecho y visto en inglés y en español.** Textos de pantallas de Nuvio que enseña la apariencia Notflix: `notflixText(nuvio, notflix)` (`appearance/NotflixText.kt`).
- **Paso 7 (Mi Notflix): hecho y visto en vertical y horizontal.**
- **Paso 8: hecho** avatar cuadrado y títulos «catálogo · complemento». Pendientes con motivo: «HD», Similares (TMDB, otra fase), hoja «Elegir fuente», texto del botón grande. Decisiones del promotor (16-11): Descargar se queda como está; alias de edad igual que la tele; clave TMDB en otra fase.
- **Paso 9: cierre.** 2.237 pruebas, los 8 fallos conocidos. Tabla final y estado del emulador en el informe, apartado 11.9. Pendientes para la siguiente fase: ver el reproductor real (botones, ¿Sigues viendo?, recomendaciones, prioridad aplicada) con una fuente HTTP o debrid; clave TMDB para «Porque viste…» y Similares; «HD»; hoja «Elegir fuente»; texto del botón grande; listas en la nube en Mi Notflix.
- **Revisión de los pasos 1–9 (17-11): hecha** (informe, apartado 12). `NotflixProfileStorage` guarda ahora con los **tipos de la tele**: `hidden_keys` conjunto de textos; `still_watching_enabled` y `post_play_recommendations_enabled` sí/no; `still_watching_episode_threshold` número; el resto texto. Toda clave nueva debe usar el tipo que tiene en la tele.
- **10.0 (pantallas, no ventanas): hecho.** Para una lista o un ajuste con varias opciones usa `NotflixFullScreen`/`NotflixChoiceScreen` (`shell/NotflixFullScreen.kt`); ventanas solo para confirmar y para pulsaciones largas.
- **10.1 (ocultos con pósteres): hecho y visto.** El estado «pantalla abierta» va en `NotflixOpenScreens`, nunca dentro de la página (el giro la reconstruye). Ojo en el emulador: `accelerometer_rotation` vuelve a 1 tras reiniciarlo; ponlo a 0 antes de `user_rotation`.
- **10.2 (tráiler): hecho; reproducción no vista** (YouTube 429 desde la red del emulador). Idioma TMDB = idioma de la app (`tmdb/NotflixTmdbLanguage.kt`).
- **10.3 (banner rotatorio): hecho y visto.**
- **10.4 (idiomas): hecho para los 27 idiomas de NuvioMobile;** los 12 que tiene la tele y no el móvil, el promotor dijo «Dejarlos para otra fase». Para añadir un texto nuevo: inglés y español a mano y los demás con la traducción de la tele si existe (script usado: se describe en el informe 13.4).
- **10.5 (claves): hecho.** Trakt: ID de Notflix por defecto en `composeApp/build.gradle.kts`, secret vacío; la app de Trakt de Notflix no acepta enlaces de vuelta, así que el móvil entra con **código de dispositivo, como la tele** (`trakt/NotflixTraktDevice.kt`). TMDB: clave desde `mobile/local.properties`; activado por defecto con apariencia Notflix solo si hay clave. Entrar en Trakt de verdad, Similares y «Porque has visto…» con clave: **esperando al promotor**.
- **10.6 (filas del Inicio): hecho.** Orden de la tele; «Porque has visto…» con el ancla y filtros de la tele; «En emisión esta semana» (`home/NotflixAiring.kt`, solo con «Separar próximos», como la tele); fila «Crear Notflix Inicio» (`home/NotflixHomeCollection.kt`). Sin ver en pantalla: las dos filas (faltan datos/claves) y crear la colección en Prueba1 (**esperando al promotor**: subiría a la cuenta).
- **10.7 (ficha): hecho.** Logo del título; bloque de Wikipedia de la tele (solo compilación full, mismo límite 30 peticiones/6 títulos por dispositivo) con interruptor `wikipedia_enabled` por perfil; pulsación larga en temporada → marcar vista (hoja de Nuvio); botón aleatorio (solo con el ajuste «Aleatorio» de Nuvio, apagado por defecto como en la tele; sin ver: **esperando al promotor**).
- **10.8 (reproducción): revisado.** Única diferencia de valores: «reutilizar el último enlace» (tele activado/168 h); con apariencia Notflix ya usa esos valores por defecto (`player/NotflixPlaybackDefaults.kt`). Tabla en el informe 13.8. No visto en pantalla (no hay fuente que arranque en el emulador).
- **10.9 (calendario): hecho.** `calendar/NotflixCalendar*.kt`, fila «Calendario» en Mi Notflix; Trakt si hay cuenta, si no los próximos de Nuvio; 30 días. Visto vacío; con estrenos solo prueba unitaria.
- **10.10 (novedades y actualizador): hecho.** Actualizador con la regla M54 de la tele (`updater/NotflixUpdateSource.kt`; repositorio por `notflixGithubOwner`/`notflixGithubRepo` o `NOTFLIX_GITHUB_OWNER`/`NOTFLIX_GITHUB_REPO`, hoy vacío: **esperando al promotor**). «Novedades» una vez por versión (`updater/NotflixWhatsNew.kt`, lista en `notflix_whats_new.xml`).
- **10.11 (cierre): hecho.** Tabla final en el informe 13.11. Tráiler visto reproduciéndose; fondo negro a pantalla completa con apariencia Notflix. **Esperando al promotor:** entrar en Trakt; `TMDB_API_KEY` en `mobile/local.properties`; repositorio público de Notflix para el actualizador.
- **Hecho con permiso (13.12):** «Notflix Inicio» creada en Prueba1 (y subida); el Inicio Notflix ahora muestra las colecciones; «Aleatorio» encendido y visto.
- **13.13:** Cinemeta instalado en Prueba1 (con permiso). «Notflix Inicio» se ve como filas propias (una por carpeta, sin cabecera), como en la tele.
