package com.stanaudio.engine.importing

import java.io.InputStream
import java.security.MessageDigest

/** SHA-256 of a file's bytes, used to recognise files already imported into a project (FR-I8). */
object ContentHasher {
    fun sha256(input: InputStream, onBytes: (Long) -> Unit = {}): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        var total = 0L
        while (true) {
            val r = input.read(buffer)
            if (r < 0) break
            digest.update(buffer, 0, r)
            total += r
            onBytes(total)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
