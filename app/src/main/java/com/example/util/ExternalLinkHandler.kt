package com.example.util

import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import com.example.R
import java.net.URISyntaxException

object ExternalLinkHandler {

    private val externalAppHosts = setOf(
        "wa.me",
        "api.whatsapp.com",
        "chat.whatsapp.com",
        "t.me",
        "telegram.me",
        "m.me",
        "facebook.com",
        "www.facebook.com",
        "m.facebook.com",
        "instagram.com",
        "www.instagram.com",
        "youtube.com",
        "www.youtube.com",
        "youtu.be",
        "play.google.com",
    )

    private val customSchemes = setOf(
        "tel",
        "mailto",
        "sms",
        "smsto",
        "whatsapp",
        "tg",
        "fb",
        "fb-messenger",
        "market",
        "upi",
        "intent",
    )

    fun shouldOpenExternally(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme in customSchemes) return true
        if (scheme != "http" && scheme != "https") return true

        val host = uri.host?.lowercase() ?: return false
        return externalAppHosts.any { host == it || host.endsWith(".$it") }
    }

    fun openExternalUri(context: Context, uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        if (scheme == "intent") {
            return handleIntentUri(context, uri.toString())
        }

        val intent = when (scheme) {
            "tel" -> Intent(Intent.ACTION_DIAL, uri)
            "mailto", "sms", "smsto" -> Intent(Intent.ACTION_SENDTO, uri)
            else -> Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
        }
        return launchSafe(context, intent)
    }

    private fun handleIntentUri(context: Context, rawUri: String): Boolean {
        return try {
            val intent = Intent.parseUri(rawUri, Intent.URI_INTENT_SCHEME).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                component = null
                selector = null
            }
            if (launchSafe(context, intent)) {
                true
            } else {
                val fallback = intent.getStringExtra("browser_fallback_url")
                if (!fallback.isNullOrBlank()) {
                    val fallbackUri = Uri.parse(fallback)
                    if (fallbackUri.scheme.equals("https", ignoreCase = true)) {
                        launchSafe(context, Intent(Intent.ACTION_VIEW, fallbackUri))
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
        } catch (_: URISyntaxException) {
            false
        }
    }

    fun enqueueDownload(
        context: Context,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
    ) {
        try {
            val uri = Uri.parse(url)
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(uri).apply {
                setMimeType(mimeType)
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("cookie", cookies)
                }
                addRequestHeader("User-Agent", userAgent)
                setTitle(fileName)
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            Toast.makeText(
                context,
                context.getString(R.string.download_started, fileName),
                Toast.LENGTH_SHORT,
            ).show()
        } catch (_: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.download_failed),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private fun launchSafe(context: Context, intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(
                context,
                context.getString(R.string.error_no_app_found),
                Toast.LENGTH_SHORT,
            ).show()
            false
        } catch (_: Exception) {
            Toast.makeText(
                context,
                context.getString(R.string.error_no_app_found),
                Toast.LENGTH_SHORT,
            ).show()
            false
        }
    }
}
