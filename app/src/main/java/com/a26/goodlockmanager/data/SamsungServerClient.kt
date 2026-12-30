package com.a26.goodlockmanager.data

import com.a26.goodlockmanager.model.CatalogResult
import com.a26.goodlockmanager.model.DeviceQueryProfile
import com.a26.goodlockmanager.model.GoodLockModule
import com.a26.goodlockmanager.model.StubDownloadInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object SamsungServerClient {

    private const val GOODLOCK_CATEGORY_ID = "0000005309"
    private const val CALLER_ID = "com.samsung.android.goodlock"
    private const val CALLER_VERSION = "301001000"
    private const val EXTUK = "0191d6627f38685f"
    private const val TIMEOUT_MS = 20_000

    suspend fun fetchModuleCatalog(profile: DeviceQueryProfile): CatalogResult = withContext(Dispatchers.IO) {
        val systemId = (System.currentTimeMillis() / 1000L) - 180L
        val query = buildString {
            append("contentCategoryID=").append(GOODLOCK_CATEGORY_ID)
            append("&versionCode=").append(CALLER_VERSION)
            append("&mcc=").append(enc(profile.mcc))
            append("&mnc=").append(enc(profile.mnc))
            append("&csc=").append(enc(profile.csc))
            append("&deviceId=").append(enc(profile.queryDeviceId))
            append("&sdkVer=").append(enc(profile.sdkVer))
            append("&callerId=").append(CALLER_ID)
            append("&extuk=").append(EXTUK)
            append("&abiType=64")
            append("&oneUiVersion=").append(enc(profile.oneUiVersion))
            append("&cc=NONE")
            append("&imgWidth=512")
            append("&imgHeight=512")
            append("&startNum=1")
            append("&endNum=100")
            append("&alignOrder=alphabetical")
            append("&installInfo=Y")
            append("&pd=0")
            append("&systemId=").append(systemId)
        }

        val candidates = listOf(
            "https://vas.samsungapps.com/product/getContentCategoryProductList.as?$query" to "Samsung Server (HTTPS)",
            "http://vas.samsungapps.com/product/getContentCategoryProductList.as?$query" to "Samsung Server (HTTP)",
            "https://raw.githubusercontent.com/corsicanu/goodlock_dump/main/xml/${profile.sdkVer}.xml" to "Mirror XML (SDK ${profile.sdkVer})"
        )

        var lastError: Exception? = null
        for ((urlStr, label) in candidates) {
            try {
                val xml = httpGetText(urlStr)
                val parsed = parseCatalogXml(xml)
                if (parsed.isNotEmpty()) {
                    return@withContext CatalogResult(parsed, label)
                }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IllegalStateException("Không thể tải danh sách module từ máy chủ Samsung: ${lastError?.message ?: "Empty response"}")
    }

    suspend fun fetchStubDownloadInfo(
        appId: String,
        profile: DeviceQueryProfile
    ): StubDownloadInfo = withContext(Dispatchers.IO) {
        val urlStr = buildString {
            append("https://vas.samsungapps.com/stub/stubDownload.as")
            append("?appId=").append(enc(appId))
            append("&callerId=").append(CALLER_ID)
            append("&callerVersion=").append(CALLER_VERSION)
            append("&extuk=").append(EXTUK)
            append("&deviceId=").append(enc(profile.queryDeviceId))
            append("&mcc=").append(enc(profile.mcc))
            append("&mnc=").append(enc(profile.mnc))
            append("&csc=").append(enc(profile.csc))
            append("&sdkVer=").append(enc(profile.sdkVer))
            append("&abiType=64")
            append("&oneUiVersion=").append(enc(profile.oneUiVersion))
            append("&isAutoUpdate=0")
            append("&cc=NONE")
            append("&pd=0")
            append("&updateType=ond")
            append("&versionCode=-1")
        }

        val xml = httpGetText(urlStr)
        parseStubXml(xml)
            ?: throw IllegalStateException("Máy chủ Samsung không trả về liên kết tải cho $appId")
    }

    private fun httpGetText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SamsungApps/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseCatalogXml(xml: String): List<GoodLockModule> {
        val result = mutableListOf<GoodLockModule>()
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var insideApp = false
        var currentTag: String? = null

        var productId = ""
        var productName = ""
        var appId = ""
        var iconUrl = ""
        var versionName = ""
        var versionCode = 0L
        var realContentSize = 0L
        var updateDescription = ""
        var description = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name
                    if (currentTag == "appInfo") {
                        insideApp = true
                        productId = ""
                        productName = ""
                        appId = ""
                        iconUrl = ""
                        versionName = ""
                        versionCode = 0L
                        realContentSize = 0L
                        updateDescription = ""
                        description = ""
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideApp && currentTag != null) {
                        val text = parser.text ?: ""
                        when (currentTag) {
                            "productID" -> productId += text
                            "productName" -> productName += text
                            "appId" -> appId += text
                            "iconImgURL" -> iconUrl += text
                            "versionName" -> versionName += text
                            "versionCode" -> versionCode = text.trim().toLongOrNull() ?: versionCode
                            "realContentSize" -> realContentSize = text.trim().toLongOrNull() ?: realContentSize
                            "updateDescription" -> updateDescription += text
                            "description" -> description += text
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "appInfo" && insideApp) {
                        insideApp = false
                        val cleanAppId = appId.trim()
                        if (cleanAppId.isNotEmpty()) {
                            result.add(
                                GoodLockModule(
                                    productId = productId.trim(),
                                    productName = productName.trim().ifEmpty { cleanAppId },
                                    appId = cleanAppId,
                                    iconUrl = iconUrl.trim(),
                                    versionName = versionName.trim(),
                                    versionCode = versionCode,
                                    realContentSize = realContentSize,
                                    updateDescription = updateDescription.trim(),
                                    description = description.trim()
                                )
                            )
                        }
                    }
                    currentTag = null
                }
            }
            eventType = parser.next()
        }
        return result
    }

    private fun parseStubXml(xml: String): StubDownloadInfo? {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(StringReader(xml))

        var currentTag: String? = null
        var appId = ""
        var productName = ""
        var versionName = ""
        var versionCode = 0L
        var downloadUri = ""
        var contentSize = 0L

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            when (eventType) {
                XmlPullParser.START_TAG -> currentTag = parser.name
                XmlPullParser.TEXT -> {
                    val text = parser.text ?: ""
                    when (currentTag) {
                        "appId" -> appId += text
                        "productName" -> productName += text
                        "versionName" -> versionName += text
                        "versionCode" -> versionCode = text.trim().toLongOrNull() ?: versionCode
                        "downloadURI" -> downloadUri += text
                        "contentSize" -> contentSize = text.trim().toLongOrNull() ?: contentSize
                    }
                }
                XmlPullParser.END_TAG -> currentTag = null
            }
            eventType = parser.next()
        }

        val cleanUri = downloadUri.trim()
        if (cleanUri.isEmpty()) return null
        return StubDownloadInfo(
            appId = appId.trim(),
            productName = productName.trim(),
            versionName = versionName.trim(),
            versionCode = versionCode,
            downloadUri = cleanUri,
            contentSize = contentSize
        )
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
