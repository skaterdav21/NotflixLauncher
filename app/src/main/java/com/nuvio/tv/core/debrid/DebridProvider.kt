package com.nuvio.tv.core.debrid

import com.nuvio.tv.BuildConfig
import com.nuvio.tv.domain.model.DebridSettings

data class DebridProvider(
    val id: String,
    val displayName: String,
    val shortName: String,
    val visibleInUi: Boolean = true,
    val authMethod: DebridProviderAuthMethod = DebridProviderAuthMethod.ApiKey,
    val capabilities: Set<DebridProviderCapability> = emptySet()
)

data class DebridServiceCredential(
    val provider: DebridProvider,
    val apiKey: String
)

enum class DebridProviderCapability {
    ClientResolve,
    LocalTorrentCacheCheck,
    LocalTorrentResolve,
    CloudLibrary
}

enum class DebridProviderAuthMethod {
    ApiKey,
    DeviceCode
}

object DebridProviders {
    const val TORBOX_ID = "torbox"
    const val PREMIUMIZE_ID = "premiumize"
    const val REAL_DEBRID_ID = "realdebrid"
    const val ALL_DEBRID_ID = "alldebrid"

    val Torbox = DebridProvider(
        id = TORBOX_ID,
        displayName = "Torbox",
        shortName = "TB",
        authMethod = DebridProviderAuthMethod.DeviceCode,
        capabilities = setOf(
            DebridProviderCapability.ClientResolve,
            DebridProviderCapability.LocalTorrentCacheCheck,
            DebridProviderCapability.LocalTorrentResolve,
            DebridProviderCapability.CloudLibrary
        )
    )

    val Premiumize = DebridProvider(
        id = PREMIUMIZE_ID,
        displayName = "Premiumize",
        shortName = "PM",
        authMethod = if (BuildConfig.PREMIUMIZE_CLIENT_ID.isNotBlank()) {
            DebridProviderAuthMethod.DeviceCode
        } else {
            DebridProviderAuthMethod.ApiKey
        },
        capabilities = setOf(
            DebridProviderCapability.ClientResolve,
            DebridProviderCapability.LocalTorrentCacheCheck,
            DebridProviderCapability.LocalTorrentResolve,
            DebridProviderCapability.CloudLibrary
        )
    )

    val RealDebrid = DebridProvider(
        id = REAL_DEBRID_ID,
        displayName = "Real-Debrid",
        shortName = "RD",
        authMethod = DebridProviderAuthMethod.DeviceCode,
        capabilities = setOf(DebridProviderCapability.CloudLibrary)
    )

    val AllDebrid = DebridProvider(
        id = ALL_DEBRID_ID,
        displayName = "AllDebrid",
        shortName = "AD",
        authMethod = DebridProviderAuthMethod.DeviceCode,
        capabilities = setOf(DebridProviderCapability.CloudLibrary)
    )

    private val registered = listOf(Torbox, Premiumize, RealDebrid, AllDebrid)

    fun all(): List<DebridProvider> = registered

    /** The ones the Nuvio account keeps the key of: it doesn't know AllDebrid, whose key stays on the device. */
    fun accountSynced(): List<DebridProvider> = registered - AllDebrid

    fun visible(): List<DebridProvider> = registered.filter { it.visibleInUi }

    fun byId(id: String?): DebridProvider? {
        val normalized = id?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return registered.firstOrNull { it.id.equals(normalized, ignoreCase = true) }
    }

    /** Whether a stream from this service can be opened here; AllDebrid is there for its cloud files only. */
    fun isSupported(id: String?): Boolean = byId(id).let { it != null && it != AllDebrid }

    fun isVisible(id: String?): Boolean = byId(id)?.visibleInUi == true

    fun instantName(id: String?): String = "${displayName(id)} Instant"

    fun addonId(id: String?): String =
        "debrid:${byId(id)?.id ?: id?.trim().orEmpty().ifBlank { "unknown" }}"

    fun displayName(id: String?): String {
        return byId(id)?.displayName ?: id.toFallbackDisplayName()
    }

    fun shortName(id: String?): String {
        return byId(id)?.shortName ?: id?.trim()?.takeIf { it.isNotBlank() }?.uppercase().orEmpty()
    }

    fun configuredServices(settings: DebridSettings): List<DebridServiceCredential> =
        registered.mapNotNull { provider ->
            settings.apiKeyFor(provider.id)
                .trim()
                .takeIf { provider.visibleInUi && it.isNotBlank() }
                ?.let { apiKey -> DebridServiceCredential(provider, apiKey) }
        }

    fun configuredResolverServices(settings: DebridSettings): List<DebridServiceCredential> =
        configuredServices(settings).filter { credential -> credential.provider.resolvesStreams }

    fun preferredResolverService(settings: DebridSettings): DebridServiceCredential? {
        val services = configuredResolverServices(settings)
        if (services.isEmpty()) return null
        val preferredId = byId(settings.preferredResolverProviderId)?.id
        return services.firstOrNull { it.provider.id == preferredId } ?: services.firstOrNull()
    }

    fun configuredSourceNames(settings: DebridSettings): List<String> {
        return configuredServices(settings).map { instantName(it.provider.id) }
    }

    private fun String?.toFallbackDisplayName(): String {
        val value = this?.trim()?.takeIf { it.isNotBlank() } ?: return "Debrid"
        return value
            .replace('-', ' ')
            .replace('_', ' ')
            .split(' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.lowercase().replaceFirstChar { it.titlecase() }
            }
            .ifBlank { "Debrid" }
    }
}

/** Whether it can open streams, and not only its own cloud files. */
val DebridProvider.resolvesStreams: Boolean
    get() = supports(DebridProviderCapability.ClientResolve) || supports(DebridProviderCapability.LocalTorrentResolve)

fun DebridProvider.supports(capability: DebridProviderCapability): Boolean =
    capability in capabilities
