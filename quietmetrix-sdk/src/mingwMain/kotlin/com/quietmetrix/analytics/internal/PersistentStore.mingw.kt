package com.quietmetrix.analytics.internal

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.ENOENT
import platform.posix.SEEK_END
import platform.posix.SEEK_SET
import platform.posix.errno
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.fseek
import platform.posix.ftell
import platform.posix.fwrite
import platform.posix.getenv
import platform.posix.mkdir
import platform.windows.MOVEFILE_REPLACE_EXISTING
import platform.windows.MOVEFILE_WRITE_THROUGH
import platform.windows.MoveFileExW
import platform.windows.GetLastError
import platform.windows.CreateMutexW
import platform.windows.WaitForSingleObject
import platform.windows.ReleaseMutex
import platform.windows.CloseHandle

internal actual fun createPersistentStore(prefix: String): PersistentStore = FileBasedPersistentStore(prefix)

@OptIn(ExperimentalForeignApi::class)
internal class FileBasedPersistentStore(private val prefix: String) : PersistentStore {
    private val home: String =
        getenv("USERPROFILE")?.toKString() ?: getenv("HOME")?.toKString() ?: "."
    private val dir: String = "$home\\.quietmetrix"

    init {
        // The Windows CRT mkdir takes a single path argument.
        mkdir(dir)
    }

    private fun pathFor(key: String) = "$dir\\$prefix$key"

    private inline fun <T> withStoreLock(block: () -> T): T {
        // Windows cannot reliably replace a destination while another thread or process uses it.
        val mutex = CreateMutexW(null, 0, "Local\\QuietMetrixPersistentStore")
            ?: error("Could not create QuietMetrix state lock (Windows error ${GetLastError()})")
        try {
            val result = WaitForSingleObject(mutex, 0xFFFFFFFFu).toInt()
            check(result == 0 || result == 0x80) { "Could not acquire QuietMetrix state lock (Windows error ${GetLastError()})" }
            try {
                return block()
            } finally {
                ReleaseMutex(mutex)
            }
        } finally {
            CloseHandle(mutex)
        }
    }

    override fun get(key: String): String? = withStoreLock {
        val file = fopen(pathFor(key), "rb") ?: run {
            check(errno == ENOENT) { "Could not read QuietMetrix state file" }
            return null
        }
        try {
            // On Windows the CRT fseek offset is a 32-bit long (Kotlin Int).
            fseek(file, 0, SEEK_END)
            val size = ftell(file).toInt()
            fseek(file, 0, SEEK_SET)
            if (size <= 0) return ""
            val buffer = ByteArray(size)
            val read = buffer.usePinned { fread(it.addressOf(0), 1.convert(), size.convert(), file) }
            return buffer.decodeToString(0, read.toInt())
        } finally {
            fclose(file)
        }
    }

    override fun set(key: String, value: String) = withStoreLock {
        val destination = pathFor(key)
        // Concurrent writers must not share a temporary file before the atomic replacement.
        val suffix = kotlin.random.Random.nextBytes(16).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
        val temporary = "$destination.$suffix.tmp"
        val file = fopen(temporary, "wb") ?: error("Could not open QuietMetrix state file")
        try {
            val bytes = value.encodeToByteArray()
            if (bytes.isNotEmpty()) {
                val written = bytes.usePinned { fwrite(it.addressOf(0), 1.convert(), bytes.size.convert(), file) }
                check(written.toLong() == bytes.size.toLong()) { "Could not write QuietMetrix state file" }
            }
        } finally {
            fclose(file)
        }
        check(MoveFileExW(temporary, destination,
            (MOVEFILE_REPLACE_EXISTING or MOVEFILE_WRITE_THROUGH).toUInt()) != 0) {
            "Could not replace QuietMetrix state file (Windows error ${GetLastError()})"
        }
    }

    override fun remove(key: String) = withStoreLock {
        platform.posix.remove(pathFor(key))
        Unit
    }
}
