package com.a26.goodlockmanager.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

object ModuleIconLoader {

    private val cache = object : LruCache<String, Bitmap>(64) {}

    fun load(imageView: ImageView, urlStr: String, scope: CoroutineScope) {
        imageView.tag = urlStr
        if (urlStr.isBlank()) {
            imageView.setImageResource(android.R.drawable.sym_def_app_icon)
            return
        }

        cache.get(urlStr)?.let { cached ->
            imageView.setImageBitmap(cached)
            return
        }

        imageView.setImageResource(android.R.drawable.sym_def_app_icon)
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 8000
                    }
                    try {
                        if (conn.responseCode in 200..299) {
                            conn.inputStream.use { BitmapFactory.decodeStream(it) }
                        } else {
                            null
                        }
                    } finally {
                        conn.disconnect()
                    }
                } catch (_: Exception) {
                    null
                }
            }
            if (bitmap != null) {
                cache.put(urlStr, bitmap)
                if (imageView.tag == urlStr) {
                    imageView.setImageBitmap(bitmap)
                }
            }
        }
    }
}
