package com.ng.empiretechlabs.devroi

import android.util.Log
import com.mongodb.spi.dns.DnsClient
import com.mongodb.spi.dns.DnsClientProvider
import com.mongodb.spi.dns.DnsException
import com.mongodb.spi.dns.DnsWithResponseCodeException
import org.xbill.DNS.ExtendedResolver
import org.xbill.DNS.Lookup
import org.xbill.DNS.SRVRecord
import org.xbill.DNS.SimpleResolver
import org.xbill.DNS.TXTRecord
import org.xbill.DNS.Type

/**
 * Android has no JNDI and often no `/etc/resolv.conf`. The MongoDB driver defaults to JNDI for
 * `mongodb+srv://`, which kills the process with [NoClassDefFoundError]. dnsjava + public resolvers
 * replace that path.
 */
object AndroidDns {
    private const val TAG = "DevRoiDns"

    @Volatile private var ready = false

    @Synchronized
    fun ensureConfigured() {
        if (ready) return
        try {
            val resolvers = linkedSetOf("8.8.8.8", "1.1.1.1", "9.9.9.9")
            // Prefer the device's DNS when the OS exposes it.
            runCatching {
                System.getProperty("net.dns1")?.takeIf { it.isNotBlank() }?.let { resolvers.add(it) }
                System.getProperty("net.dns2")?.takeIf { it.isNotBlank() }?.let { resolvers.add(it) }
            }
            val simple = resolvers.mapNotNull { host ->
                runCatching {
                    SimpleResolver(host).also { it.setTimeout(java.time.Duration.ofSeconds(5)) }
                }.onFailure { Log.w(TAG, "resolver $host: $it") }.getOrNull()
            }
            if (simple.isNotEmpty()) {
                Lookup.setDefaultResolver(ExtendedResolver(simple.toTypedArray()))
            }
            ready = true
        } catch (t: Throwable) {
            Log.e(TAG, "DNS configure failed", t)
            ready = true
        }
    }

    fun client(): DnsClient {
        ensureConfigured()
        return DnsClient { name, type -> lookup(name, type) }
    }

    private fun lookup(name: String, type: String): List<String> {
        ensureConfigured()
        val typeCode = when (type.uppercase()) {
            "SRV" -> Type.SRV
            "TXT" -> Type.TXT
            else -> Type.value(type)
        }
        val lookup = Lookup(name, typeCode)
        val records = lookup.run()
        return when (lookup.result) {
            Lookup.SUCCESSFUL -> {
                if (records == null || records.isEmpty()) emptyList()
                else records.map { rec ->
                    when (rec) {
                        is SRVRecord ->
                            "${rec.priority} ${rec.weight} ${rec.port} ${rec.target.toString().trimEnd('.')}"
                        is TXTRecord ->
                            @Suppress("UNCHECKED_CAST")
                            (rec.strings as List<*>).joinToString("") { it.toString() }
                        else -> rec.rdataToString()
                    }
                }
            }
            Lookup.TYPE_NOT_FOUND, Lookup.HOST_NOT_FOUND -> {
                if (typeCode == Type.TXT) {
                    throw DnsWithResponseCodeException("DNS TXT not found for $name", 3, null as Throwable?)
                }
                emptyList()
            }
            else -> throw DnsException(
                lookup.errorString ?: "DNS lookup failed for $name ($type)",
                null as Throwable?,
            )
        }
    }

    /**
     * Turn `mongodb+srv://` into a direct `mongodb://` URI so the driver never needs JNDI SRV.
     * Preserves userinfo / path / query; forces TLS (Atlas srv implies SSL).
     */
    fun expandSrvUri(uri: String): String {
        if (!uri.startsWith("mongodb+srv://")) return uri
        ensureConfigured()
        val rest = uri.removePrefix("mongodb+srv://")
        val at = rest.lastIndexOf('@')
        val userInfo = if (at >= 0) rest.substring(0, at) else null
        val hostPart = if (at >= 0) rest.substring(at + 1) else rest
        val slash = hostPart.indexOf('/')
        val hostOnly = (if (slash >= 0) hostPart.substring(0, slash) else hostPart)
            .substringBefore('?')
            .substringBefore(',')
            .trim()
            .trimEnd('.')
        val pathAndQuery = if (slash >= 0) hostPart.substring(slash) else ""
        val srvName = "_mongodb._tcp.$hostOnly"
        val hosts = lookup(srvName, "SRV").map { line ->
            val p = line.trim().split(Regex("\\s+"))
            check(p.size >= 4) { "Bad SRV: $line" }
            "${p[3].trimEnd('.')}:${p[2]}"
        }
        check(hosts.isNotEmpty()) { "No SRV records for $hostOnly" }

        val path: String
        val params = linkedMapOf<String, String>()
        when {
            pathAndQuery.startsWith('/') && pathAndQuery.contains('?') -> {
                val (p, q) = pathAndQuery.split('?', limit = 2)
                path = p.ifEmpty { "/" }
                q.split('&').filter { it.isNotBlank() }.forEach { pair ->
                    val (k, v) = pair.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                    params[k] = v
                }
            }
            pathAndQuery.startsWith('/') -> path = pathAndQuery.ifEmpty { "/" }
            pathAndQuery.startsWith('?') -> {
                path = "/"
                pathAndQuery.drop(1).split('&').filter { it.isNotBlank() }.forEach { pair ->
                    val (k, v) = pair.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                    params[k] = v
                }
            }
            else -> path = "/"
        }

        // Atlas publishes authSource/replicaSet in a TXT record — merge without JNDI.
        val allowedTxt = setOf("authSource", "replicaSet", "loadBalanced")
        runCatching {
            lookup(hostOnly, "TXT").forEach { txt ->
                txt.split('&').filter { it.isNotBlank() }.forEach { pair ->
                    val (k, v) = pair.split('=', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                    if (k in allowedTxt && k !in params) params[k] = v
                }
            }
        }

        if (!params.keys.any { it.equals("ssl", true) || it.equals("tls", true) }) {
            params["ssl"] = "true"
        }
        val auth = if (userInfo != null) "$userInfo@" else ""
        val query = params.entries.joinToString("&") { "${it.key}=${it.value}" }
        return "mongodb://$auth${hosts.joinToString(",")}$path?$query"
    }
}

/** ServiceLoader entry so the driver never falls back to JNDI on Android. */
class AndroidDnsClientProvider : DnsClientProvider {
    override fun create(): DnsClient = AndroidDns.client()
}
