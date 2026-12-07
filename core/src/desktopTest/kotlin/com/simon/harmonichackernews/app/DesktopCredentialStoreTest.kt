package com.simon.harmonichackernews.app

import com.simon.harmonichackernews.platform.HackerNewsAccount
import com.sun.jna.platform.mac.CoreFoundation.CFMutableDictionaryRef
import com.sun.jna.ptr.ByteByReference
import com.sun.jna.ptr.PointerByReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopCredentialStoreTest {
    @Test
    fun macNativeAdapterPreservesSecretBytesAndClearsTemporaryArrays() {
        var written: ByteArray? = null
        var read: ByteArray? = null
        val api = object : MacKeychainApi {
            override fun read(service: String, account: String): ByteArray {
                assertEquals("test-service", service)
                assertEquals("test-id", account)
                return "Unicode café\n".encodeToByteArray().also { read = it }
            }
            override fun write(service: String, account: String, value: ByteArray): Boolean {
                assertEquals("test-service", service)
                assertEquals("test-id", account)
                assertEquals("Unicode café\n", value.decodeToString())
                written = value
                return true
            }
            override fun remove(service: String, account: String) = true
        }
        val store = MacOsKeychainCredentialStore("test-service", api)
        assertTrue(store.write("test-id", "Unicode café\n"))
        assertTrue(written!!.all { it == 0.toByte() })
        assertEquals("Unicode café\n", store.read("test-id"))
        assertTrue(read!!.all { it == 0.toByte() })
    }

    @Test
    fun macNativeKeychainRoundTripsWithAnIsolatedServiceIdentity() {
        if (!System.getProperty("os.name").contains("mac", ignoreCase = true)) return
        val store = MacOsKeychainCredentialStore("com.simon.harmonichackernews.desktop.test.${System.nanoTime()}")
        val id = "native-round-trip"
        try {
            assertNull(store.read(id))
            assertTrue(store.write(id, "Unicode café\n"))
            assertEquals("Unicode café\n", store.read(id))
            assertTrue(store.write(id, "Updated value"))
            assertEquals("Updated value", store.read(id))
            assertTrue(store.write(id, ""))
            assertEquals("", store.read(id))
            assertTrue(store.remove(id))
            assertNull(store.read(id))
            assertTrue(store.remove(id))
            val account = HackerNewsAccount("alice", "quotes \" and a newline\n")
            assertTrue(store.save(account))
            assertEquals(account, store.load())
            assertTrue(store.clear())
            assertNull(store.load())
        } finally {
            store.remove(id)
            store.clear()
        }
    }

    @Test
    fun macReadsAndRemovalAreSilentEvenIfTheKeychainRefusesAccess() {
        if (!System.getProperty("os.name").contains("mac", ignoreCase = true)) return
        var interaction: Byte = 1
        val operations = mutableListOf<Pair<String, Byte>>()
        val security = object : SecurityItemApi {
            override fun SecKeychainGetUserInteractionAllowed(state: ByteByReference): Int {
                state.value = interaction
                return 0
            }
            override fun SecKeychainSetUserInteractionAllowed(state: Byte): Int {
                interaction = state
                return 0
            }
            override fun SecItemCopyMatching(query: CFMutableDictionaryRef, result: PointerByReference): Int {
                operations += "read" to interaction
                return -25308 // errSecInteractionNotAllowed
            }
            override fun SecItemUpdate(query: CFMutableDictionaryRef, attributes: CFMutableDictionaryRef): Int {
                operations += "save" to interaction
                return 0
            }
            override fun SecItemAdd(attributes: CFMutableDictionaryRef, result: PointerByReference?) = error("Unexpected add")
            override fun SecItemDelete(query: CFMutableDictionaryRef): Int {
                operations += "remove" to interaction
                return -25308
            }
        }
        val store = MacOsKeychainCredentialStore("test", NativeMacKeychainApi(security))
        assertNull(store.load())
        assertFalse(store.clear())
        assertTrue(store.save(HackerNewsAccount("alice", "dummy")))
        assertEquals(listOf("read" to 0.toByte(), "remove" to 0.toByte(), "save" to 1.toByte()), operations)
        assertEquals(1.toByte(), interaction)
        interaction = 0
        assertNull(store.read("api-key"))
        assertEquals(0.toByte(), interaction)
    }

    @Test
    fun unsupportedPlatformsFailClosedWithoutAFileStore() {
        val store = desktopCredentialStore(osName = "unsupported")

        assertNull(store.read("secret"))
        assertFalse(store.write("secret", "value"))
        assertTrue(store.remove("secret"))
    }

    @Test
    fun windowsCredentialManagerRoundTripsWithoutTheFileStore() {
        if (!System.getProperty("os.name").contains("win", ignoreCase = true)) return
        val service = "com.simon.harmonichackernews.desktop.test.${System.nanoTime()}"
        val store = WindowsCredentialStore(service)
        val id = "round-trip"
        val value = "temporary-test-value-${System.nanoTime()}"

        try {
            assertNull(store.read(id))
            assertTrue(store.write(id, value))
            assertEquals(value, store.read(id))
            assertTrue(store.remove(id))
            assertNull(store.read(id))
        } finally {
            store.remove(id)
        }
    }
}
