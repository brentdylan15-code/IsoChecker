package com.example.isochecker

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

data class Game(
    val platform: String, val titleId: String, val mediaId: String = "",
    val version: Long = 0, val info: String,
    val base: Long = 0, val rootPos: Long = 0, val rootSize: Long = 0
)

data class Entry(val path: String, val pos: Long, val size: Long, val dir: Boolean)

object Parsers {
    private fun read(c: FileChannel, pos: Long, len: Int): ByteBuffer {
        require(pos >= 0 && len >= 0 && pos + len <= c.size()) { "File is cut off or damaged." }
        val b = ByteBuffer.allocate(len)
        while (b.hasRemaining()) require(c.read(b, pos + b.position()) > 0) { "Could not read file." }
        b.flip()
        return b
    }
    private fun text(b: ByteBuffer, off: Int, len: Int) = String(b.array(), off, len, Charsets.ISO_8859_1)
    private fun u32(b: ByteBuffer, off: Int) = b.getInt(off).toLong() and 0xFFFFFFFFL
    private fun hex(v: Long) = "%08X".format(v)

    fun game(c: FileChannel): Game {
        for (base in longArrayOf(0, 0x0FD90000, 0x02080000, 0x18300000)) {
            if (base + 0x10800 <= c.size() && text(read(c, base + 0x10000, 20), 0, 20) == "MICROSOFT*XBOX*MEDIA")
                return xbox(c, base)
        }
        if (c.size() >= 0x8800 && text(read(c, 0x8000, 6), 1, 5) == "CD001") return ps3(c)
        error("Not a readable Xbox 360 or PS3 ISO.")
    }

    private fun xbox(c: FileChannel, base: Long): Game {
        val v = read(c, base + 0x10000, 32).order(ByteOrder.LITTLE_ENDIAN)
        val size = u32(v, 24)
        require(size in 14..4_000_000) { "Bad Xbox directory." }
        val dir = read(c, base + u32(v, 20) * 2048, size.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        val todo = ArrayDeque(listOf(0))
        val seen = HashSet<Int>()
        while (todo.isNotEmpty()) {
            val o = todo.removeLast()
            if (o + 14 > size || !seen.add(o)) continue
            val left = dir.getShort(o).toInt() and 0xFFFF
            val right = dir.getShort(o + 2).toInt() and 0xFFFF
            if (left == 0xFFFF) continue
            val n = dir.get(o + 13).toInt() and 0xFF
            if (o + 14 + n <= size && text(dir, o + 14, n).equals("default.xex", true))
                return xex(c, base + u32(dir, o + 4) * 2048).copy(base = base, rootPos = base + u32(v, 20) * 2048, rootSize = size)
            if (left != 0) todo.add(left * 4)
            if (right != 0) todo.add(right * 4)
        }
        error("default.xex not found.")
    }

    private fun xex(c: FileChannel, start: Long): Game {
        val h = read(c, start, 24)
        require(text(h, 0, 4) == "XEX2") { "default.xex is not a valid XEX2 file." }
        val count = u32(h, 20)
        require(count in 1..256) { "Bad XEX header." }
        val table = read(c, start + 24, count.toInt() * 8)
        for (i in 0 until count.toInt()) {
            if (u32(table, i * 8) != 0x00040006L) continue
            val e = read(c, start + u32(table, i * 8 + 4), 24)
            val media = hex(u32(e, 0))
            val ver = u32(e, 4)
            val title = hex(u32(e, 12))
            return Game("Xbox 360", title, media, ver,
                "Xbox 360\nTitle ID: $title\nMedia ID: $media\nVersion: ${hex(ver)}\nDisc: ${e.get(18)}/${e.get(19)}")
        }
        error("Game ID not found in default.xex.")
    }

    /** Returns (position, size) of a file or folder inside an ISO9660 folder. */
    private fun find(c: FileChannel, dir: Pair<Long, Long>, name: String): Pair<Long, Long> {
        require(dir.second in 1..4_000_000) { "Bad ISO directory." }
        val d = read(c, dir.first, dir.second.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        var o = 0
        while (o < d.limit()) {
            val len = d.get(o).toInt() and 0xFF
            if (len == 0) { o = (o / 2048 + 1) * 2048; continue }
            require(len >= 34 && o + len <= d.limit()) { "Bad ISO entry." }
            val n = d.get(o + 32).toInt() and 0xFF
            require(33 + n <= len) { "Bad ISO name." }
            if (text(d, o + 33, n).substringBefore(';').equals(name, true))
                return u32(d, o + 2) * 2048 to u32(d, o + 10)
            o += len
        }
        error("$name not found. This may not be a PS3 game ISO.")
    }

    private fun ps3(c: FileChannel): Game {
        val v = read(c, 0x8000, 2048).order(ByteOrder.LITTLE_ENDIAN)
        val root = u32(v, 158) * 2048 to u32(v, 166)
        val file = find(c, find(c, root, "PS3_GAME"), "PARAM.SFO")
        require(file.second in 20..65536) { "Bad PARAM.SFO." }
        val s = read(c, file.first, file.second.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        require(text(s, 1, 3) == "PSF") { "PARAM.SFO is unreadable. The ISO may be encrypted or damaged." }
        val keys = s.getInt(8)
        val data = s.getInt(12)
        val count = s.getInt(16)
        require(count in 1..256) { "Bad PARAM.SFO." }
        val map = HashMap<String, String>()
        for (i in 0 until count) {
            val e = 20 + i * 16
            val k = keys + (s.getShort(e).toInt() and 0xFFFF)
            var end = k
            while (s.get(end) != 0.toByte()) end++
            val len = s.getInt(e + 4)
            val at = data + s.getInt(e + 12)
            map[text(s, k, end - k)] = String(s.array(), at, len, Charsets.UTF_8).trimEnd('\u0000')
        }
        val id = map["TITLE_ID"] ?: error("PS3 game ID missing.")
        return Game("PS3", id,
            info = "PS3\n${map["TITLE"] ?: ""}\nGame ID: $id\nDisc version: ${map["APP_VER"] ?: map["VERSION"] ?: "?"}", rootPos = root.first, rootSize = root.second)
    }

    fun safe(name: String): String {
        val n = name.replace(Regex("[^A-Za-z0-9 ._()\\-]"), "_")
        return if (n.isEmpty() || n.all { it == '.' }) "_" else n
    }

    fun entries(c: FileChannel, g: Game): List<Entry> {
        val out = ArrayList<Entry>()
        if (g.platform == "Xbox 360") xboxWalk(c, g.base, g.rootPos, g.rootSize, "", 0, out)
        else isoWalk(c, g.rootPos, g.rootSize, "", 0, out)
        return out
    }

    private fun xboxWalk(c: FileChannel, base: Long, pos: Long, size: Long, prefix: String, depth: Int, out: MutableList<Entry>) {
        require(depth <= 32) { "Folders are nested too deep." }
        require(size in 1..4_000_000) { "Bad Xbox folder." }
        val d = read(c, pos, size.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        val todo = ArrayDeque(listOf(0))
        val seen = HashSet<Int>()
        while (todo.isNotEmpty()) {
            val o = todo.removeLast()
            if (o < 0 || o + 14 > size || !seen.add(o)) continue
            val left = d.getShort(o).toInt() and 0xFFFF
            val right = d.getShort(o + 2).toInt() and 0xFFFF
            if (left == 0xFFFF) continue
            val sector = u32(d, o + 4)
            val len = u32(d, o + 8)
            val attr = d.get(o + 12).toInt()
            val n = d.get(o + 13).toInt() and 0xFF
            require(o + 14 + n <= size) { "Bad Xbox entry." }
            require(out.size < 200_000) { "Too many files." }
            val name = safe(text(d, o + 14, n))
            val at = base + sector * 2048
            if ((attr and 0x10) != 0) {
                out.add(Entry(prefix + name, at, 0, true))
                if (len > 0) xboxWalk(c, base, at, len, "$prefix$name/", depth + 1, out)
            } else {
                require(at + len <= c.size()) { "ISO is cut off. File $name is incomplete." }
                out.add(Entry(prefix + name, at, len, false))
            }
            if (left != 0) todo.add(left * 4)
            if (right != 0) todo.add(right * 4)
        }
    }

    private fun isoWalk(c: FileChannel, pos: Long, size: Long, prefix: String, depth: Int, out: MutableList<Entry>) {
        require(depth <= 32) { "Folders are nested too deep." }
        require(size in 1..4_000_000) { "Bad ISO folder." }
        val d = read(c, pos, size.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        var o = 0
        while (o < d.limit()) {
            val len = d.get(o).toInt() and 0xFF
            if (len == 0) { o = (o / 2048 + 1) * 2048; continue }
            require(len >= 34 && o + len <= d.limit()) { "Bad ISO entry." }
            val n = d.get(o + 32).toInt() and 0xFF
            require(33 + n <= len) { "Bad ISO name." }
            val first = d.get(o + 33).toInt()
            if (!(n == 1 && (first == 0 || first == 1))) {
                require(out.size < 200_000) { "Too many files." }
                val name = safe(text(d, o + 33, n).substringBefore(';'))
                val at = u32(d, o + 2) * 2048
                val sz = u32(d, o + 10)
                if ((d.get(o + 25).toInt() and 2) != 0) {
                    out.add(Entry(prefix + name, at, 0, true))
                    if (sz > 0) isoWalk(c, at, sz, "$prefix$name/", depth + 1, out)
                } else {
                    require(at + sz <= c.size()) { "ISO is cut off. File $name is incomplete." }
                    out.add(Entry(prefix + name, at, sz, false))
                }
            }
            o += len
        }
    }

    fun update(c: FileChannel, g: Game): String {
        val magic = text(read(c, 0, 4), 0, 4)
        if (magic == "\u007FPKG") {
            if (g.platform != "PS3") return "NO MATCH: PS3 update, but the game is Xbox 360."
            val content = text(read(c, 0x30, 36), 0, 36).trimEnd('\u0000')
            return if (content.contains(g.titleId))
                "GAME ID MATCHES: $content\nUpdate version and install order were NOT checked."
            else "NO MATCH: update is for $content"
        }
        if (magic == "CON " || magic == "LIVE" || magic == "PIRS") {
            if (g.platform != "Xbox 360") return "NO MATCH: Xbox 360 package, but the game is PS3."
            val h = read(c, 0x340, 0x24)
            if (u32(h, 4) != 0x000B0000L) return "NOT A TITLE UPDATE: this is another kind of package."
            val media = hex(u32(h, 0x14))
            val ver = u32(h, 0x18)
            val base = u32(h, 0x1C)
            val title = hex(u32(h, 0x20))
            val result = when {
                title != g.titleId -> "NO MATCH: different Title ID."
                media != g.mediaId -> "NO MATCH: different Media ID."
                base != g.version -> "WARNING: IDs match, but the base version differs."
                else -> "MATCH: Title ID, Media ID and base version."
            }
            return "$result\nUpdate Title ID: $title\nMedia ID: $media\nVersion: ${hex(ver)}\nBase: ${hex(base)}"
        }
        return "Unknown title update file."
    }
}
