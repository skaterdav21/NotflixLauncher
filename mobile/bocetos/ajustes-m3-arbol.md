# M3 — propuesta del árbol de Ajustes del móvil

| Campo | Valor |
|---|---|
| Estado | Boceto aprobado por el promotor el 18-11-2026 («Si, continúa»). Implementación candidata local para revisión en el informe 17. |
| Ejecutor / fecha | Sol / 18-11-2026 |
| Referencia | M3, traspaso general 6.4; diseño aprobado de TV M72 y catálogo real de la tele. |

## Qué se propone

Las mismas siete secciones, en el mismo orden y con los mismos nombres que la tele. En móvil se entra y vuelve mediante pantallas completas; en tableta hay menú lateral y contenido. Las cifras, estados y valores del boceto son ejemplos. No se ha leído una cuenta.

- En Reproducción: lo habitual arriba; gestos, motor, audio técnico y red tras Opciones avanzadas.
- En Pantalla de inicio: idioma, apariencia, tráilers y Seguir viendo. Todo lo de tráiler que sí use Notflix va a un solo sitio.
- En Sistema: actualizaciones, avisos y acceso al gestor de descargas existente. Se mantiene también su acceso desde Mi Notflix.
- En Cuentas conectadas: los servicios juntos; biblioteca/progreso y configuración propia al final, en Opciones avanzadas.
- Cada selección de varias opciones abre su pantalla. Volver conserva la fila y el desplazamiento.
- Restablecer se limita a preferencias de una sección, con confirmación; nunca borra cuenta, claves, perfiles, biblioteca o progreso. Los ajustes protegidos conservan el PIN.

## Árbol propuesto

Las listas de valores se representan como [lista]. Los últimos niveles son referencias a pantallas o controles actuales; no implican crearlos de nuevo.

```text
Ajustes
├─ Perfil y cuenta
│  ├─ Cuenta
│  │  ├─ Estado
│  │  ├─ Iniciar sesión
│  │  └─ Cerrar sesión
│  ├─ Perfiles
│  │  ├─ Perfil actual
│  │  ├─ Cambiar de perfil
│  │  ├─ Administrar perfiles
│  │  └─ PIN del perfil
│  ├─ Límite de edad
│  │  ├─ Límite
│  │  └─ Cambiar el límite
│  ├─ Títulos ocultos
│  │  └─ No hay títulos ocultos
│  └─ Ver en grupo
│     └─ Crear o unirse a una sesión
├─ Reproducción
│  ├─ Idiomas del audio
│  │  ├─ Idioma preferido [lista]
│  │  └─ Idioma secundario [lista]
│  ├─ Selección automática de fuente [lista]
│  ├─ Lista de prioridad
│  │  ├─ Complementos, en orden
│  │  ├─ Calidades, en orden
│  │  ├─ Idiomas del audio
│  │  ├─ Priorizar
│  │  └─ Solo fuentes en caché
│  ├─ Siguiente episodio automático [sí/no]
│  ├─ Saltar intro y créditos
│  │  ├─ Salto automático
│  │  └─ Segmentos que se omiten
│  ├─ Reproductor [lista]
│  ├─ Botones del reproductor
│  │  ├─ Elegir y ordenar botones
│  │  └─ Más opciones
│  └─ Opciones avanzadas
│     ├─ Fuentes
│     │  ├─ Selección de fuentes
│     │  ├─ Reutilizar el último enlace
│     │  └─ Aspecto de las fuentes
│     ├─ Audio
│     │  ├─ Salida del audio
│     │  ├─ Mezclar canales
│     │  └─ Recordar desfase de audio
│     ├─ Vídeo
│     │  └─ Opciones de vídeo
│     ├─ Búfer y red
│     │  └─ Búfer del reproductor
│     ├─ P2P
│     │  └─ Opciones de P2P
│     ├─ Reproductor externo
│     │  ├─ Aplicación preferida
│     │  ├─ Enviar subtítulos
│     │  └─ Enviar segmentos para saltar
│     ├─ Controles y gestos
│     │  ├─ Gestos táctiles [sí/no]
│     │  ├─ Mantener pulsado para acelerar [sí/no]
│     │  ├─ Velocidad al mantener pulsado [lista]
│     │  ├─ Mostrar capítulos [sí/no]
│     │  └─ Más opciones de interfaz
│     └─ Al terminar
│        ├─ ¿Sigues viendo? [sí/no]
│        ├─ Preguntar tras [lista]
│        └─ Recomendaciones al terminar [sí/no]
├─ Subtítulos
│  ├─ Idioma preferido [lista]
│  ├─ Idioma secundario [lista]
│  ├─ Subtítulos forzados [sí/no]
│  ├─ Quitar indicaciones de sonido [sí/no]
│  ├─ Tamaño [lista]
│  ├─ Color [lista]
│  ├─ Contorno [lista]
│  ├─ Posición [lista]
│  └─ Opciones avanzadas
│     ├─ Tipo de letra
│     └─ Estilo y renderizado
├─ Pantalla de inicio
│  ├─ Idioma de la app [lista]
│  ├─ Apariencia [lista]
│  ├─ Tráilers
│  │  ├─ Opciones de tráiler en la ficha
│  │  ├─ Idioma
│  │  └─ Reproducción
│  ├─ Seguir viendo
│  │  ├─ Próximos episodios
│  │  └─ Orden y presentación
│  ├─ Wikipedia [sí/no]
│  └─ Opciones avanzadas
│     ├─ Icono de la app
│     │  ├─ Icono
│     │  └─ Elegir icono
│     ├─ Contenido de inicio
│     │  └─ Contenido y filtros
│     ├─ Búsqueda
│     │  └─ Recordar búsquedas recientes [sí/no]
│     ├─ Ficha
│     │  └─ Información y presentación
│     └─ Carteles
│        └─ Personalizar carteles
├─ Cuentas conectadas
│  ├─ Trakt
│  │  ├─ Estado
│  │  └─ Conectar con código
│  ├─ Simkl
│  │  ├─ Estado
│  │  └─ Conectar con código
│  ├─ MDBList
│  │  ├─ Cuenta y listas
│  │  └─ Valoraciones
│  ├─ TMDB
│  │  ├─ Datos de los títulos
│  │  ├─ Idioma
│  │  └─ Configuración propia
│  ├─ AnimeSkip
│  │  ├─ AnimeSkip
│  │  └─ Identificador de AnimeSkip
│  ├─ Servicios debrid
│  │  └─ Servicios conectados
│  └─ Opciones avanzadas
│     ├─ Biblioteca y progreso
│     │  ├─ Origen de Mi lista
│     │  ├─ Origen del progreso
│     │  └─ Preferencias de seguimiento
│     └─ Configuración propia
│        ├─ TMDB
│        └─ Otros servicios
├─ Complementos
│  ├─ Complementos
│  │  └─ Administrar complementos
│  ├─ Catálogos de inicio
│  │  └─ Elegir y ordenar catálogos
│  ├─ Colecciones
│  │  └─ Administrar colecciones
│  ├─ Inicio Notflix
│  │  └─ Organizar Inicio Notflix
│  ├─ Servidores multimedia
│  │  └─ Administrar servidores
│  │     └─ Editar servidor
│  └─ Plugins
│     └─ Administrar plugins
└─ Sistema
   ├─ Actualizaciones
   │  ├─ Buscar actualizaciones
   │  └─ Canal de actualización
   ├─ Novedades
   │  └─ Novedades de Notflix
   ├─ Notificaciones
   │  ├─ Avisos de nuevos episodios [sí/no]
   │  └─ Permisos de notificaciones
   ├─ Descargas
   │  ├─ Descargas del dispositivo
   │  └─ Activas y completadas
   ├─ Acerca de
   │  ├─ Versión
   │  ├─ Privacidad y licencias
   │  │  └─ Licencias y atribuciones
   │  └─ Créditos
   │     └─ Colaboradores y agradecimientos
   └─ Opciones avanzadas
      ├─ Recordar último perfil [sí/no]
      ├─ Informes de errores
      ├─ Ayuda de diagnóstico
      └─ Borrar caché de Seguir viendo
```

Al final de cada una de las siete secciones: **Restablecer preferencias de esta sección**, con confirmación y las restricciones anteriores.

## Reutilización de las páginas actuales

Búsquedas recientes pasa de Contenido y descubrimiento a Pantalla de inicio → Opciones avanzadas → Búsqueda. AnimeSkip conserva su configuración; no se inventa una página de campos IntroDB.

Este mapa cubre las **35 entradas** del enum actual `SettingsPage`. La comprobación de M3 lo contrasta con `SettingsModels.kt`; todas tienen destino. Es un inventario de páginas, no la auditoría final de cada fila.

| Página actual | Destino propuesto |
|---|---|
| `Root` | Árbol de Ajustes |
| `Layout` | Pantalla de inicio → Opciones avanzadas |
| `About` | Sistema → Acerca de |
| `Account` | Perfil y cuenta → Cuenta |
| `SupportersContributors` | Sistema → Acerca de → Créditos |
| `LicensesAttributions` | Sistema → Acerca de → Privacidad y licencias |
| `Playback` | Reproducción |
| `PlaybackPlayer` | Reproducción → Opciones avanzadas |
| `PlaybackStreamSelection` | Reproducción → Opciones avanzadas → Fuentes |
| `PlaybackUpNext` | Reproducción → Opciones avanzadas → Al terminar |
| `PlaybackSkipSegments` | Reproducción → Saltar intro y créditos |
| `PlaybackInterface` | Reproducción → Opciones avanzadas → Controles y gestos |
| `PlaybackAudio` | Reproducción → Opciones avanzadas → Audio |
| `PlaybackSubtitles` | Subtítulos |
| `PlaybackVideo` | Reproducción → Opciones avanzadas → Vídeo |
| `PlaybackBuffer` | Reproducción → Opciones avanzadas → Búfer y red |
| `PlaybackP2p` | Reproducción → Opciones avanzadas → P2P |
| `Appearance` | Pantalla de inicio |
| `Streams` | Reproducción → Opciones avanzadas → Fuentes → Aspecto de las fuentes |
| `Advanced` | Sistema → Opciones avanzadas |
| `Notifications` | Sistema → Notificaciones |
| `ContinueWatching` | Pantalla de inicio → Seguir viendo |
| `PosterCustomization` | Pantalla de inicio → Opciones avanzadas → Carteles |
| `ContentDiscovery` | Complementos |
| `Addons` | Complementos → Complementos |
| `Plugins` | Complementos → Plugins |
| `MediaServers` | Complementos → Servidores multimedia |
| `MediaServer` | Complementos → Servidores multimedia → Servidor multimedia |
| `Homescreen` | Pantalla de inicio → Opciones avanzadas → Contenido de inicio |
| `MetaScreen` | Pantalla de inicio → Opciones avanzadas → Ficha |
| `Integrations` | Cuentas conectadas |
| `TmdbEnrichment` | Cuentas conectadas → TMDB |
| `MdbListRatings` | Cuentas conectadas → MDBList |
| `Debrid` | Cuentas conectadas → Servicios debrid |
| `TraktAuthentication` | Cuentas conectadas |

Los accesos externos a colecciones, catálogos, perfiles y descargas seguirán llamando a sus rutas existentes. La búsqueda actual se adaptará al árbol; no se crea otro servicio de búsqueda ni otro almacén.

## Límites que conserva la propuesta

- **Nuvio intacto:** solo la presentación Notflix cambia después del visto bueno. No se trasladan claves ni se crean almacenes.
- **Datos y permisos:** se conservan los permisos actuales del móvil, PIN, límites de edad, restricciones de reproductor externo, plataforma y distribución. No se copian a ciegas los permisos de TV.
- **Ajustes exclusivos de TV:** no se añaden intro, sonidos, apertura o tamaño de tarjetas de la tele si el móvil no los ofrece.
- **Opciones solo Nuvio:** antes de ocultar cualquier control de diseño, carteles, ficha o tema se comprobarán sus consumidores. Lo no resuelto se conserva hasta esa auditoría; el boceto no autoriza quitarlo.
- **Descargas / datos móviles:** se reutiliza `DownloadsRoute`. No se ha encontrado un ajuste actual de solo wifi en el área revisada; no se inventa uno. M4 decide vía de descarga y política de datos.
- **TMDB y sincronización:** no se promete una clave incluida ni sincronización propia funcionando en el móvil. M3 mueve lo que ya existe; la sincronización propia pertenece a M5.
- **Restablecer:** antes de implementarlo se fijará la lista exacta de preferencias de cada sección, excluyendo credenciales, datos personales y datos de otros perfiles. No se usará un borrado general.
- **Móvil en horizontal:** si la altura no permite dos columnas cómodas, se mantiene una página con desplazamiento. La tableta usa dos paneles. Las dos presentaciones deben compartir estado y retorno.

## Antes de implementar

1. Visto bueno del promotor a este árbol y a las vistas.
2. Inventario por fila y consumidores: una ubicación o un motivo comprobado para cada opción. Usar el patrón de `NotflixSettingsCatalog` de TV y su prueba.
3. Adaptación mínima de presentación y entradas existentes. Borradores, ruta, fila y desplazamiento sobreviven a giro/recreación; cambio de cuenta/perfil mantiene la invalidación de M1.
4. Recursos en las 39 variantes, reutilizando los textos de la tele cuando coincidan y manteniendo orden y marcadores.
5. Pruebas del área: inventario completo, rutas antiguas, navegación/Atrás, retorno, recreación y apariencia Nuvio. Después compilación y recorrido local acotado.

## Qué se ha comprobado en esta tanda

- Siete secciones; 35 páginas actuales mapeadas; 73 nodos de navegación de maqueta alcanzables, sin ciclos. Incluyen páginas ya existentes y listas de valores, no 72 pantallas nuevas de la app.
- Sintaxis de la maqueta con `node --check`.
- Vista en navegador a 320 px (móvil) y 760 px (tableta), sin desbordamiento horizontal observado. Los siete apartados están visibles; los contenidos largos admiten desplazamiento.
- Elegir un valor devuelve al campo con el valor y el foco actualizados; buscar «gestos» lleva a Controles y gestos.
- Capturas: `ajustes-m3-movil.jpg` y `ajustes-m3-tableta.jpg`. Son **bocetos web**, no capturas de una app Android implementada.
- No se han ejecutado Gradle, JVM/Compose de la app, emuladores ni ADB. El código, recursos y pruebas de M1/M2 se conservan por hash.

## Archivos y fuentes

- `ajustes-m3-modelo.json`: árbol y correspondencias de diseño; no es configuración de la app.
- `ajustes-m3.html`: boceto navegable independiente, con fuente de marca ya existente en el proyecto.
- `ajustes-m3-movil.jpg` / `ajustes-m3-tableta.jpg`: referencia visual.
- TV: `docs/notflix/AJUSTES-REDISENO-TV.md`; `NotflixSettingsCatalog.kt` y `NotflixSettingsCatalogTest.kt`.
- Móvil: `SettingsModels.kt`, `SettingsRootPage.kt`, `SettingsScreen.kt`, `PlaybackSettingsPage.kt`, ajustes de audio/interfaz, `NotflixAppearanceSetting.kt` y `MainAppContent.kt` para la ruta existente de descargas.

**Aprobación recibida:** el promotor indicó «Si, continúa» el 18-11-2026. La implementación y su validación están en el apartado 17 del informe. No hay commit, push ni publicación. La inspección posterior encontró un campo IntroDB existente; el informe registra su conservación en configuración avanzada, corrigiendo la conclusión inicial del boceto.
