package com.quietmetrix.analytics.internal

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FileBasedPersistentStoreTest {
    @Test
    fun removeDeletesTheFileAndCanBeRepeated() {
        val store = FileBasedPersistentStore("file_remove_test_${Random.nextLong().toString(16)}_")
        try {
            store.set("value", "first")
            assertEquals("first", store.get("value"))
            store.set("value", "replacement")
            assertEquals("replacement", store.get("value"))
            store.remove("value")
            assertNull(store.get("value"))
            store.remove("value")
            assertNull(store.get("value"))
        } finally {
            store.remove("value")
        }
    }
    @Test
    fun concurrentWritesUseIndependentTemporaryFiles() = runBlocking {
        val store = FileBasedPersistentStore("file_concurrent_test_${Random.nextLong().toString(16)}_")
        try {
            (0 until 8).map { writer ->
                async(Dispatchers.Default) {
                    repeat(100) { store.set("value", "writer_$writer") }
                }
            }.awaitAll()
            kotlin.test.assertTrue(store.get("value") in (0 until 8).map { "writer_$it" })
        } finally {
            store.remove("value")
        }
    }

}
