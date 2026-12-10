package com.ryko.app.data.manga.extension

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YokaiSourceApiCompatibilityTest {
    @Test
    fun acceptsOnlySupportedYokaiApiVersions() {
        listOf("1.3", "1.4", "1.5", "1.6", "1.6.0").forEach {
            assertTrue("Expected supported API: $it", YokaiSourceApiCompatibility.supports(it))
        }
    }

    @Test
    fun rejectsUnsupportedOrMalformedApiVersions() {
        listOf(
            null, "", "1", "1.2", "1.7", "2.3", "0.6",
            "1.6-SNAPSHOT", "v1.6", "1.6.0.1", "1.x"
        ).forEach {
            assertFalse("Expected unsupported API: $it", YokaiSourceApiCompatibility.supports(it))
        }
    }

    @Test
    fun requiresPackageQualifiedSourceIdentityToMatchCatalogueFields() {
        assertTrue(
            YokaiSourceApiCompatibility.matchesSourceIdentity(
                sourceId = "org.example.reader:42",
                packageName = "org.example.reader",
                sourceKey = "42",
            )
        )
        assertFalse(
            YokaiSourceApiCompatibility.matchesSourceIdentity(
                sourceId = "org.example.reader:42",
                packageName = "org.example.other",
                sourceKey = "42",
            )
        )
        assertFalse(
            YokaiSourceApiCompatibility.matchesSourceIdentity(
                sourceId = "org.example.reader:42",
                packageName = "org.example.reader",
                sourceKey = "43",
            )
        )
        assertFalse(
            YokaiSourceApiCompatibility.matchesSourceIdentity(
                sourceId = "org.example.reader:0",
                packageName = "org.example.reader",
                sourceKey = "0",
            )
        )
    }
}
