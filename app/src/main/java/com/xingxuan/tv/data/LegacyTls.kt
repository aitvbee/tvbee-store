package com.xingxuan.tv.data

import android.content.Context
import android.os.Build
import android.util.Log
import com.xingxuan.tv.R
import okhttp3.OkHttpClient
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Android 6.0–7.0 (API 23–24) lack Let's Encrypt's ISRG Root X1 in the system trust store,
 * causing TLS handshakes to fail on older TVs without OS updates. On API < 25 we merge the
 * platform's default X509TrustManager with the bundled ISRG Root X1 anchor without weakening
 * certificate validation.
 */
object LegacyTls {
    private const val TAG = "LegacyTls"

    fun configure(builder: OkHttpClient.Builder, context: Context): OkHttpClient.Builder {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) return builder
        runCatching {
            val systemTm = defaultTrustManager(null)
            val extraKs = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                val cf = CertificateFactory.getInstance("X.509")
                context.resources.openRawResource(R.raw.isrg_root_x1).use { input ->
                    setCertificateEntry("isrg_root_x1", cf.generateCertificate(input))
                }
            }
            val extraTm = defaultTrustManager(extraKs)
            val composite = CompositeTrustManager(listOf(systemTm, extraTm))
            val ssl = SSLContext.getInstance("TLS").apply {
                init(null, arrayOf(composite), null)
            }
            builder.sslSocketFactory(ssl.socketFactory, composite)
        }.onFailure {
            Log.w(TAG, "failed to install legacy ISRG Root X1 trust manager", it)
        }
        return builder
    }

    private fun defaultTrustManager(keyStore: KeyStore?): X509TrustManager {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
            init(keyStore)
        }
        return tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private class CompositeTrustManager(
        private val delegates: List<X509TrustManager>,
    ) : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            var last: CertificateException? = null
            for (tm in delegates) {
                try {
                    tm.checkClientTrusted(chain, authType)
                    return
                } catch (e: CertificateException) {
                    last = e
                }
            }
            throw last ?: CertificateException("No trust manager accepted client certificate")
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            var last: CertificateException? = null
            for (tm in delegates) {
                try {
                    tm.checkServerTrusted(chain, authType)
                    return
                } catch (e: CertificateException) {
                    last = e
                }
            }
            throw last ?: CertificateException("No trust manager accepted server certificate")
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> =
            delegates.flatMap { it.acceptedIssuers.toList() }.toTypedArray()
    }
}
