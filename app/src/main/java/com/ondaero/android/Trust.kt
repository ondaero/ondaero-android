// SPDX-License-Identifier: GPL-3.0-or-later
package com.ondaero.android

import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSession
import javax.net.ssl.X509TrustManager
import okhttp3.OkHttpClient

/**
 * Ondaero Hub's TLS. A self-hosted hub makes its own certificate, so the phone pins its fingerprint (SHA-256 of the DER
 * certificate) instead of asking a certificate authority. The fingerprint comes from the QR code, or is learnt and
 * then proven while joining (Joining.proof), and every later connection must show that same certificate.
 * A cloud hub ([system]) has a normal public certificate: the system's trust store and host name check, as any https.
 */
object Trust {
    private val base: OkHttpClient = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).build()

    /** Checks the hub's certificate against [expected]; with none (only while joining), notes what it saw. */
    class Pin(private val expected: String?) : X509TrustManager {
        @Volatile var seen: String? = null
            private set

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            val certificate = chain?.firstOrNull() ?: throw CertificateException("No certificate")
            val got = sha256(certificate.encoded)
            seen = got
            if (!expected.isNullOrEmpty() && !same(got, expected)) {
                throw CertificateException("Not the Ondaero Hub this phone is paired with")
            }
        }

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
            throw CertificateException("Not a server")

        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()

        /** The name in the address does not matter (the hub is reached by any of its addresses); its certificate does. */
        fun matches(session: SSLSession): Boolean {
            val certificate = session.peerCertificates.firstOrNull() ?: return false
            val got = sha256(certificate.encoded)
            return if (expected.isNullOrEmpty()) got == seen else same(got, expected)
        }
    }

    fun client(pin: Pin, builder: OkHttpClient.Builder = base.newBuilder()): OkHttpClient {
        val tls = SSLContext.getInstance("TLS")
        tls.init(null, arrayOf(pin), null)
        return builder.sslSocketFactory(tls.socketFactory, pin).hostnameVerifier { _, session -> pin.matches(session) }
            .build()
    }

    /** A cloud hub's client: OkHttp's own, trusting the system's certificates and checking the host name. */
    fun system(builder: OkHttpClient.Builder = base.newBuilder()): OkHttpClient = builder.build()

    fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun same(a: String, b: String) =
        MessageDigest.isEqual(a.lowercase().toByteArray(), b.lowercase().toByteArray())
}
