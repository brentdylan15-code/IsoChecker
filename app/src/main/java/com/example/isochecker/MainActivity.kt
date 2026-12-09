package com.example.isochecker

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.io.File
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
    private lateinit var isoLabel: TextView
    private lateinit var tuLabel: TextView
    private lateinit var bgView: ImageView
    private val spinners = HashMap<String, Spinner>()
    private val options = linkedMapOf(
        "Preset" to listOf("Potato", "Low", "Medium", "High", "Custom"),
        "Draw distance" to listOf("Near", "Medium", "Far"),
        "Quality" to listOf("Very low", "Low", "Medium", "High"),
        "FPS" to listOf("30", "45", "60", "120", "Unlimited"),
        "Driver" to listOf("System driver", "Turnip driver"),
        "Vulkan" to listOf("1.1", "1.2", "1.3")
    )

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val accent = 0xFF38BDF8.toInt()
    private val muted = 0xFF94A3B8.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(parent: LinearLayout, t: String, size: Float, color: Int, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = size
        v.setTextColor(color)
        if (bold) v.setTypeface(v.typeface, Typeface.BOLD)
        parent.addView(v, LinearLayout.LayoutParams(MATCH, WRAP))
        return v
    }

    private fun styled(t: String, fill: Int, height: Int, action: () -> Unit): Button {
        val b = Button(this)
        b.text = t
        b.isAllCaps = true
        b.textSize = 13f
        b.setTextColor(Color.WHITE)
        b.setTypeface(b.typeface, Typeface.BOLD)
        b.minHeight = 0
        b.minimumHeight = dp(height)
        val shape = GradientDrawable()
        shape.cornerRadius = dp(14).toFloat()
        shape.setColor(fill)
        shape.setStroke(dp(1), 0x55FFFFFF)
        b.background = RippleDrawable(ColorStateList.valueOf(0x44FFFFFF), shape, null)
        b.stateListAnimator = null
        b.setOnClickListener { action() }
        return b
    }

    private fun pair(parent: LinearLayout, a: View, b: View?) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val m = dp(4)
        row.addView(a, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(m, m, m, m) })
        if (b != null) row.addView(b, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(m, m, m, m) })
        else row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        parent.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun card(name: String, values: List<String>, prefs: SharedPreferences): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.setPadding(dp(10), dp(6), dp(10), dp(6))
        val shape = GradientDrawable()
        shape.cornerRadius = dp(12).toFloat()
        shape.setColor(0x66111827)
        shape.setStroke(dp(1), 0x33FFFFFF)
        c.background = shape
        label(c, name.uppercase(), 10f, accent, true)
        val s = Spinner(this)
        s.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, values)
        s.setSelection(prefs.getInt(name, 0).coerceIn(0, values.lastIndex))
        spinners[name] = s
        c.addView(s, LinearLayout.LayoutParams(MATCH, WRAP))
        return c
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)

        val frame = FrameLayout(this)
        frame.fitsSystemWindows = true
        frame.background = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFF0B1020.toInt(), 0xFF1E1B4B.toInt(), 0xFF4C1D95.toInt())
        )
        bgView = ImageView(this)
        bgView.scaleType = ImageView.ScaleType.CENTER_CROP
        frame.addView(bgView, FrameLayout.LayoutParams(MATCH, MATCH))
        val scrim = View(this)
        scrim.setBackgroundColor(0xB0050816.toInt())
        frame.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))

        val content = LinearLayout(this)
        content.orientation = LinearLayout.HORIZONTAL
        content.setPadding(dp(24), dp(12), dp(24), dp(12))
        frame.addView(content, FrameLayout.LayoutParams(MATCH, MATCH))

        // Left column: device, title, status
        val left = LinearLayout(this)
        left.orientation = LinearLayout.VERTICAL
        label(left, "${Build.MANUFACTURER} ${Build.MODEL}  |  Android ${Build.VERSION.RELEASE}", 13f, muted, true)
        label(left, vulkanText(), 13f, accent, true)
        label(left, "\nISO", 44f, Color.WHITE, true)
        label(left, "LAUNCHER", 30f, accent, true)
        isoLabel = label(left, "\nISO: none", 14f, Color.WHITE)
        tuLabel = label(left, "Title update: none", 14f, Color.WHITE)
        output = label(left, "\nPick an ISO.", 13f, muted)
        output.setTextIsSelectable(true)
        driverInfo = label(left, "\n" + savedDriver(), 11f, muted)
        val leftScroll = ScrollView(this)
        leftScroll.addView(left)
        content.addView(leftScroll, LinearLayout.LayoutParams(0, MATCH, 1f))

        // Right column: buttons and settings
        val right = LinearLayout(this)
        right.orientation = LinearLayout.VERTICAL
        val play = styled("PLAY", 0xFF2563EB.toInt(), 64) { play() }
        play.textSize = 22f
        right.addView(play, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(4), dp(4), dp(8)) })
        val dark = 0x88111827.toInt()
        checkButton = styled("Check", dark, 46) { check() }
        pair(right, styled("Pick ISO", dark, 46) { pick(1) }, styled("Pick Title Update", dark, 46) { pick(2) })
        pair(right, checkButton, styled("Clear", dark, 46) {
            job++; iso = null; tu = null; checkButton.isEnabled = true
            isoLabel.text = "\nISO: none"; tuLabel.text = "Title update: none"; output.text = "\nCleared."
        })
        pair(right, styled("Upload Turnip", dark, 46) { pick(3) }, styled("Storage access", dark, 46) {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 9)
        })
        pair(right, styled("Set picture", dark, 46) { pick(4) }, styled("Remove picture", dark, 46) {
            File(filesDir, "bg.jpg").delete(); bgView.setImageDrawable(null)
        })
        label(right, "\nSETTINGS (saved notes, they do not change the game)", 11f, accent, true)
        for (row in options.entries.chunked(2)) {
            val a = card(row[0].key, row[0].value, prefs)
            val b = if (row.size > 1) card(row[1].key, row[1].value, prefs) else null
            pair(right, a, b)
        }
        pair(right, styled("Apply preset", dark, 46) {
            val p = spinners.getValue("Preset").selectedItemPosition
            if (p < 4) {
                spinners.getValue("Draw distance").setSelection(intArrayOf(0, 0, 1, 2)[p])
                spinners.getValue("Quality").setSelection(p)
                spinners.getValue("FPS").setSelection(intArrayOf(0, 0, 0, 2)[p])
            }
        }, styled("Save settings", dark, 46) {
            val e = prefs.edit()
            spinners.forEach { (k, s) -> e.putInt(k, s.selectedItemPosition) }
            e.apply()
            Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        })
        right.addView(styled("Exit", 0x88991B1B.toInt(), 46) { finish() },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        val rightScroll = ScrollView(this)
        rightScroll.addView(right)
        content.addView(rightScroll, LinearLayout.LayoutParams(0, MATCH, 1.2f).apply { leftMargin = dp(20) })

        setContentView(frame)
        loadBackground()
    }

    private fun loadBackground() {
        val f = File(filesDir, "bg.jpg")
        if (!f.exists()) return
        try { bgView.setImageBitmap(BitmapFactory.decodeFile(f.path)) } catch (e: Throwable) { f.delete() }
    }

    private fun pick(code: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        i.type = if (code == 4) "image/*" else "*/*"
        startActivityForResult(i, code)
    }

    private fun fileName(uri: Uri): String {
        var name = "file"
        try {
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                val col = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (col >= 0 && c.moveToFirst()) name = c.getString(col) ?: name
            }
        } catch (e: Exception) { }
        return name
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        super.onActivityResult(request, result, data)
        val uri = data?.data ?: return
        if (result != RESULT_OK) return
        if (request == 3) { saveDriver(uri); return }
        if (request == 4) { saveBackground(uri); return }
        job++
        checkButton.isEnabled = true
        if (request == 1) {
            iso = uri; tu = null
            isoLabel.text = "\nISO: ${fileName(uri)}"
            tuLabel.text = "Title update: none"
            output.text = "\nISO selected. Pick an update or press Check."
        } else {
            tu = uri
            tuLabel.text = "Title update: ${fileName(uri)}"
            output.text = "\nUpdate selected. Press Check."
        }
    }

    private fun saveBackground(uri: Uri) {
        thread {
            var bmp: Bitmap? = null
            var err: String? = null
            try {
                val bounds = BitmapFactory.Options()
                bounds.inJustDecodeBounds = true
                val s1 = contentResolver.openInputStream(uri) ?: error("Cannot open picture.")
                s1.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "That is not a picture." }
                var sample = 1
                while (bounds.outWidth / sample > 2000 || bounds.outHeight / sample > 2000) sample *= 2
                val opts = BitmapFactory.Options()
                opts.inSampleSize = sample
                val s2 = contentResolver.openInputStream(uri) ?: error("Cannot open picture.")
                val decoded = s2.use { BitmapFactory.decodeStream(it, null, opts) } ?: error("Cannot read picture.")
                File(filesDir, "bg.jpg").outputStream().use { decoded.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                bmp = decoded
            } catch (e: Throwable) {
                err = e.message ?: "Picture failed."
            }
            runOnUiThread {
                val b = bmp
                if (b != null) bgView.setImageBitmap(b)
                else Toast.makeText(this, err ?: "Picture failed.", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun <T> open(uri: Uri, block: (FileChannel) -> T): T {
        val fd = contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file.")
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { stream: FileInputStream -> block(stream.channel) }
    }

    private fun check() {
        val game = iso ?: run { output.text = "\nPick an ISO first."; return }
        val update = tu
        val id = ++job
        checkButton.isEnabled = false
        output.text = "\nChecking..."
        thread {
            val text = try {
                val g = open(game) { Parsers.game(it) }
                val u = if (update == null) "No title update selected."
                        else open(update) { Parsers.update(it, g) }
                "\n${g.info}\n\n$u"
            } catch (e: Exception) {
                "\nError: ${e.message ?: "unreadable file"}\nUse a file stored on the phone."
            }
            runOnUiThread {
                if (id == job) { output.text = text; checkButton.isEnabled = true }
            }
        }
    }

    private fun play() {
        val game = iso ?: run { output.text = "\nPick an ISO first."; return }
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
        driverInfo.text = "\nSaving..."
        thread {
            val msg = try {
                val name = Parsers.safe(fileName(uri))
                val dir = File(filesDir, "turnip").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, name)
                val input = contentResolver.openInputStream(uri) ?: error("Cannot open file.")
                input.use { src -> out.outputStream().use { dst -> src.copyTo(dst) } }
                "\n" + savedDriver()
            } catch (e: Exception) { "\nDriver error: ${e.message}" }
            runOnUiThread { driverInfo.text = msg }
        }
    }
}
