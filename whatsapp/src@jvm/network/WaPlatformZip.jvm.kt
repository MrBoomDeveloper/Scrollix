package com.mrboomdev.scrollix.data.whatsapp.network

import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

internal actual object WaPlatformZip {
    actual fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        val output = ByteArrayOutputStream(data.size * 4)

        try {
            inflater.setInput(data)
            val buffer = ByteArray(8 * 1024)
            while (!inflater.finished()) {
                val read = inflater.inflate(buffer)
                if (read == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                    continue
                }
                output.write(buffer, 0, read)
            }
        } finally {
            inflater.end()
        }

        return output.toByteArray()
    }
}
