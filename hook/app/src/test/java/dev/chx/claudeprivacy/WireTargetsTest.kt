package dev.chx.claudeprivacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import com.android.tools.smali.dexlib2.dexbacked.DexBackedDexFile
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue

class WireTargetsTest {
    @Test fun missingEnabledInterfacesAreRejectedWhileDisabledGroupsNeedNoTarget() {
        val apk = File.createTempFile("claude-empty-", ".apk")
        try {
            ZipOutputStream(apk.outputStream()).use { }
            assertTrue(findPrivacyTargets(listOf(apk), emptySet()).wire.isEmpty())
            assertEquals(null, findPrivacyTargets(listOf(apk), emptySet()).deviceReportConfig)
            assertTrue(findPrivacyTargets(listOf(apk), emptySet()).integrityCalls.isEmpty())
            assertEquals(null, findPrivacyTargets(listOf(apk), emptySet()).analyticsHeader)
            assertThrows(WireContractException::class.java) { findPrivacyTargets(listOf(apk), emptySet(), true) }
            assertThrows(WireContractException::class.java) { findPrivacyTargets(listOf(apk), setOf(WireTarget.DEVICE)) }
        } finally { apk.delete() }
    }
    @Test fun findsContractsInProvidedActualApksWithoutAnAppVersionAllowlist() {
        val samples = listOfNotNull(System.getenv("CLAUDE_PREVIOUS_APK"), System.getenv("CLAUDE_CURRENT_APK"))
            .distinct().map { File(it) to TargetApp.CLAUDE } +
            listOfNotNull(System.getenv("CLAUDE_DUET_APK")?.let { File(it) to TargetApp.DUET })
        assumeTrue(samples.isNotEmpty())
        for ((apk, app) in samples) {
            val started = System.nanoTime()
            val discovered = findPrivacyTargets(listOf(apk), app.wireTargets, blockedHosts = setOf("api3.siftscience.com"))
            val targets = discovered.wire
            assertEquals(app.wireTargets, targets.keys)
            println("${apk.name}: $targets; scanMs=${(System.nanoTime() - started) / 1_000_000}")
            val dexes = ZipFile(apk).use { zip ->
                zip.entries().asSequence().filter { it.name.matches(Regex("classes\\d*\\.dex")) }
                    .map { entry -> zip.getInputStream(entry).use { DexBackedDexFile(null, it.readBytes()) } }.toList()
            }
            val types = dexes.asSequence().flatMap { it.classes }.associateBy { it.type }
            fun containsString(text: String) = dexes.any { dex -> dex.stringReferences.any { it.string == text } }
            assertEquals(containsString("Anthropic-Client-Analytics"), discovered.analyticsHeader != null)
            assertEquals(containsString("com.anthropic.claude.devicereport.DeviceReportConfig"), discovered.deviceReportConfig != null)
            fun allMethods(type: ClassDef): List<com.android.tools.smali.dexlib2.iface.Method> =
                type.methods.toList() + type.interfaces.flatMap { allMethods(types.getValue(it)) }
            fun definition(name: String) = types.getValue("L${name.replace('.', '/')};")
            discovered.analyticsHeader?.let { header ->
                val setter = definition(header.owner).methods.single { it.name == header.name &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/String;", "Ljava/lang/String;") }
                assertEquals("V", setter.returnType)
                assertEquals(0, setter.accessFlags and 0x8)
            }
            val hasCompactLogin = types.values.any { type -> type.staticFields.any {
                (it.initialValue as? StringEncodedValue)?.value?.startsWith("com.anthropic.claude.api.login.ClientAttestation\n") == true
            } }
            if (hasCompactLogin) {
                val rejected = assertThrows(WireContractException::class.java) {
                    findPrivacyTargets(listOf(apk), emptySet(), true)
                }
                assertTrue(rejected.message.orEmpty().contains("关闭「阻止 Play Integrity」"))
            } else {
                val integrity = findPrivacyTargets(listOf(apk), emptySet(), true)
                assertEquals(IntegrityCall.entries.toSet(), integrity.integrityCalls.keys)
                assertTrue(integrity.integrityCarriers.isNotEmpty())
                println("privacyTargets=$integrity")
                checkIntegrity(integrity, types)
            }
            discovered.deviceReportConfig?.let { name ->
                val decode = definition(name).methods.single { it.parameterTypes.size == 1 && it.returnType == "Ljava/lang/Object;" }
                assertTrue(types.getValue(decode.parameterTypes[0].toString()).accessFlags and 0x200 != 0)
                println("deviceReportConfig=$name")
            }
            for ((target, binding) in targets) {
                val type = definition(binding.name)
                if (target == WireTarget.CCT) {
                    assertTrue(binding is WireBinding.Encoder)
                    val encode = type.methods.single { it.returnType == "V" && it.parameterTypes.size == 2 }
                    val contexts = encode.implementation!!.instructions.filterIsInstance<ReferenceInstruction>()
                        .mapNotNull { it.reference as? TypeReference }.mapNotNull { types[it.type] }
                        .filter { it.accessFlags and 0x200 != 0 }.distinctBy { it.type }.toList()
                    assertEquals("CCT encoder must cast to one context interface", 1, contexts.size)
                    val descriptors = allMethods(contexts.single()).filter { it.parameterTypes.size == 2 }
                        .map { it.parameterTypes[0].toString() }.distinct()
                    assertEquals(1, descriptors.size)
                    assertEquals(1, types.getValue(descriptors.single()).instanceFields.count { it.type == "Ljava/lang/String;" })
                } else {
                    val protectedKeys = when (target) {
                        WireTarget.DEVICE -> setOf("android_id", "mobile_carrier_name", "mobile_iso_country_code", "device_manufacturer", "device_model", "build_tags", "evidence_files_present", "evidence_packages_present", "evidence_properties", "evidence_directories_writable", "installed_apps")
                        WireTarget.STATE -> setOf("battery_level", "battery_state", "battery_health", "plug_state", "network_addresses")
                        WireTarget.PLAID -> setOf("manufacturer", "model", "locale", "country_code", "language_code", "screen_width", "screen_height")
                        WireTarget.CCT -> error("CCT handled separately")
                    }
                    val schema = type.staticFields.mapNotNull { (it.initialValue as? StringEncodedValue)?.value }
                        .singleOrNull { it.startsWith("com.anthropic.claude.sift.") }
                    if (schema != null) {
                        assertTrue(binding is WireBinding.CompactSift)
                        assertTrue(containsString("https://api3.siftscience.com/"))
                        assertTrue(target == WireTarget.DEVICE || target == WireTarget.STATE)
                        val fields = schema.lines().drop(1).dropLast(1)
                        assertTrue(fields.containsAll(protectedKeys))
                        assertEquals(if (target == WireTarget.DEVICE) 15 else 7, fields.size)
                        assertEquals(fields.size, type.instanceFields.count())
                        val rejected = assertThrows(WireContractException::class.java) {
                            findPrivacyTargets(listOf(apk), setOf(target))
                        }
                        assertTrue(rejected.message.orEmpty().contains("Sift"))
                        continue
                    }
                    assertTrue(binding is WireBinding.Encoder)
                    val keys = type.methods.filter { it.name == "<clinit>" }
                        .flatMap { it.implementation!!.instructions.filterIsInstance<ReferenceInstruction>() }
                        .mapNotNull { (it.reference as? StringReference)?.string }.toSet()
                    assertTrue("Protected fields changed in $target", keys.containsAll(protectedKeys))
                    assertEquals(1, type.staticFields.count { it.type == type.type })
                    val serialize = type.methods.single { it.returnType == "V" && it.parameterTypes.size == 2 && it.parameterTypes[1].toString() == "Ljava/lang/Object;" }
                    val encoder = types.getValue(serialize.parameterTypes[0].toString())
                    assertTrue(encoder.accessFlags and 0x200 != 0)
                    val descriptor = type.methods.single { method ->
                        method.parameterTypes.isEmpty() && types[method.returnType]?.let { candidate ->
                            candidate.accessFlags and 0x200 != 0 && allMethods(candidate).any {
                                it.returnType == "Ljava/lang/String;" && it.parameterTypes.map(CharSequence::toString) == listOf("I")
                            }
                        } == true
                    }.returnType
                    val descriptorMethods = allMethods(types.getValue(descriptor))
                    assertEquals(1, descriptorMethods.count { it.returnType == "Ljava/lang/String;" && it.parameterTypes.map(CharSequence::toString) == listOf("I") })
                    assertEquals(1, descriptorMethods.count { it.returnType == "I" && it.parameterTypes.isEmpty() && it.name != "hashCode" })
                    val structures = allMethods(encoder).filter { method ->
                        method.parameterTypes.map(CharSequence::toString) == listOf(descriptor) &&
                            types[method.returnType]?.let { composite -> composite.accessFlags and 0x200 != 0 &&
                                allMethods(composite).any { it.returnType == "V" && it.parameterTypes.size >= 3 && descriptor in it.parameterTypes && "I" in it.parameterTypes }
                            } == true
                    }
                    assertEquals("One supported structure encoder required for $target", 1, structures.size)
                }
            }
        }
    }

    private fun checkIntegrity(integrity: PrivacyTargets, types: Map<String, ClassDef>) {
        fun definition(name: String) = types.getValue("L${name.replace('.', '/')};")
        for ((call, target) in integrity.integrityCalls) {
            val method = definition(target.owner).methods.single {
                it.name == target.name && it.parameterTypes.map(CharSequence::toString) == target.parameters
            }
            if (call != IntegrityCall.STANDARD) {
                val factory = checkNotNull(target.taskFactory)
                val source = definition(factory.owner)
                assertEquals(0, source.accessFlags and 0x400)
                assertEquals(1, source.methods.count { it.name == "<init>" && it.parameterTypes.isEmpty() })
                assertEquals(1, source.methods.count { it.accessFlags and 0x8 == 0 && it.returnType == "V" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Exception;") })
                if (factory.accessor == null) assertEquals(method.returnType, source.type)
                else assertEquals(1, source.methods.count { it.name == factory.accessor && it.parameterTypes.isEmpty() &&
                    it.accessFlags and 0x8 == 0 && it.returnType == method.returnType })
            } else {
                val sources = definition(target.owner).instanceFields.mapNotNull { types[it.type] }.filter { type ->
                    type.methods.any { it.returnType == "Z" && it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Exception;") }
                }
                assertEquals(1, sources.size)
                assertEquals(1, sources.single().methods.count { it.returnType == "Z" &&
                    it.parameterTypes.map(CharSequence::toString) == listOf("Ljava/lang/Exception;") })
            }
        }
    }
}
