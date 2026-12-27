package com.nuvio.tv.cameras

import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Finds cameras on the home network the standard way (ONVIF: Hikvision, Dahua, Reolink, Tapo, Amcrest, Axis and most
 * others), then asks one for its stream with its login. Taken from Glassio (GPL-3.0, github.com/mohammadmrh12/glassio)
 * and changed to fit here.
 */
internal object OnvifCameras {
    class Found(val address: String, val service: String, val name: String)

    /** The camera refused the name and password. */
    class WrongLogin : Exception()

    private const val TAG = "OnvifCameras"
    private const val SEARCH_MS = 3_000
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(4, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS).build()
    }

    /** Asks the network which cameras are there; takes about 3 seconds. */
    suspend fun find(): List<Found> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, Found>()
        runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = 400
                val question = searchMessage().toByteArray()
                repeat(2) {
                    socket.send(DatagramPacket(question, question.size, InetAddress.getByName("239.255.255.250"), 3702))
                }
                val end = System.nanoTime() + SEARCH_MS * 1_000_000L
                val buffer = ByteArray(65_536)
                while (System.nanoTime() < end) {
                    val answer = DatagramPacket(buffer, buffer.size)
                    try { socket.receive(answer) } catch (_: SocketTimeoutException) { continue }
                    val address = answer.address.hostAddress ?: continue
                    readAnswer(address, String(answer.data, 0, answer.length))?.let { found[address] = it }
                }
            }
        }.onFailure { Log.w(TAG, "camera search", it) }
        found.values.toList()
    }

    internal fun readAnswer(address: String, xml: String): Found? {
        val service = Regex("<[^>]*XAddrs>([^<]+)<").find(xml)?.groupValues?.get(1)?.trim()
            ?.split(' ')?.firstOrNull { it.startsWith("http") } ?: return null
        val scopes = Regex("<[^>]*Scopes>([^<]+)<", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1).orEmpty()
        val name = listOf("name", "hardware").firstNotNullOfOrNull { Regex("onvif://www.onvif.org/$it/(\\S+)").find(scopes)?.groupValues?.get(1) }
        return Found(address, service, name?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) } ?: address)
    }

    /**
     * [found]'s cameras with their streams, the login put into each link: one for a camera, one for every channel of a
     * recorder. Throws [WrongLogin], or another exception when it gives no stream.
     */
    suspend fun cameras(found: Found, user: String, password: String): List<Camera> = withContext(Dispatchers.IO) {
        val media = try {
            val answer = ask(found.service, """<GetCapabilities xmlns="$DEVICE"><Category>Media</Category></GetCapabilities>""", user, password)
            Regex("<[^>]*Media>.*?<[^>]*XAddr>([^<]+)<", RegexOption.DOT_MATCHES_ALL).find(answer)?.groupValues?.get(1)
        } catch (e: WrongLogin) { throw e } catch (_: Exception) { null }
            ?: found.service.replace("device_service", "media_service")
        val streams = mainStreams(ask(media, """<GetProfiles xmlns="$MEDIA"/>""", user, password))
        check(streams.isNotEmpty()) { "no stream profile" }
        val cameras = streams.mapIndexedNotNull { index, token ->
            runCatching { streamLink(media, token, user, password) }.onFailure { Log.w(TAG, "camera channel", it) }.getOrNull()
                ?.let { Camera(if (streams.size > 1) "${found.name} ${index + 1}" else found.name, it) }
        }
        check(cameras.isNotEmpty()) { "no stream link" }
        cameras
    }

    /** The profile to play for each video input: a camera has a main stream and smaller ones, and the biggest wins. */
    internal fun mainStreams(xml: String): List<String> {
        class Profile(val token: String, val source: String, val pixels: Int)
        fun String.block(tag: String) = Regex("<([\\w-]+:)?$tag\\b.*?</([\\w-]+:)?$tag>", RegexOption.DOT_MATCHES_ALL).find(this)?.value.orEmpty()
        fun String.number(tag: String) = Regex("<([\\w-]+:)?$tag>(\\d+)<").find(this)?.groupValues?.get(2)?.toIntOrNull() ?: 0
        return Regex("<([\\w-]+:)?Profiles\\b([^>]*)>(.*?)</([\\w-]+:)?Profiles>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { match ->
            val token = Regex("token=\"([^\"]+)\"").find(match.groupValues[2])?.groupValues?.get(1) ?: return@mapNotNull null
            val body = match.groupValues[3]
            val source = Regex("<([\\w-]+:)?SourceToken>([^<]+)<").find(body.block("VideoSourceConfiguration"))?.groupValues?.get(2)?.trim()
            val picture = body.block("VideoEncoderConfiguration")
            Profile(token, source ?: token, picture.number("Width") * picture.number("Height"))
        }.groupBy { it.source }.values.mapNotNull { inputs -> inputs.maxByOrNull { it.pixels }?.token }
    }

    private fun streamLink(media: String, token: String, user: String, password: String): String {
        val answer = ask(
            media,
            """<GetStreamUri xmlns="$MEDIA"><StreamSetup><Stream xmlns="$SCHEMA">RTP-Unicast</Stream><Transport xmlns="$SCHEMA"><Protocol>RTSP</Protocol></Transport></StreamSetup><ProfileToken>${xml(token)}</ProfileToken></GetStreamUri>""",
            user, password
        )
        val link = Regex("<[^>]*Uri>([^<]+)<").find(answer)?.groupValues?.get(1)?.trim()?.replace("&amp;", "&") ?: error("no stream link")
        return withLogin(link, user, password)
    }

    internal fun withLogin(link: String, user: String, password: String): String {
        if (user.isBlank() || '@' in link.substringAfter("://").substringBefore('/')) return link
        fun part(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")
        return link.replaceFirst("://", "://${part(user)}:${part(password)}@")
    }

    private fun ask(url: String, body: String, user: String, password: String): String {
        val message = """<?xml version="1.0" encoding="UTF-8"?><s:Envelope xmlns:s="http://www.w3.org/2003/05/soap-envelope">${login(user, password)}<s:Body>$body</s:Body></s:Envelope>"""
        val request = Request.Builder().url(url).post(message.toRequestBody("application/soap+xml; charset=utf-8".toMediaType())).build()
        return client.newCall(request).execute().use { answer ->
            val text = answer.body?.string().orEmpty()
            if (answer.code == 401 || "NotAuthorized" in text) throw WrongLogin()
            check(answer.isSuccessful) { "camera answered HTTP ${answer.code}" }
            text
        }
    }

    /** ONVIF's login: the password goes as a digest, never as it is. */
    private fun login(user: String, password: String): String {
        if (user.isBlank()) return ""
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val created = Instant.now().toString()
        val digest = MessageDigest.getInstance("SHA-1").digest(nonce + created.toByteArray() + password.toByteArray())
        fun text(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return """<s:Header><Security xmlns="$SECURITY-secext-1.0.xsd"><UsernameToken><Username>${xml(user)}</Username><Password Type="$TOKEN_PROFILE#PasswordDigest">${text(digest)}</Password><Nonce EncodingType="$SOAP_SECURITY#Base64Binary">${text(nonce)}</Nonce><Created xmlns="$SECURITY-utility-1.0.xsd">$created</Created></UsernameToken></Security></s:Header>"""
    }

    private fun xml(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun searchMessage() =
        """<?xml version="1.0" encoding="UTF-8"?><e:Envelope xmlns:e="http://www.w3.org/2003/05/soap-envelope" xmlns:w="http://schemas.xmlsoap.org/ws/2004/08/addressing" xmlns:d="http://schemas.xmlsoap.org/ws/2005/04/discovery" xmlns:dn="http://www.onvif.org/ver10/network/wsdl"><e:Header><w:MessageID>uuid:${UUID.randomUUID()}</w:MessageID><w:To e:mustUnderstand="true">urn:schemas-xmlsoap-org:ws:2005:04:discovery</w:To><w:Action e:mustUnderstand="true">http://schemas.xmlsoap.org/ws/2005/04/discovery/Probe</w:Action></e:Header><e:Body><d:Probe><d:Types>dn:NetworkVideoTransmitter</d:Types></d:Probe></e:Body></e:Envelope>"""

    private const val DEVICE = "http://www.onvif.org/ver10/device/wsdl"
    private const val MEDIA = "http://www.onvif.org/ver10/media/wsdl"
    private const val SCHEMA = "http://www.onvif.org/ver10/schema"
    private const val SECURITY = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-wssecurity"
    private const val TOKEN_PROFILE = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0"
    private const val SOAP_SECURITY = "http://docs.oasis-open.org/wss/2004/01/oasis-200401-wss-soap-message-security-1.0"
}
