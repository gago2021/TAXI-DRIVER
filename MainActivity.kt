package am.taxi.driver

import android.Manifest
import android.app.Activity
import android.app.TimePickerDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private class StopRow(val view: LinearLayout, val addr: EditText, val wait: EditText, val out: CheckBox)

    private val gpsLabel = "Իմ գտնվելու վայրը"

    private lateinit var fromEdit: EditText
    private lateinit var stopsContainer: LinearLayout
    private lateinit var timeBtn: Button
    private lateinit var calcBtn: Button
    private lateinit var resultView: TextView

    private val stopRows = mutableListOf<StopRow>()
    private val geoCache = HashMap<String, Pair<Double, Double>>()
    private var lastGeoTime = 0L

    private val prefs by lazy { getSharedPreferences("tariff", Context.MODE_PRIVATE) }
    private val executor = Executors.newSingleThreadExecutor()

    private var hour = 0
    private var minute = 0
    private var myLat: Double? = null
    private var myLon: Double? = null

    // key, label, default (Yandex Go Yerevan, Start class)
    private val settings = listOf(
        Triple("minprice", "Նվազագույն գին (դրամ)", "300"),
        Triple("inclkm", "Նվազագույնի մեջ ներառված կմ", "1"),
        Triple("inclmin", "Նվազագույնի մեջ ներառված րոպե", "2.5"),
        Triple("citykm", "Քաղաքում՝ 1 կմ-ի գին (դրամ)", "60"),
        Triple("citymin", "Քաղաքում՝ 1 րոպեի գին (դրամ)", "15"),
        Triple("subkm", "Քաղաքից դուրս՝ 1 կմ-ի գին (դրամ)", "130"),
        Triple("submin", "Քաղաքից դուրս՝ 1 րոպեի գին (դրամ)", "15"),
        Triple("waitmin", "Սպասում՝ 1 րոպեի գին (դրամ)", "25"),
        Triple("night", "Գիշերային գործակից (23:00–06:00)", "1"),
        Triple("rush", "Խցանումի գործակից (08:00–10:00, 17:00–19:00)", "1")
    )
    private val settingEdits = LinkedHashMap<String, EditText>()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun lp(top: Int = 8) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        val title = TextView(this).apply {
            text = "Տաքսի հաշվիչ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(title, lp())

        fromEdit = EditText(this).apply {
            hint = "Որտեղից (հասցե)"
            setSingleLine(true)
        }
        root.addView(fromEdit, lp(16))

        val gpsBtn = Button(this).apply {
            text = "📍 Իմ տեղը"
            setOnClickListener { useMyLocation() }
        }
        root.addView(gpsBtn, lp())

        val stopsLabel = TextView(this).apply {
            text = "Կանգառներ (հասցե + սպասում րոպեով)"
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(stopsLabel, lp(16))

        stopsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(stopsContainer, lp(0))
        addStopRow()

        val addStopBtn = Button(this).apply {
            text = "+ Ավելացնել կանգառ"
            setOnClickListener { addStopRow() }
        }
        root.addView(addStopBtn, lp())

        val cal = Calendar.getInstance()
        hour = cal.get(Calendar.HOUR_OF_DAY)
        minute = cal.get(Calendar.MINUTE)

        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        timeBtn = Button(this).apply {
            setOnClickListener {
                TimePickerDialog(this@MainActivity, { _, h, m ->
                    hour = h
                    minute = m
                    updateTimeText()
                }, hour, minute, true).show()
            }
        }
        val nowBtn = Button(this).apply {
            text = "Հիմա"
            setOnClickListener {
                val c = Calendar.getInstance()
                hour = c.get(Calendar.HOUR_OF_DAY)
                minute = c.get(Calendar.MINUTE)
                updateTimeText()
            }
        }
        timeRow.addView(timeBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        timeRow.addView(nowBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(timeRow, lp(16))
        updateTimeText()

        calcBtn = Button(this).apply {
            text = "Հաշվել գինը"
            setOnClickListener { calculate() }
        }
        root.addView(calcBtn, lp(16))

        resultView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setPadding(0, dp(16), 0, dp(16))
        }
        root.addView(resultView, lp())

        val settingsTitle = TextView(this).apply {
            text = "Սակագին (կարելի է փոխել)"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(settingsTitle, lp(24))

        for ((key, label, def) in settings) {
            root.addView(TextView(this).apply { text = label }, lp(12))
            val ed = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(prefs.getString(key, def))
                setSingleLine(true)
            }
            settingEdits[key] = ed
            root.addView(ed, lp(0))
        }

        val saveBtn = Button(this).apply {
            text = "Պահպանել սակագինը"
            setOnClickListener {
                val e = prefs.edit()
                for ((k, ed) in settingEdits) e.putString(k, ed.text.toString().trim())
                e.apply()
                toast("Պահպանվեց")
            }
        }
        root.addView(saveBtn, lp(16))
    }

    private fun addStopRow() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val addr = EditText(this).apply {
            hint = "Կանգառ (հասցե)"
            setSingleLine(true)
        }
        val wait = EditText(this).apply {
            hint = "սպասում ր"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
        }
        val del = Button(this).apply { text = "✕" }
        val out = CheckBox(this).apply { text = "Քաղաքից դուրս (դեպի այս կանգառ)" }
        val sr = StopRow(box, addr, wait, out)
        del.setOnClickListener {
            if (stopRows.size <= 1) {
                toast("Պետք է առնվազն մեկ կանգառ")
            } else {
                stopsContainer.removeView(box)
                stopRows.remove(sr)
            }
        }
        row.addView(addr, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(wait, LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(del, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(row, lp(0))
        box.addView(out, lp(0))
        stopRows.add(sr)
        stopsContainer.addView(box, lp(8))
    }

    private fun updateTimeText() {
        timeBtn.text = "🕒 Ժամ՝ " + String.format(Locale.US, "%02d:%02d", hour, minute)
    }

    private fun useMyLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1)
            return
        }
        val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        var best: Location? = null
        for (p in lm.getProviders(true)) {
            val l = try {
                lm.getLastKnownLocation(p)
            } catch (e: SecurityException) {
                null
            }
            if (l != null && (best == null || l.accuracy < best.accuracy)) best = l
        }
        if (best == null) {
            toast("Տեղը չգտա։ Բացիր քարտեզը մի պահ և նորից փորձիր։")
            return
        }
        myLat = best.latitude
        myLon = best.longitude
        fromEdit.setText(gpsLabel)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            useMyLocation()
        }
    }

    private fun num(key: String, def: Double): Double =
        prefs.getString(key, null)?.replace(',', '.')?.toDoubleOrNull() ?: def

    private fun fmt(n: Int) = String.format(Locale.US, "%,d", n).replace(',', ' ')

    private fun calculate() {
        val from = fromEdit.text.toString().trim()
        if (from.isEmpty()) {
            toast("Գրիր որտեղից")
            return
        }
        val stops = stopRows
            .map { Triple(it.addr.text.toString().trim(), it.wait.text.toString().trim().toIntOrNull() ?: 0, it.out.isChecked) }
            .filter { it.first.isNotEmpty() }
        if (stops.isEmpty()) {
            toast("Գրիր առնվազն մեկ կանգառ")
            return
        }
        val h = hour
        val mi = minute
        val waitMin = stops.fold(0) { acc, s -> acc + s.second }

        calcBtn.isEnabled = false
        resultView.text = "Հաշվում եմ…"

        executor.execute {
            try {
                val la = myLat
                val lo = myLon
                val points = mutableListOf<Pair<Double, Double>>()
                if (from == gpsLabel && la != null && lo != null) {
                    points.add(Pair(la, lo))
                } else {
                    points.add(geocodeCached(from) ?: throw Exception("Չգտա հասցեն՝ $from"))
                }
                for (s in stops) {
                    points.add(geocodeCached(s.first) ?: throw Exception("Չգտա հասցեն՝ ${s.first}"))
                }

                val legs = route(points)

                var cityKm = 0.0
                var cityMin = 0.0
                var subKm = 0.0
                var subMin = 0.0
                for (i in legs.indices) {
                    val legKm = legs[i].first / 1000.0
                    val legMin = legs[i].second / 60.0
                    val outside = i < stops.size && stops[i].third
                    if (outside) {
                        subKm += legKm
                        subMin += legMin
                    } else {
                        cityKm += legKm
                        cityMin += legMin
                    }
                }
                val km = cityKm + subKm
                val minutes = cityMin + subMin

                val minPrice = num("minprice", 300.0)
                val inclKm = num("inclkm", 1.0)
                val inclMin = num("inclmin", 2.5)
                val cityKmPrice = num("citykm", 60.0)
                val cityMinPrice = num("citymin", 15.0)
                val subKmPrice = num("subkm", 130.0)
                val subMinPrice = num("submin", 15.0)
                val waitPerMin = num("waitmin", 25.0)

                var mult = 1.0
                var reason = ""
                if (h >= 23 || h < 6) {
                    mult = num("night", 1.0)
                    reason = "գիշերային"
                } else if (h in 8..9 || h in 17..18) {
                    mult = num("rush", 1.0)
                    reason = "խցանումի ժամ"
                }

                val cost = cityKm * cityKmPrice + cityMin * cityMinPrice +
                    subKm * subKmPrice + subMin * subMinPrice
                val included = inclKm * cityKmPrice + inclMin * cityMinPrice
                val rawTrip = (minPrice + max(0.0, cost - included)) * mult
                val tripPrice = (rawTrip / 50.0).roundToInt() * 50
                val waitPrice = ((waitPerMin * waitMin) / 50.0).roundToInt() * 50
                val total = tripPrice + waitPrice

                val sb = StringBuilder()
                sb.append("Ընդամենը՝ ").append(fmt(total)).append(" դրամ\n\n")
                sb.append("Ճանապարհ՝ ").append(fmt(tripPrice)).append(" դրամ (")
                    .append(String.format(Locale.US, "%.1f", km))
                    .append(" կմ, մոտ ").append(minutes.roundToInt()).append(" րոպե)\n")
                if (subKm > 0.0) {
                    sb.append("Քաղաքից դուրս՝ ").append(String.format(Locale.US, "%.1f", subKm)).append(" կմ\n")
                }
                sb.append("Կանգառներ՝ ").append(stops.size).append("\n")
                if (waitMin > 0) {
                    sb.append("Սպասում՝ ").append(waitMin / 60).append(" ժ ").append(waitMin % 60)
                        .append(" ր, ").append(fmt(waitPrice)).append(" դրամ\n")
                }
                sb.append("Ժամ՝ ").append(String.format(Locale.US, "%02d:%02d", h, mi)).append("\n")
                if (mult != 1.0) sb.append("Գործակից՝ ×").append(mult).append(" (").append(reason).append(")\n")

                runOnUiThread {
                    resultView.text = sb.toString()
                    calcBtn.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread {
                    resultView.text = "Սխալ՝ " + (e.message ?: "ինտերնետ չկա")
                    calcBtn.isEnabled = true
                }
            }
        }
    }

    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "TaxiDriverArmenia/1.0 (personal app)")
        c.connectTimeout = 10000
        c.readTimeout = 15000
        val code = c.responseCode
        if (code != 200) throw Exception("Սերվերի սխալ $code")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    // cached lookup; waits so that we do not send more than 1 request per second
    private fun geocodeCached(q: String): Pair<Double, Double>? {
        val key = q.lowercase()
        val cached = geoCache[key]
        if (cached != null) return cached
        val pause = 1100 - (System.currentTimeMillis() - lastGeoTime)
        if (pause > 0) Thread.sleep(pause)
        val res = geocode(q)
        lastGeoTime = System.currentTimeMillis()
        if (res != null) geoCache[key] = res
        return res
    }

    // returns (lat, lon)
    private fun geocode(q: String): Pair<Double, Double>? {
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1" +
            "&countrycodes=am&accept-language=hy&viewbox=44.35,40.30,44.65,40.05" +
            "&q=" + URLEncoder.encode(q, "UTF-8")
        val arr = JSONArray(httpGet(url))
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return Pair(o.getString("lat").toDouble(), o.getString("lon").toDouble())
    }

    // returns one (distance meters, duration seconds) pair per leg, in order
    private fun route(pts: List<Pair<Double, Double>>): List<Pair<Double, Double>> {
        val coords = pts.joinToString(";") { "${it.second},${it.first}" }
        val url = "https://router.project-osrm.org/route/v1/driving/" + coords + "?overview=false"
        val o = JSONObject(httpGet(url))
        if (o.getString("code") != "Ok") throw Exception("Ճանապարհը չգտա")
        val legs = o.getJSONArray("routes").getJSONObject(0).getJSONArray("legs")
        val res = mutableListOf<Pair<Double, Double>>()
        for (i in 0 until legs.length()) {
            val l = legs.getJSONObject(i)
            res.add(Pair(l.getDouble("distance"), l.getDouble("duration")))
        }
        return res
    }
}
