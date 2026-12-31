package local.photoframe

/** Reads only bounded JPEG APP1/TIFF metadata, matching the macOS fallback. */
object PanasonicMakerNote {
    fun lensModel(input: java.io.InputStream): String? {
        val data = java.io.DataInputStream(input)
        try {
            if (data.readUnsignedShort() != 0xffd8) return null
            while (true) {
                if (data.readUnsignedByte() != 255) return null
                var marker = data.readUnsignedByte()
                while (marker == 255) marker = data.readUnsignedByte()
                if (marker == 218 || marker == 217) return null
                if (marker == 1 || marker in 208..215) continue
                val size = data.readUnsignedShort()
                if (size < 2) return null
                if (marker == 225) {
                    val payload = ByteArray(size - 2)
                    data.readFully(payload)
                    val lens = readApp1(payload, 0, payload.size)
                    if (!lens.isNullOrEmpty()) return lens
                } else {
                    var remaining = size - 2
                    while (remaining > 0) {
                        val skipped = data.skipBytes(remaining)
                        if (skipped == 0) return null
                        remaining -= skipped
                    }
                }
            }
        } catch (_: java.io.EOFException) { return null }
    }

    fun lensModel(bytes: ByteArray): String? {
        fun u(i: Int) = bytes[i].toInt() and 255
        if (bytes.size < 4 || u(0) != 255 || u(1) != 216) return null
        var cursor = 2
        while (cursor + 4 <= bytes.size) {
            if (u(cursor) != 255) return null
            while (cursor < bytes.size && u(cursor) == 255) cursor++
            if (cursor >= bytes.size) return null
            val marker = u(cursor++)
            if (marker == 218 || marker == 217) return null
            if (marker == 1 || marker in 208..215) continue
            if (cursor + 2 > bytes.size) return null
            val length = u(cursor) * 256 + u(cursor + 1)
            if (length < 2 || length > bytes.size - cursor) return null
            val start = cursor + 2
            val end = cursor + length
            cursor = end
            if (marker == 225) {
                val lens = readApp1(bytes, start, end) ?: continue
                return lens.ifEmpty { null }
            }
        }
        return null
    }

    private fun ByteArray.matchesAscii(start: Int, text: String) =
        text.indices.all { this[start + it].toInt() == text[it].code }

    // Offsets in the TIFF directory are relative to the end of the Exif signature.
    private fun readApp1(bytes: ByteArray, start: Int, end: Int): String? {
        if (end - start < 14 || !bytes.matchesAscii(start, "Exif\u0000\u0000")) return null
        fun u(i: Int) = bytes[i].toInt() and 255
        val base = start + 6
        val size = end - base
        val little = when {
            u(base) == 73 && u(base + 1) == 73 -> true
            u(base) == 77 && u(base + 1) == 77 -> false
            else -> return null
        }
        fun number(offset: Int, count: Int): Int? {
            if (offset < 0 || count > size || offset > size - count) return null
            var value = 0L
            for (i in 0 until count) value = value or
                (u(base + offset + i).toLong() shl (8 * if (little) i else count - 1 - i))
            return if (value <= Int.MAX_VALUE) value.toInt() else null
        }
        fun entry(ifd: Int, tag: Int): Int? {
            val count = number(ifd, 2) ?: return null
            if (count > 4096 || ifd > size - 2 || count > (size - ifd - 2) / 12) return null
            for (i in 0 until count) {
                val p = ifd + 2 + i * 12
                if (number(p, 2) == tag) return p
            }
            return null
        }
        if (number(2, 2) != 42) return null
        val first = number(4, 4) ?: return null
        val exifEntry = entry(first, 0x8769) ?: return null
        if (number(exifEntry + 2, 2) != 4 || number(exifEntry + 4, 4) != 1) return null
        val exif = number(exifEntry + 8, 4) ?: return null
        val noteEntry = entry(exif, 0x927c) ?: return null
        if (number(noteEntry + 2, 2) != 7) return null
        val noteCount = number(noteEntry + 4, 4) ?: return null
        val note = number(noteEntry + 8, 4) ?: return null
        if (noteCount < 14 || note > size - noteCount ||
            !bytes.matchesAscii(base + note, "Panasonic\u0000\u0000\u0000")) return null
        val lens = entry(note + 12, 0x0051) ?: return null
        if (lens > note + noteCount - 12 || number(lens + 2, 2) != 2) return null
        val count = number(lens + 4, 4) ?: return null
        if (count !in 2..256) return null
        val value = number(lens + 8, 4) ?: return null
        val offset = if (count <= 4) lens + 8 else value
        if (offset < note || offset > note + noteCount - count) return null
        val begin = base + offset
        var stop = begin
        while (stop < begin + count && bytes[stop] != 0.toByte()) {
            if (u(stop) !in 32..126) return null
            stop++
        }
        if (stop == begin) return null
        return String(bytes, begin, stop - begin, Charsets.US_ASCII).trim()
    }
}
