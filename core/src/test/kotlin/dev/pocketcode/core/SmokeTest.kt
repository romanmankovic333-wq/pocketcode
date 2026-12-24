package dev.pocketcode.core

import org.junit.Test
import kotlin.test.assertTrue

class SmokeTest {
    @Test
    fun javaVersionIsAtLeast17() {
        val version = System.getProperty("java.specification.version").toInt()
        assertTrue(version >= 17, "Java 17+ required, got $version")
    }
}
