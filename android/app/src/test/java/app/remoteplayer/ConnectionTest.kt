package app.remoteplayer

import app.remoteplayer.net.Candidates
import app.remoteplayer.net.Link
import app.remoteplayer.net.PinnedTrustManager
import app.remoteplayer.net.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.cert.CertificateException
import java.security.cert.X509Certificate

class ConnectionTest {
    @Test fun httpsAddressForms() {
        assertEquals("https://1.2.3.4:8688", Candidates.https("1.2.3.4", 8688))
        assertEquals("https://[2606:4700::1]:8688", Candidates.https("2606:4700::1", 8688))
        assertEquals("https://[2606:4700::1]:9000", Candidates.https("[2606:4700::1]:9000", 8688))
        assertEquals("https://[2606:4700::1]:8688", Candidates.https("[2606:4700::1]", 8688))
        assertEquals("https://home.example.com:8688", Candidates.https("home.example.com", 8688))
        assertEquals("https://home.example.com:443", Candidates.https("https://home.example.com:443/", 8688))
        assertEquals("https://100.64.1.2:8688", Candidates.https(" http://100.64.1.2 ", 8688))
        assertNull(Candidates.https("  ", 8688))
    }

    @Test fun orderIsLanThenCustomThenRemote() {
        val l = Candidates.build("http://192.168.0.150:8686/", "100.64.1.2\n\n", listOf("2607::1", "100.64.1.2"), 8688)
        assertEquals(
            listOf(
                Link("http://192.168.0.150:8686", Route.LAN),
                Link("https://100.64.1.2:8688", Route.CUSTOM),
                Link("https://[2607::1]:8688", Route.REMOTE),
            ),
            l,
        )
    }

    private fun fakeCert(der: ByteArray): X509Certificate = object : X509Certificate() {
        override fun getEncoded() = der
        override fun checkValidity() = Unit
        override fun checkValidity(date: java.util.Date?) = Unit
        override fun getVersion() = 3
        override fun getSerialNumber() = java.math.BigInteger.ONE
        override fun getIssuerDN(): java.security.Principal? = null
        override fun getSubjectDN(): java.security.Principal? = null
        override fun getNotBefore(): java.util.Date? = null
        override fun getNotAfter(): java.util.Date? = null
        override fun getTBSCertificate() = der
        override fun getSignature() = der
        override fun getSigAlgName() = ""
        override fun getSigAlgOID() = ""
        override fun getSigAlgParams(): ByteArray? = null
        override fun getIssuerUniqueID(): BooleanArray? = null
        override fun getSubjectUniqueID(): BooleanArray? = null
        override fun getKeyUsage(): BooleanArray? = null
        override fun getBasicConstraints() = -1
        override fun verify(key: java.security.PublicKey?) = Unit
        override fun verify(key: java.security.PublicKey?, sigProvider: String?) = Unit
        override fun toString() = "fake"
        override fun getPublicKey(): java.security.PublicKey? = null
        override fun hasUnsupportedCriticalExtension() = false
        override fun getCriticalExtensionOIDs(): MutableSet<String>? = null
        override fun getNonCriticalExtensionOIDs(): MutableSet<String>? = null
        override fun getExtensionValue(oid: String?): ByteArray? = null
    }

    @Test fun pinnedCertificateAccepted() {
        val der = byteArrayOf(1, 2, 3)
        val tm = PinnedTrustManager { PinnedTrustManager.fingerprint(der).uppercase() }
        tm.checkServerTrusted(arrayOf(fakeCert(der)), "ECDHE_ECDSA")
    }

    @Test fun otherCertificateRejected() {
        val tm = PinnedTrustManager { PinnedTrustManager.fingerprint(byteArrayOf(1, 2, 3)) }
        val e = runCatching { tm.checkServerTrusted(arrayOf(fakeCert(byteArrayOf(9))), "ECDHE_ECDSA") }.exceptionOrNull()
        assertTrue(e is CertificateException)
    }

    @Test fun noPinRejectsEverything() {
        val tm = PinnedTrustManager { "" }
        val e = runCatching { tm.checkServerTrusted(arrayOf(fakeCert(byteArrayOf(1))), "ECDHE_ECDSA") }.exceptionOrNull()
        assertTrue(e is CertificateException)
    }

    @Test fun lanAddressInput() {
        org.junit.Assert.assertEquals("http://192.168.1.5:8686", app.remoteplayer.net.Candidates.lanUrl(" 192.168.1.5 "))
        org.junit.Assert.assertEquals("http://192.168.1.5:8696", app.remoteplayer.net.Candidates.lanUrl("http://192.168.1.5:8696/"))
        org.junit.Assert.assertNull(app.remoteplayer.net.Candidates.lanUrl("192.168.1.5/evil"))
        org.junit.Assert.assertNull(app.remoteplayer.net.Candidates.lanUrl(""))
    }

    // 哪些失败要重新选路：连接类的算；被取消、读超时、电脑返回的错误不算
    @Test fun whichFailuresDropTheLink() {
        val c = app.remoteplayer.net.Connection
        assertTrue(c.lostConnection(java.net.ConnectException("Connection refused"), false))
        assertTrue(c.lostConnection(java.net.SocketTimeoutException("failed to connect to /192.168.1.5 (port 8686) after 6000ms"), false))
        assertTrue(c.lostConnection(java.net.SocketException("Connection reset"), false))
        assertTrue(c.lostConnection(javax.net.ssl.SSLHandshakeException("证书指纹不符"), false))
        org.junit.Assert.assertFalse(c.lostConnection(java.io.IOException("Canceled"), true))
        org.junit.Assert.assertFalse(c.lostConnection(java.net.SocketTimeoutException("timeout"), false))
        org.junit.Assert.assertFalse(c.lostConnection(app.remoteplayer.net.ApiException(500, "HTTP 500"), false))
        org.junit.Assert.assertFalse(c.lostConnection(app.remoteplayer.net.OfflineException("连不上电脑"), false))
        org.junit.Assert.assertFalse(c.lostConnection(IllegalStateException("x"), false))
    }
}
