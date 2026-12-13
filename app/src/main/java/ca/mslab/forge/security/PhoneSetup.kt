package ca.mslab.forge.security

import ca.mslab.forge.data.KandevApi
import ca.mslab.forge.data.SavedConnection
import ca.mslab.forge.data.digest
import ca.mslab.forge.data.routing.*
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val random = SecureRandom()
private fun randomKey() = ByteArray(32).also(random::nextBytes)
private fun ByteArray.encoded() = Base64.getUrlEncoder().withoutPadding().encodeToString(this)
private fun String.decoded() = Base64.getUrlDecoder().decode(this)
private val secret = Regex("[A-Za-z0-9_-]{43}")

/** Only export direct routes. Cloudflare credentials must be freshly issued for the recipient. */
internal fun SavedConnection.forNewPhone(remote: RemoteEnrollment? = null): SavedConnection {
    if (remote == null && access == null) return copy(mode = RouteMode.Automatic, cacheIdentity = null)
    val direct = if (access == null) DirectRoute(url, token) else null
    val lan = local ?: direct?.takeIf { primaryKind(it.url, null) == RouteMode.Local }
    val vpn = tailscale ?: direct?.takeIf { primaryKind(it.url, null) == RouteMode.Tailscale }
    if (remote != null) {
        if (access != null) {
            require(remote.access.clientId != access.clientId && remote.access.clientSecret != access.clientSecret)
            require(remote.token != token && KandevApi.validateServerUrl(remote.server) == KandevApi.validateServerUrl(url))
        }
        require(remote.workspaceAnchor == null || remote.workspaceAnchor == workspaceAnchor)
        return SavedConnection(remote.server, remote.token, remote.access, lan, vpn, workspaceAnchor = workspaceAnchor)
    }
    val first = direct ?: requireNotNull(lan ?: vpn)
    return SavedConnection(first.url, first.token, local = lan?.takeUnless { it == first },
        tailscale = vpn?.takeUnless { it == first }, workspaceAnchor = workspaceAnchor)
}

@Serializable
internal data class PhoneSetup(val profile: SavedConnection, val relay: String, val credential: String) {
    val deviceId get() = digest(credential).take(32)

    fun validate(): PhoneSetup {
        KandevApi.validateServerUrl(relay)
        require(secret.matches(credential) && profile.cacheIdentity == null && profile.mode == RouteMode.Automatic)
        require(profile.serverRoutes().isNotEmpty())
        require(!profile.workspaceAnchor.isNullOrBlank() || (profile.local == null && profile.tailscale == null))
        profile.access?.let { RemoteEnrollment(profile.url, profile.token, it).validate() }
        return this
    }

    fun seal(): SealedSetup {
        validate()
        val key = randomKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"))
        val data = cipher.doFinal(Json.encodeToString(this).toByteArray())
        return SealedSetup(key.encoded(), (cipher.iv + data).encoded(), digest(credential))
    }

    companion object {
        fun create(profile: SavedConnection, relay: String) = PhoneSetup(profile, relay, randomKey().encoded())
    }
}

internal data class SealedSetup(val key: String, val envelope: String, val credentialHash: String)

@Serializable
internal data class Invitation(val forge: Int, val relay: String, val ticket: String, val key: String) {
    fun open(envelope: String): PhoneSetup {
        require(envelope.length in 40..12000)
        val bytes = envelope.decoded()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.decoded(), "AES"), GCMParameterSpec(128, bytes, 0, 12))
        val clear = cipher.doFinal(bytes, 12, bytes.size - 12)
        val setup = Json.decodeFromString<PhoneSetup>(clear.toString(Charsets.UTF_8)).validate()
        require(setup.relay == relay)
        return setup
    }

    companion object {
        fun parse(value: String): Invitation {
            require(value.length <= 2048)
            val invite = Json.decodeFromString<Invitation>(value)
            require(invite.forge == 1 && secret.matches(invite.ticket) && secret.matches(invite.key))
            KandevApi.validateServerUrl(invite.relay)
            return invite
        }
    }
}
