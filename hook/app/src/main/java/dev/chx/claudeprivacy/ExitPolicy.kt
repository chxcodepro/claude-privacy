package dev.chx.claudeprivacy

import java.util.Locale

internal enum class ExitRejection(val status: String) {
    EMPTY_LIST("no_allowed_ips"),
    NOT_LISTED("ip_denied"),
    MAINLAND("mainland_ip"),
    REGION_UNKNOWN("ip_region_unknown"),
    WATCHDOG_UNAVAILABLE("watchdog_unavailable"),
}

internal class ExitDenied(val rejection: ExitRejection, val ip: String? = null, cause: Throwable? = null) :
    SecurityException(rejection.status, cause)

private val countryCodes = Locale.getISOCountries().toSet()
internal const val EXIT_PROBE_HOST = "www.cloudflare.com"

internal data class ExitObservation(val ip: String, val country: String)

internal fun parseCloudflareTrace(body: String): ExitObservation {
    val fields = body.lineSequence().map { it.split('=', limit = 2) }
        .filter { it.size == 2 && it[0] in setOf("h", "ip", "loc") }.groupBy({ it[0] }, { it[1] })
    require(fields["h"]?.singleOrNull() == EXIT_PROBE_HOST) { "Unexpected Cloudflare trace host" }
    val ip = fields["ip"]?.singleOrNull()?.takeIf(::isPublicIpv4)
        ?: throw IllegalArgumentException("Cloudflare trace has no valid public IPv4")
    val country = fields["loc"]?.singleOrNull()?.takeIf { it in countryCodes }
        ?: throw ExitDenied(ExitRejection.REGION_UNKNOWN, ip)
    return ExitObservation(ip, country)
}

internal fun requireAllowlisted(allowed: List<String>, ip: String? = null) {
    if (allowed.isEmpty()) throw ExitDenied(ExitRejection.EMPTY_LIST)
    if (ip != null && ip !in allowed) throw ExitDenied(ExitRejection.NOT_LISTED, ip)
}

internal fun permittedCountry(ip: String, reportedCountry: String): String {
    if (reportedCountry !in countryCodes)
        throw ExitDenied(ExitRejection.REGION_UNKNOWN, ip)
    if (reportedCountry == "CN") throw ExitDenied(ExitRejection.MAINLAND, ip)
    return reportedCountry
}
