package com.aminck.apkultra

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class InstallErrorCatalogTest {
    @Test fun `documents each requested installation failure without asserting verified repair`() {
        val required = setOf(
            "INSTALL_PARSE_FAILED_NO_CERTIFICATES", "INSTALL_PARSE_FAILED_BAD_MANIFEST",
            "INSTALL_FAILED_INVALID_APK", "INSTALL_FAILED_OLDER_SDK",
            "INSTALL_FAILED_NO_MATCHING_ABIS", "INSTALL_FAILED_UPDATE_INCOMPATIBLE",
            "INSTALL_FAILED_VERSION_DOWNGRADE", "INSTALL_FAILED_MISSING_SPLIT"
        )
        assertEquals(required, InstallErrorCatalog.entries.map { it.code }.toSet())
        InstallErrorCatalog.entries.forEach {
            assertNotNull(it.severity)
            assertNotNull(it.causeFa)
            assertNotNull(it.repairFa)
            assertNotNull(it.solutionFa)
        }
    }
}
