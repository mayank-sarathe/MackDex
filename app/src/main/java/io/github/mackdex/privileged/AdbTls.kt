package io.github.mackdex.privileged

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.conscrypt.Conscrypt
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPair
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * TLS for the two Wireless debugging services. The device recognises a paired computer by the
 * certificate it presents, so MackDex builds one from the same RSA key it signs adb logins with.
 */
internal object AdbTls {
    private const val ALIAS = "mackdex"

    @Volatile private var cached: Pair<KeyPair, SSLContext>? = null

    /**
     * Built once per key. Making the certificate means an RSA signature and a new Conscrypt provider, which
     * was repeated for every command sent over Wireless debugging.
     */
    @Synchronized fun context(key: KeyPair): SSLContext {
        cached?.let { if (it.first === key) return it.second }
        return build(key).also { cached = key to it }
    }

    private fun build(key: KeyPair): SSLContext {
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(key.private)
        val built = X509v3CertificateBuilder(
            X500Name("CN=00"), BigInteger.ONE, Date(0), Date(2461449600L * 1000), Locale.ROOT,
            X500Name("CN=00"), SubjectPublicKeyInfo.getInstance(key.public.encoded)
        ).build(signer)
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(built.encoded)) as X509Certificate

        val keyManager = object : X509ExtendedKeyManager() {
            override fun chooseClientAlias(keyTypes: Array<out String>, issuers: Array<out Principal>?, socket: Socket?) =
                if (keyTypes.contains("RSA")) ALIAS else null
            override fun getCertificateChain(alias: String?) = if (alias == ALIAS) arrayOf(cert) else null
            override fun getPrivateKey(alias: String?): PrivateKey? = if (alias == ALIAS) key.private else null
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = null
            override fun getServerAliases(keyType: String, issuers: Array<out Principal>?) = null
            override fun chooseServerAlias(keyType: String, issuers: Array<out Principal>?, socket: Socket?) = null
        }
        // The device presents a throw-away certificate, so there is nothing to check it against.
        val trustAll = object : X509ExtendedTrustManager() {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {}
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {}
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) {}
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }
        return SSLContext.getInstance("TLSv1.3", Conscrypt.newProvider()).apply {
            init(arrayOf(keyManager), arrayOf(trustAll), null)
        }
    }
}
