package com.livechart.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class PnrPassenger(val serial: String, val booking: String, val current: String)

data class PnrStatus(
    val pnr: String,
    val trainNo: String,
    val trainName: String,
    val journeyDate: String,
    val from: String,
    val to: String,
    val boarding: String,
    val upto: String,
    val cls: String,
    val quota: String,
    val chartStatus: String,
    val fare: String,
    val passengers: List<PnrPassenger>,
    val raw: String,
) {
    val chartPrepared: Boolean get() = chartStatus.contains("prepared", true) && !chartStatus.contains("not", true)
}

/**
 * PNR enquiry on www.indianrail.gov.in. The site asks a small arithmetic captcha;
 * the app shows that image and the user types the answer.
 */
class PnrClient {
    private val base = "https://www.indianrail.gov.in/enquiry"
    private val referer = "$base/PNR/PnrEnquiry.html?locale=en"
    private val ua = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val cookies = HashMap<String, Cookie>()
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS, ConnectionSpec.COMPATIBLE_TLS))
        .cookieJar(object : CookieJar {
            override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
                synchronized(this@PnrClient.cookies) { cookies.forEach { this@PnrClient.cookies[it.name] = it } }
            }

            override fun loadForRequest(url: HttpUrl): List<Cookie> =
                synchronized(cookies) { cookies.values.filter { it.matches(url) } }
        })
        .build()

    private fun get(url: String, ajax: Boolean): Request = Request.Builder().url(url)
        .header("User-Agent", ua)
        .header("Referer", referer)
        .header("Accept", if (ajax) "*/*" else "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        .apply { if (ajax) header("X-Requested-With", "XMLHttpRequest") }
        .build()

    /** Starts a session and returns the captcha PNG. */
    suspend fun captcha(): ByteArray = withContext(Dispatchers.IO) {
        try {
            http.newCall(get("$base/CaptchaConfig", true)).execute().close()
            http.newCall(get("$base/captchaDraw.png?${System.currentTimeMillis()}", false)).execute().use { r ->
                if (!r.isSuccessful) throw IrctcException("Could not load captcha (HTTP ${r.code}).")
                r.body?.bytes() ?: throw IrctcException("Empty captcha image.")
            }
        } catch (e: IrctcException) {
            throw e
        } catch (e: Exception) { e.rethrowIfCancelled();
            throw IrctcException("Could not reach indianrail.gov.in. Check your internet connection.")
        }
    }

    suspend fun status(pnr: String, answer: String): PnrStatus = withContext(Dispatchers.IO) {
        val url = "$base/CommonCaptcha".toHttpUrl().newBuilder()
            .addQueryParameter("inputCaptcha", answer.trim())
            .addQueryParameter("inputPnrNo", pnr.trim())
            .addQueryParameter("inputPage", "PNR")
            .addQueryParameter("language", "en")
            .build().toString()
        val text = try {
            http.newCall(get(url, true)).execute().use { it.body?.string().orEmpty() }
        } catch (e: Exception) { e.rethrowIfCancelled();
            throw IrctcException("Could not reach indianrail.gov.in. Check your internet connection.")
        }
        val o = safely { JSONObject(text) }.getOrElse { throw IrctcException("Unexpected reply from PNR enquiry. Try again.") }
        val err = o.s("errorMessage")
        if (err.isNotEmpty()) throw IrctcException(err)
        val pax = o.arr("passengerList").objects().map { p ->
            fun status(details: String, st: String, coach: String, berth: String): String {
                val d = p.s(details)
                if (d.isNotEmpty()) return d
                return listOf(p.s(st), p.s(coach), p.s(berth)).filter { it.isNotEmpty() && it != "0" }.joinToString("/")
            }
            PnrPassenger(
                serial = p.s("passengerSerialNumber"),
                booking = status("bookingStatusDetails", "bookingStatus", "bookingCoachId", "bookingBerthNo"),
                current = status("currentStatusDetails", "currentStatus", "currentCoachId", "currentBerthNo"),
            )
        }
        PnrStatus(
            pnr = o.s("pnrNumber").ifEmpty { pnr },
            trainNo = o.s("trainNumber"),
            trainName = o.s("trainName"),
            journeyDate = o.s("dateOfJourney"),
            from = o.s("sourceStation"),
            to = o.s("destinationStation"),
            boarding = o.s("boardingPoint").ifEmpty { o.s("sourceStation") },
            upto = o.s("reservationUpto").ifEmpty { o.s("destinationStation") },
            cls = o.s("journeyClass"),
            quota = o.s("quota"),
            chartStatus = o.s("chartStatus"),
            fare = o.first("ticketFare", "bookingFare"),
            passengers = pax,
            raw = text,
        )
    }
}
