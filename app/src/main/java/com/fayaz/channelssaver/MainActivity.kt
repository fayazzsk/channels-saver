package com.fayaz.channelssaver

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import kotlin.concurrent.thread

class MainActivity : Activity() {

    companion object {
        const val ACTION_SAVE = "com.fayaz.channelssaver.SAVE"
        private const val REQ = 42
    }

    private lateinit var status: TextView
    private lateinit var report: TextView

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        runOnUiThread {
            say(if (result == PackageManager.PERMISSION_GRANTED) "Shizuku connected. You're ready." else "Shizuku permission denied.")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permListener)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
        }
        fun btn(text: String, onClick: () -> Unit) = Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 17f
            setOnClickListener { onClick() }
            col.addView(this)
        }

        col.addView(TextView(this).apply {
            text = "Channels Saver"
            textSize = 26f
            setTypeface(null, Typeface.BOLD)
        })
        col.addView(TextView(this).apply {
            text = "1. Install Shizuku and start it (one time after each reboot).\n" +
                "2. In WeChat, play a Channels video to the end.\n" +
                "3. Tap Save — or use the \"Save WeChat video\" tile in your notification shade."
            textSize = 15f
            setPadding(0, pad / 2, 0, pad)
        })

        btn("1. Connect Shizuku") { connectShizuku() }
        btn("⬇  Save latest Channels video") { save() }
        btn("Diagnose (if saving fails)") { diagnose() }
        btn("Get Shizuku (free)") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
        }

        status = TextView(this).apply {
            textSize = 16f
            setPadding(0, pad, 0, pad / 2)
            gravity = Gravity.START
        }
        col.addView(status)

        report = TextView(this).apply {
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setOnLongClickListener {
                val cm = getSystemService(ClipboardManager::class.java)
                cm.setPrimaryClip(ClipData.newPlainText("report", text))
                Toast.makeText(this@MainActivity, "Report copied", Toast.LENGTH_SHORT).show()
                true
            }
        }
        col.addView(report)

        setContentView(ScrollView(this).apply { addView(col) })
        say(if (Saver.shizukuReady()) "Ready." else "Step 1: start Shizuku, then tap Connect.")
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permListener)
        super.onDestroy()
    }

    private fun handle(i: Intent?) {
        if (i?.action == ACTION_SAVE) save()
    }

    private fun say(s: String) { status.text = s }

    private fun connectShizuku() {
        try {
            if (!Shizuku.pingBinder()) {
                say("Shizuku isn't running. Open the Shizuku app and tap Start (via Wireless debugging).")
                return
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) say("Shizuku connected. You're ready.")
            else Shizuku.requestPermission(REQ)
        } catch (e: Throwable) {
            say("Shizuku not installed. Tap \"Get Shizuku\".")
        }
    }

    private fun save() {
        say("Saving…")
        report.text = ""
        thread {
            val r = try { Saver.saveLatest(this) } catch (e: Throwable) { Saver.Result.Problem("Error: ${e.message}") }
            runOnUiThread {
                when (r) {
                    is Saver.Result.Saved -> {
                        say("✅ Saved ${r.name} (${r.sizeMb}) to Movies/WeChatChannels")
                        Toast.makeText(this, "Video saved to Gallery", Toast.LENGTH_LONG).show()
                    }
                    is Saver.Result.Encrypted -> say(
                        "⚠️ Found the video, but WeChat has encrypted it, so it won't play yet.\n" +
                            "Saved the raw file as Download/WeChatChannels/${r.name}.\n" +
                            "Send that file (and the Diagnose report) to Claude so the decryption can be added.\n" +
                            "Header: ${r.header}"
                    )
                    is Saver.Result.Problem -> say("❌ ${r.message}")
                }
            }
        }
    }

    private fun diagnose() {
        say("Scanning WeChat's folder…")
        thread {
            val text = try { Saver.diagnose() } catch (e: Throwable) { "Error: ${e.message}" }
            runOnUiThread {
                say("Report below — long-press it to copy.")
                report.text = text
            }
        }
    }
}
