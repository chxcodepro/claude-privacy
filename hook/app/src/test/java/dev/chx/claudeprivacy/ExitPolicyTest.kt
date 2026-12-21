package dev.chx.claudeprivacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ExitPolicyTest {
    private val ip = "8.8.4.4"

    @Test fun emptyAllowlistRejectsBeforeProbing() {
        assertEquals(ExitRejection.EMPTY_LIST, assertThrows(ExitDenied::class.java) {
            requireAllowlisted(emptyList())
        }.rejection)
    }

    @Test fun exitMustMatchAnExactAllowlistEntry() {
        requireAllowlisted(listOf(ip), ip)
        assertEquals(ExitRejection.NOT_LISTED, assertThrows(ExitDenied::class.java) {
            requireAllowlisted(listOf("8.8.8.8"), ip)
        }.rejection)
    }

    @Test fun mainlandAddressIsDeniedEvenIfAllowlisted() {
        requireAllowlisted(listOf(ip), ip)
        assertEquals(ExitRejection.MAINLAND, assertThrows(ExitDenied::class.java) {
            permittedCountry(ip, "CN")
        }.rejection)
        for (country in listOf("HK", "MO", "TW", "US")) {
            assertEquals(country, permittedCountry(ip, country))
        }
    }

    @Test fun onlyCloudflareCanReportTheExitAndRegion() {
        val trace = "h=www.cloudflare.com\r\nip=$ip\r\nloc=US\r\n"
        assertEquals(ExitObservation(ip, "US"), parseCloudflareTrace(trace))
        for (invalid in listOf(trace.replace("www.cloudflare.com", "claude.ai"), trace + "h=www.cloudflare.com",
                trace.replace(ip, "192.168.0.1"), trace.replace(ip, "2001:db8::1"), trace + "ip=1.1.1.1")) {
            assertThrows(IllegalArgumentException::class.java) { parseCloudflareTrace(invalid) }
        }
        for (invalid in listOf(trace.replace("loc=US", ""), trace.replace("loc=US", "loc=ZZ"), trace + "loc=CN")) {
            assertEquals(ExitRejection.REGION_UNKNOWN, assertThrows(ExitDenied::class.java) {
                parseCloudflareTrace(invalid)
            }.rejection)
        }
    }
}
