package com.example.isochecker

import android.Manifest
import android.content.ClipData
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.provider.OpenableColumns
import android.view.Gravity
import java.io.File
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
    private lateinit var driverInfo: TextView
    private val spinners = HashMap<String, Spinner>()
    private val options = linkedMapOf(
        "Preset" to listOf("Potato", "Low", "Medium", "High", "Custom"),
        "Draw distance" to listOf("Near", "Medium", "Far"),
        "Quality" to listOf("Very low", "Low", "Medium", "High"),
        "FPS" to listOf("30", "45", "60", "120", "Unlimited"),
        "Driver" to listOf("System driver", "Turnip driver"),
        "Vulkan" to listOf("1.1", "1.2", "1.3")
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
        label("${Build.MANUFACTURER} ${Build.MODEL} | Android ${Build.VERSION.RELEASE}").apply { gravity = Gravity.START }
        label(vulkanText())
        button("Pick ISO") { pick(1) }
        button("Pick Title Update") { pick(2) }
        checkButton = button("Check") { check() }
        button("Clear") {
            job++; iso = null; tu = null; checkButton.isEnabled = true; output.text = "Cleared."
        }
        button("Exit") { finish() }
        button("PLAY") { play() }
        button("Upload Turnip driver") { pick(3) }
        button("Storage access") {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 9)
        }
        driverInfo = label(savedDriver())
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
        if (request == 3) { saveDriver(uri); return }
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

    private fun play() {
        val game = iso ?: run { output.text = "Pick an ISO first."; return }
        val i = Intent(this, PlayActivity::class.java).setData(game)
        tu?.let { i.clipData = ClipData.newRawUri("tu", it) }
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val list = arrayListOf<String>()
        for (k in options.keys) list.add("$k: ${spinners.getValue(k).selectedItem}")
        list.add("Turnip file: " + (File(filesDir, "turnip").listFiles()?.firstOrNull()?.name ?: "none"))
        i.putStringArrayListExtra("settings", list)
        startActivity(i)
    }

    private fun vulkanText(): String {
        val pm = packageManager
        val v = when {
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x403000) -> "1.3"
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x402000) -> "1.2"
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_VERSION, 0x401000) -> "1.1"
            pm.hasSystemFeature(PackageManager.FEATURE_VULKAN_HARDWARE_LEVEL) -> "1.0"
            else -> "not supported"
        }
        return "System Vulkan: $v"
    }

    private fun savedDriver(): String {
        val f = File(filesDir, "turnip").listFiles()?.firstOrNull()
        return if (f == null) "No Turnip driver saved. Saved only; this app cannot load it into a game."
        else "Turnip saved: ${f.name} (${f.length() / 1024} KB). Saved only; this app cannot load it into a game."
    }

    private fun saveDriver(uri: Uri) {
        driverInfo.text = "Saving..."
        thread {
            val msg = try {
                var name = "turnip_driver"
                contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0 && c.moveToFirst()) name = c.getString(col)
                }
                name = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
                val dir = File(filesDir, "turnip").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, name)
                val input = contentResolver.openInputStream(uri) ?: error("Cannot open file.")
                input.use { src -> out.outputStream().use { dst -> src.copyTo(dst) } }
                savedDriver()
            } catch (e: Exception) { "Driver error: ${e.message}" }
            runOnUiThread { driverInfo.text = msg }
        }
    }
}
