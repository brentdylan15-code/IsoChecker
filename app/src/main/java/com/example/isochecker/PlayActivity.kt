package com.example.isochecker

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.provider.OpenableColumns
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*
import java.io.File
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.concurrent.thread

class PlayActivity : Activity() {
    @Volatile private var cancelled = false
    @Volatile private var running = false
    private lateinit var stepText: TextView
    private lateinit var countText: TextView
    private lateinit var fileText: TextView
    private lateinit var bytesText: TextView
    private lateinit var statusText: TextView
    private lateinit var infoText: TextView
    private lateinit var filesBar: ProgressBar
    private lateinit var bytesBar: ProgressBar
    private lateinit var cancelButton: Button

    private val accent: Int get() = getSharedPreferences("settings", MODE_PRIVATE).getInt("accent", 0xFF38BDF8.toInt())
    private val light = 0xFFE5E7EB.toInt()
    private val muted = 0xFF94A3B8.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun mb(b: Long) = "%.1f MB".format(b / 1048576.0)
    private fun base(): File = getExternalFilesDir(null) ?: filesDir
    private fun ui(block: () -> Unit) { runOnUiThread { if (!isFinishing) block() } }
    private fun step(t: String) = ui { stepText.text = t }

    private fun text(parent: LinearLayout, t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.setTypeface(v.typeface, android.graphics.Typeface.BOLD)
        parent.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return v
    }

    private fun bar(parent: LinearLayout, height: Int): ProgressBar {
        val b = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        b.max = 1000
        b.progressTintList = ColorStateList.valueOf(accent)
        b.progressBackgroundTintList = ColorStateList.valueOf(0xFF1E293B.toInt())
        parent.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(height)).apply { topMargin = dp(8) })
        return b
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val settings = intent.getStringArrayListExtra("settings") ?: arrayListOf()

        val root = LinearLayout(this)
        root.orientation = LinearLayout.HORIZONTAL
        root.setBackgroundColor(0xFF0B1020.toInt())
        root.setPadding(dp(24), dp(16), dp(24), dp(16))

        val leftBox = LinearLayout(this)
        leftBox.orientation = LinearLayout.VERTICAL
        text(leftBox, "PLAY", 34f, accent, true)
        text(leftBox, "Copies the game so you can delete the ISO.", 13f, muted)
        text(leftBox, "\nGAME", 12f, accent, true)
        infoText = text(leftBox, "Checking...", 14f, light)
        text(leftBox, "\nSETTINGS (saved notes, not applied by this app)", 12f, accent, true)
        text(leftBox, settings.joinToString("\n"), 14f, light)
        val leftScroll = ScrollView(this)
        leftScroll.addView(leftBox)
        root.addView(leftScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        val right = LinearLayout(this)
        right.orientation = LinearLayout.VERTICAL
        right.gravity = Gravity.CENTER_VERTICAL
        stepText = text(right, "Starting...", 15f, accent, true)
        countText = text(right, "0/0", 44f, light, true)
        filesBar = bar(right, 14)
        fileText = text(right, "", 13f, light)
        fileText.maxLines = 1
        fileText.ellipsize = TextUtils.TruncateAt.MIDDLE
        bytesText = text(right, "", 12f, muted)
        bytesBar = bar(right, 6)
        statusText = text(right, "", 13f, light)
        cancelButton = Button(this)
        cancelButton.text = "Cancel"
        cancelButton.setOnClickListener {
            if (running) { cancelled = true; statusText.text = "Cancelling..." } else finish()
        }
        right.addView(cancelButton)
        val padButton = Button(this)
        padButton.text = "Controller"
        padButton.setOnClickListener { startActivity(Intent(this, ControllerActivity::class.java)) }
        right.addView(padButton)
        root.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.4f).apply { leftMargin = dp(24) })
        setContentView(root)

        val iso = intent.data
        if (iso == null) { statusText.text = "No ISO selected."; return }
        val tu = intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        start(iso, tu, settings)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (running) { cancelled = true; statusText.text = "Cancelling..." } else super.onBackPressed()
    }

    override fun onDestroy() {
        cancelled = true
        super.onDestroy()
    }

    private fun <T> open(uri: Uri, block: (FileChannel) -> T): T {
        val fd = contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file.")
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { s: FileInputStream -> block(s.channel) }
    }

    private fun start(iso: Uri, tu: Uri?, settings: List<String>) {
        running = true
        thread {
            var dest: File? = null
            try {
                val game = open(iso) { ch ->
                    step("Step 1/3  Checking ISO")
                    val g = Parsers.game(ch)
                    val d = File(base(), "games/" + g.platform.replace(" ", "") + "_" + g.titleId)
                    dest = d
                    ui { infoText.text = g.info }
                    if (File(d, ".complete").exists()) {
                        ui { countText.text = "OK"; fileText.text = "Already copied. Skipping." }
                    } else {
                        step("Step 2/3  Reading file list")
                        val list = Parsers.entries(ch, g)
                        require(list.isNotEmpty()) { "No files found in this ISO." }
                        val total = list.sumOf { it.size }
                        val free = StatFs(base().path).availableBytes
                        require(free >= total + (64L shl 20)) { "Not enough storage. Need ${mb(total)}, free ${mb(free)}." }
                        if (d.exists()) d.deleteRecursively()
                        d.mkdirs()
                        step("Step 2/3  Copying ${list.size} files and folders")
                        ui { filesBar.max = list.size }
                        Extractor.run(ch, list, d, { cancelled }) { i, n, name, done, all ->
                            ui {
                                countText.text = "$i/$n"
                                filesBar.progress = i
                                fileText.text = name
                                bytesText.text = "${mb(done)} / ${mb(all)}"
                                bytesBar.progress = if (all > 0) (done * 1000 / all).toInt() else 1000
                            }
                        }
                        File(d, ".complete").createNewFile()
                    }
                    g
                }
                val d = dest ?: error("Folder missing.")
                var tuMsg = "No title update selected."
                if (tu != null) {
                    step("Step 3/3  Title update")
                    val check = open(tu) { Parsers.update(it, game) }
                    val bad = check.startsWith("NO MATCH") || check.startsWith("NOT A TITLE") || check.startsWith("Unknown")
                    tuMsg = if (bad) "Title update NOT copied.\n$check" else { copyTu(tu, d); "Title update copied.\n$check" }
                }
                File(d, "settings.txt").writeText(settings.joinToString("\n"))
                File(d, "game_info.txt").writeText(game.info + "\n\n" + tuMsg)
                ui {
                    stepText.text = "DONE"
                    cancelButton.text = "Close"
                    statusText.text = "Saved in:\n${d.path}\n\nYou can delete the ISO now. Open your emulator and point it to this folder.\n\n$tuMsg"
                }
            } catch (e: Extractor.Cancelled) {
                dest?.takeIf { !File(it, ".complete").exists() }?.deleteRecursively()
                ui { Toast.makeText(this, "Cancelled", Toast.LENGTH_SHORT).show(); finish() }
            } catch (e: Exception) {
                dest?.takeIf { !File(it, ".complete").exists() }?.deleteRecursively()
                ui {
                    stepText.text = "ERROR"
                    cancelButton.text = "Close"
                    statusText.text = "${e.message ?: "unreadable file"}\nUse files stored on the phone."
                }
            } finally {
                running = false
            }
        }
    }

    private fun copyTu(uri: Uri, dest: File) {
        var name = "title_update.bin"
        contentResolver.query(uri, null, null, null, null)?.use { c ->
            val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (col >= 0 && c.moveToFirst()) name = c.getString(col) ?: name
        }
        val dir = File(dest, "TitleUpdate").apply { mkdirs() }
        val out = File(dir, Parsers.safe(name))
        var done = 0L
        val input = contentResolver.openInputStream(uri) ?: error("Cannot open title update.")
        input.use { src ->
            out.outputStream().use { dst ->
                val buf = ByteArray(1 shl 20)
                while (true) {
                    if (cancelled) throw Extractor.Cancelled()
                    val n = src.read(buf)
                    if (n < 0) break
                    dst.write(buf, 0, n)
                    done += n
                    ui { fileText.text = "TitleUpdate/${out.name}"; bytesText.text = mb(done) }
                }
            }
        }
    }
}
