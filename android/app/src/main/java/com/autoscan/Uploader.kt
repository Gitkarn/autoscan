package com.autoscan

import android.content.ContentUris
import android.content.Context
import android.content.SharedPreferences
import android.provider.MediaStore
import android.util.Log
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("autoscan", Context.MODE_PRIVATE)

object Uploader {
    private const val TAG = "autoscan"
    private val IMAGES = MediaStore.Images.Media.EXTERNAL_CONTENT_URI

    // Camera photos only: screenshots and downloads live elsewhere (Pictures/, Download/).
    @Suppress("DEPRECATION")
    private const val CAMERA_ONLY = "${MediaStore.Images.Media.DATA} LIKE '%/DCIM/%'"

    /** Remember the newest existing photo so the gallery's backlog is not uploaded. Only the first time. */
    fun initBaseline(ctx: Context) {
        val p = prefs(ctx)
        if (p.contains("last_id")) return
        val max = ctx.contentResolver.query(
            IMAGES, arrayOf(MediaStore.Images.Media._ID), CAMERA_ONLY, null, "${MediaStore.Images.Media._ID} DESC"
        )?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L
        p.edit().putLong("last_id", max).apply()
    }

    /**
     * Uploads every camera photo newer than the saved id, oldest first.
     * Returns false if something should be retried later (network down, wrong token, server error).
     */
    fun syncNew(ctx: Context, stopped: () -> Boolean): Boolean {
        val p = prefs(ctx)
        val base = p.getString("url", "").orEmpty().trim().trimEnd('/')
        val token = p.getString("token", "").orEmpty()
        if (base.isEmpty() || !p.contains("last_id")) return true // not set up yet

        while (!stopped()) {
            val last = p.getLong("last_id", 0)
            val rows = ArrayList<Pair<Long, String>>()
            ctx.contentResolver.query(
                IMAGES,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME),
                "$CAMERA_ONLY AND ${MediaStore.Images.Media._ID} > ?",
                arrayOf(last.toString()),
                "${MediaStore.Images.Media._ID} ASC"
            )?.use { c ->
                while (c.moveToNext()) rows.add(c.getLong(0) to (c.getString(1) ?: "${c.getLong(0)}.jpg"))
            }
            if (rows.isEmpty()) return true // also catches photos taken while we were uploading
            for ((id, name) in rows) {
                if (stopped()) return false
                if (!upload(ctx, base, token, id, name)) return false
                p.edit().putLong("last_id", id).apply()
            }
        }
        return false
    }

    /** true = done with this photo (sent, or permanently unsendable); false = retry later. IOException = retry later. */
    private fun upload(ctx: Context, base: String, token: String, id: Long, name: String): Boolean {
        val uri = ContentUris.withAppendedId(IMAGES, id)
        val afd = try {
            ctx.contentResolver.openAssetFileDescriptor(uri, "r")
        } catch (e: FileNotFoundException) {
            null
        }
        if (afd == null || afd.length < 0) { // deleted meanwhile / unknown size: skip rather than block the queue
            afd?.close()
            return true
        }
        return afd.use { file ->
            val conn = URL("$base/upload").openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 5_000
                conn.readTimeout = 30_000
                conn.setFixedLengthStreamingMode(file.length) // server needs Content-Length, not chunked
                conn.setRequestProperty("X-Token", token)
                conn.setRequestProperty("X-Filename", URLEncoder.encode(name, "UTF-8"))
                file.createInputStream().use { input -> conn.outputStream.use { out -> input.copyTo(out) } }
                val code = conn.responseCode
                if (code != 200) Log.w(TAG, "upload $name -> HTTP $code")
                // 401 = wrong token (user will fix it, keep the photo queued); other 4xx = server refused it for good.
                code == 200 || (code in 400..499 && code != 401)
            } finally {
                conn.disconnect()
            }
        }
    }
}
