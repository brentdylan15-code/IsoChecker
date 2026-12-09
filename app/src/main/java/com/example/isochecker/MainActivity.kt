package com.example.isochecker

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.*
import java.io.FileInputStream
import java.nio.channels.FileChannel
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private var iso: Uri? = null
    private var tu: Uri? = null
    private var job = 0
    private lateinit var output: TextView
    private lateinit var checkButton: Button
    private val spinners = HashMap<String, Spinner>()
    private val options = linkedMapOf(
        "Preset" to listOf("Potato", "Low", "Medium", "High", "Custom"),
        "Draw distance" to listOf("Near", "Medium", "Far"),
        "Quality" to listOf("Very low", "Low", "Medium", "High"),
        "FPS" to listOf("30", "45", "60", "120", "Unlimited")
    )

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
        }
        fun label(t: String) = TextView(this).apply { text = t; textSize = 16f; box.addView(this) }
        fun button(t: String, action: () -> Unit) = Button(this).apply {
            text = t; setOnClickListener { action() }; box.addView(this)
        }
        button("Pick ISO") { pick(1) }
        button("Pick Title Update") { pick(2) }
        checkButton = button("Check") { check() }
        button("Clear") {
            job++; iso = null; tu = null; checkButton.isEnabled = true; output.text = "Cleared."
        }
        button("Exit") { finish() }
        output = label("Pick an ISO.").apply { setTextIsSelectable(true) }
        label("\nSaved notes only. These do NOT change the game or emulator.")
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        for ((name, values) in options) {
            label(name)
            val s = Spinner(this)
            s.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, values)
            s.setSelection(prefs.getInt(name, 0).coerceIn(0, values.lastIndex))
            spinners[name] = s
            box.addView(s)
        }
        button("Apply preset") {
            val p = spinners.getValue("Preset").selectedItemPosition
            if (p < 4) {
                spinners.getValue("Draw distance").setSelection(intArrayOf(0, 0, 1, 2)[p])
                spinners.getValue("Quality").setSelection(p)
                spinners.getValue("FPS").setSelection(intArrayOf(0, 0, 0, 2)[p])
            }
        }
        button("Save settings") {
            val e = prefs.edit()
            spinners.forEach { (k, s) -> e.putInt(k, s.selectedItemPosition) }
            e.apply()
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(box as View) })
    }

    private fun pick(code: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
        startActivityForResult(i, code)
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        job++
        checkButton.isEnabled = true
        if (request == 1) { iso = uri; tu = null; output.text = "ISO selected. Pick an update or press Check." }
        else { tu = uri; output.text = "Update selected. Press Check." }
    }

    private fun <T> open(uri: Uri, block: (FileChannel) -> T): T {
        val fd = contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file.")
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { stream: FileInputStream -> block(stream.channel) }
    }

    private fun check() {
        val game = iso ?: run { output.text = "Pick an ISO first."; return }
        val update = tu
        val id = ++job
        checkButton.isEnabled = false
        output.text = "Checking..."
        thread {
            val text = try {
                val g = open(game) { Parsers.game(it) }
                val u = if (update == null) "No title update selected."
                        else open(update) { Parsers.update(it, g) }
                "${g.info}\n\n$u"
            } catch (e: Exception) {
                "Error: ${e.message ?: "unreadable file"}\nUse a file stored on the phone."
            }
            runOnUiThread {
                if (id == job) { output.text = text; checkButton.isEnabled = true }
            }
        }
    }
}
