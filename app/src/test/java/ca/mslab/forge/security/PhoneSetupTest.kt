package ca.mslab.forge.security

import ca.mslab.forge.data.SavedConnection
import ca.mslab.forge.data.routing.DirectRoute
import ca.mslab.forge.data.routing.serverRoutes
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PhoneSetupTest {
    private val relay = "http://192.168.1.55:38430"
    private val lan = SavedConnection("http://192.168.1.55", "")
    private val ticket = "x".repeat(43)

    @Test fun lanNeedsNeitherAccessNorApiToken() {
        assertEquals(lan, lan.forNewPhone())
        val setup = PhoneSetup.create(lan, relay)
        val sealed = setup.seal()
        val code = Invitation.parse(Json.encodeToString(Invitation(1, relay, ticket, sealed.key)))
        assertEquals(setup, code.open(sealed.envelope))
        assertEquals(setup.deviceId, sealed.credentialHash.take(32))
        assertFalse(Json.encodeToString(code).contains(setup.credential))
        assertThrows(Exception::class.java) { code.open("AAAA" + sealed.envelope.drop(4)) }
        assertThrows(Exception::class.java) { code.copy(relay = "https://another.example").open(sealed.envelope) }
    }

    @Test fun qrRoundTripContainsOnlyTheInvitation() {
        val setup = PhoneSetup.create(lan.copy(token = "synthetic-api-token"), relay)
        val sealed = setup.seal()
        val raw = Json.encodeToString(Invitation(1, relay, ticket, sealed.key))
        val matrix = QRCodeWriter().encode(raw, BarcodeFormat.QR_CODE, 720, 720)
        val pixels = IntArray(720 * 720) { if (matrix[it % 720, it / 720]) 0 else 0xffffff }
        val source = RGBLuminanceSource(720, 720, pixels)
        val scanned = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
        assertFalse(scanned.contains(setup.profile.token))
        assertFalse(scanned.contains(setup.credential))
        assertEquals(setup, Invitation.parse(scanned).open(sealed.envelope))
    }

    @Test fun recipientGetsFreshRemoteCredentialsAndNoCacheIdentity() {
        val old = SavedConnection("https://remote.example", "a".repeat(43),
            AccessCredential("old.access", "o".repeat(64)), DirectRoute(lan.url),
            DirectRoute("http://100.64.1.5"), workspaceAnchor = "w", cacheIdentity = "old")
        val direct = old.forNewPhone()
        assertNull(direct.access)
        assertNull(direct.cacheIdentity)
        assertEquals(2, direct.serverRoutes().size)
        val remote = RemoteEnrollment(old.url, "b".repeat(43), AccessCredential("new.access", "n".repeat(64)))
        assertEquals(3, old.forNewPhone(remote).serverRoutes().size)
        assertThrows(Exception::class.java) { old.forNewPhone(remote.copy(access = old.access!!)) }
        assertThrows(Exception::class.java) { old.copy(local = null, tailscale = null).forNewPhone() }
    }

    @Test fun rejectUnsafeOrAmbiguousSetup() {
        val invite = Invitation(1, "http://public.example", ticket, ticket)
        assertThrows(Exception::class.java) { Invitation.parse(Json.encodeToString(invite)) }
        assertThrows(Exception::class.java) { Invitation.parse(Json.encodeToString(invite.copy(relay = relay, forge = 2))) }
        for (profile in listOf(lan.copy(token = "a\nb"), lan.copy(cacheIdentity = "foreign"),
            lan.copy(tailscale = DirectRoute("http://100.64.1.5")), lan.copy(url = "https://example.org/path"))) {
            assertThrows(Exception::class.java) { PhoneSetup.create(profile, relay).validate() }
        }
    }

    @Test fun operatorFileFromNodeDecryptsOnAndroid() {
        val code = Invitation(1, relay, ticket, "hZyaIeuLiQV30inXecJ-9M3QpQXvsHWkb3huhOsY3sU")
        val setup = code.open("VeEH7GhcF7aWMzGUzr0hTJNhrfA7909A1gpmS0nXZvkFVYPhEnL0vC5T-5wMn4bn1tYg3-Xd3GLPUytbS7Y6W27-Dz4Ywix01a8ZoUT7n7AHjA73IYLTIjrKA4zCIxrdq9_L9vlob-KOAk80dXeDbTs8WgUrZtpywFa66wVH0AoVDjaJyir0YCfIJXCW2KW6c_HQL-2LOwrdebtvj5WuwErXXe0JqSiMI1CA9Bs5dUVgTsBOlF8")
        assertEquals(lan.copy(token = "example"), setup.profile)
        assertEquals("946b071224fab976497d53f308374b96", setup.deviceId)
    }
}
