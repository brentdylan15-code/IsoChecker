package com.example.isochecker

import java.io.File
import java.io.FileOutputStream
import java.nio.channels.FileChannel

object Extractor {
    class Cancelled : Exception()

    fun run(
        src: FileChannel, entries: List<Entry>, dest: File, cancel: () -> Boolean,
        progress: (Int, Int, String, Long, Long) -> Unit
    ) {
        val all = entries.sumOf { it.size }
        val root = dest.canonicalPath + File.separator
        var done = 0L
        var lastUi = 0L
        for ((i, e) in entries.withIndex()) {
            if (cancel()) throw Cancelled()
            val f = File(dest, e.path)
            require(f.canonicalPath.startsWith(root)) { "Unsafe file name: ${e.path}" }
            progress(i, entries.size, e.path, done, all)
            if (e.dir) {
                f.mkdirs()
            } else {
                f.parentFile?.mkdirs()
                FileOutputStream(f).use { o ->
                    val out = o.channel
                    var p = 0L
                    while (p < e.size) {
                        if (cancel()) throw Cancelled()
                        val n = src.transferTo(e.pos + p, minOf(4L shl 20, e.size - p), out)
                        require(n > 0) { "Could not read ${e.path}. The ISO may be damaged." }
                        p += n
                        done += n
                        val now = System.nanoTime()
                        if (now - lastUi > 150_000_000L) {
                            lastUi = now
                            progress(i, entries.size, e.path, done, all)
                        }
                    }
                }
            }
            progress(i + 1, entries.size, e.path, done, all)
        }
    }
}
