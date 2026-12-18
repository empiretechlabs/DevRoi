package com.ng.empiretechlabs.devroi

import com.mongodb.spi.dns.DnsClient
import com.mongodb.spi.dns.DnsException
import com.mongodb.spi.dns.DnsWithResponseCodeException
import org.xbill.DNS.Lookup
import org.xbill.DNS.SRVRecord
import org.xbill.DNS.TXTRecord
import org.xbill.DNS.Type

/**
 * Android has no JNDI. The MongoDB driver defaults to [com.mongodb.internal.dns.JndiDnsClient],
 * which blows up with [NoClassDefFoundError] on `mongodb+srv://`. dnsjava fills that gap.
 */
object AndroidDns {
    fun client(): DnsClient = DnsClient { name, type ->
        val typeCode = when (type.uppercase()) {
            "SRV" -> Type.SRV
            "TXT" -> Type.TXT
            else -> Type.value(type)
        }
        val lookup = Lookup(name, typeCode)
        val records = lookup.run()
        when (lookup.result) {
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
                // Driver treats NXDOMAIN (code 3) on TXT as “no extra options”.
                if (typeCode == Type.TXT) {
                    throw DnsWithResponseCodeException("DNS TXT not found for $name", 3, null)
                }
                emptyList()
            }
            else -> throw DnsException(
                lookup.errorString ?: "DNS lookup failed for $name ($type)",
                null,
            )
        }
    }
}
