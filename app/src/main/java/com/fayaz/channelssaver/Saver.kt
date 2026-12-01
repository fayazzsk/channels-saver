package com.fayaz.channelssaver

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.provider.MediaStore
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Finds the Channels video WeChat most recently cached on this phone and copies it
 * to Movies/WeChatChannels. Reading WeChat's folder needs Shizuku (no root).
 */
object Saver {

    private const val WECHAT_DIR = "/sdcard/Android/data/com.tencent.mm"

    data class CachedFile(val path: String, val size: Long, val modifiedSec: Long)

    sealed class Result {
        data class Saved(val name: String, val sizeMb: String) : Result()
        data class Encrypted(val name: String, val header: String) : Result()
        data class Problem(val message: String) : Result()
    }

    fun shizukuReady(): Boolean = try {
        Shizuku.pingBinder() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) {
        false
    }

    /** Runs a shell command with Shizuku's (adb-level) access. */
    private fun shell(cmd: String): Process {
        val m = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        m.isAccessible = true
        return m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
    }

    private fun shellText(cmd: String): String {
        val p = shell(cmd)
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        return out
    }

    /** Large files WeChat wrote in the last [minutes] minutes, newest first. */
    fun recentWeChatFiles(minutes: Int = 60, minKb: Int = 200): List<CachedFile> {
        val out = shellText(
            "find $WECHAT_DIR -type f -size +${minKb}k -mmin -$minutes " +
                "-exec stat -c '%Y|%s|%n' {} + 2>/dev/null"
        )
        return out.lineSequence().mapNotNull { line ->
            val parts = line.split("|", limit = 3)
            if (parts.size < 3) null
            else CachedFile(parts[2], parts[1].toLongOrNull() ?: 0, parts[0].toLongOrNull() ?: 0)
        }.sortedByDescending { it.modifiedSec }.toList()
    }

    /** Picks the newest file that lives in a Channels ("finder") cache folder. */
    fun latestChannelsVideo(): CachedFile? {
        val files = recentWeChatFiles()
        return files.firstOrNull { it.path.contains("finder", ignoreCase = true) && looksLikeVideoPath(it.path) }
            ?: files.firstOrNull { it.path.contains("finder", ignoreCase = true) }
    }

    private fun looksLikeVideoPath(p: String) =
        p.contains("video", ignoreCase = true) || p.endsWith(".mp4", ignoreCase = true)

    /** Reads the first 16 bytes and describes the file type. */
    fun header(path: String): ByteArray {
        val p = shell("head -c 16 '${path.replace("'", "'\\''")}'")
        val bytes = p.inputStream.readBytes()
        p.waitFor()
        return bytes
    }

    private fun isMp4(h: ByteArray) =
        h.size >= 8 && h[4] == 'f'.code.toByte() && h[5] == 't'.code.toByte() &&
            h[6] == 'y'.code.toByte() && h[7] == 'p'.code.toByte()

    private fun hex(h: ByteArray) = h.joinToString(" ") { "%02x".format(it) }

    fun saveLatest(ctx: Context): Result {
        if (!shizukuReady()) return Result.Problem("Shizuku is not running or not allowed. Open the app and tap step 1.")
        val file = try {
            latestChannelsVideo()
        } catch (e: Throwable) {
            return Result.Problem("Couldn't read WeChat's folder: ${e.message}")
        } ?: return Result.Problem(
            "No Channels video found from the last hour. Play the video in WeChat until the end, then try again."
        )

        val h = header(file.path)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val mp4 = isMp4(h)
        val name = if (mp4) "Channels_$stamp.mp4" else "Channels_$stamp.bin"

        val p = shell("cat '${file.path.replace("'", "'\\''")}'")
        copyToMediaStore(ctx, p.inputStream, name, if (mp4) "video/mp4" else "application/octet-stream", mp4)
        p.waitFor()

        val mb = "%.1f MB".format(file.size / 1048576.0)
        return if (mp4) Result.Saved(name, mb) else Result.Encrypted(name, hex(h))
    }

    private fun copyToMediaStore(ctx: Context, input: InputStream, name: String, mime: String, isVideo: Boolean) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                (if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_DOWNLOADS) + "/WeChatChannels"
            )
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val collection = if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        else MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val resolver = ctx.contentResolver
        val uri = resolver.insert(collection, values) ?: error("Could not create file")
        resolver.openOutputStream(uri)!!.use { out -> input.use { it.copyTo(out) } }
        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }

    /** Report listing recent WeChat files and their headers, for troubleshooting. */
    fun diagnose(): String {
        if (!shizukuReady()) return "Shizuku not ready."
        val files = try { recentWeChatFiles(minutes = 120, minKb = 100) } catch (e: Throwable) {
            return "Error reading WeChat folder: ${e.message}"
        }
        if (files.isEmpty()) return "No large WeChat files changed in the last 2 hours.\n" +
            "If you just watched a video, WeChat may keep its cache in private storage this app can't reach."
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return files.take(15).joinToString("\n\n") { f ->
            val h = try { header(f.path) } catch (e: Throwable) { ByteArray(0) }
            "${fmt.format(Date(f.modifiedSec * 1000))}  ${"%.1f".format(f.size / 1048576.0)} MB  " +
                (if (isMp4(h)) "[MP4]" else "[${hex(h.take(8).toByteArray())}]") +
                "\n" + f.path.removePrefix(WECHAT_DIR)
        }
    }
}
