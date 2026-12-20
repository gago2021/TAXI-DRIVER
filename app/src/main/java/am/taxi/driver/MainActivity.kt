package am.taxi.driver

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.roundToInt

class MainActivity : Activity() {

    private class StopRow(
        val view: LinearLayout,
        val label: TextView,
        val addr: AutoCompleteTextView,
        val wait: EditText,
        val out: CheckBox
    )

    private val gpsLabel = "Իմ գտնվելու վայրը"
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var fromEdit: AutoCompleteTextView
    private lateinit var socEdit: EditText
    private lateinit var defaultWaitEdit: EditText
    private lateinit var allOutsideCheck: CheckBox
    private lateinit var mountainCheck: CheckBox
    private lateinit var chargeGroup: RadioGroup
    private lateinit var rbHome: RadioButton
    private lateinit var rbFast: RadioButton
    private lateinit var stopsContainer: LinearLayout
    private lateinit var stopsCountView: TextView
    private lateinit var timeBtn: Button
    private lateinit var calcBtn: Button
    private lateinit var shareBtn: Button
    private lateinit var navBtn: Button
    private lateinit var resultView: TextView

    private val stopRows = mutableListOf<StopRow>()
    private val geoCache = HashMap<String, Pair<Double, Double>>()
    private var lastGeoTime = 0L

    private var lastClientText = ""
    private var lastPoints: List<Pair<Double, Double>> = emptyList()

    private val prefs by lazy { getSharedPreferences("taxi_ev_prefs", Context.MODE_PRIVATE) }
    private val executor = Executors.newSingleThreadExecutor()
    private val suggestExecutor = Executors.newSingleThreadExecutor()

    private var hour = 0
    private var minute = 0
    private var myLat: Double? = null
    private var myLon: Double? = null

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
        Triple("rush", "Խցանումի գործակից (08:00–10:00, 17:00–19:00)", "1"),
        Triple("batkwh", "EV մարտկոցի տարողություն (կՎտժ — Q05: 52)", "52"),
        Triple("evcons", "EV ծախս՝ կՎտժ / 100 կմ (ամառ 17 / ձմեռ 21)", "17"),
        Triple("homekwh", "Տան լիցքավորում (AC)՝ 1 կՎտժ (դրամ)", "53"),
        Triple("fastkwh", "Արագ կայան (DC)՝ 1 կՎտժ (դրամ)", "120"),
        Triple("commpct", "Յանդեքսի միջնորդավճար (%)", "0")
    )
    private val settingEdits = LinkedHashMap<String, EditText>()

    private val fastStations = arrayOf(
        "Երևան — Erebuni Mall (iCharge / DC)",
        "Երևան — Բուռնազյան հատված (iCharge / DC)",
        "Երևան — Կենտրոն / Մայրուղիներ (Go Energy / iCharge)",
        "Աբովյան / Հրազդան / Սևան ուղղություն (DC)",
        "Աշտարակ / Գյումրի / Վանաձոր ուղղություն (DC)",
        "Արտաշատ / Գառնի–Գեղարդ / Եղեգնաձոր–Գորիս ուղղություն"
    )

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
            setPadding(dp(14), dp(20), dp(14), dp(32))
            setBackgroundColor(Color.parseColor("#F5F6F8"))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        // Վերին վերնագիր
        val title = TextView(this).apply {
            text = "Տաքսի & EV Հաշվիչ — Q05"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
        }
        root.addView(title, lp(0))

        // Գործիքների տող 1
        val topTools1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presetsBtn = Button(this).apply {
            text = "Շաբլոններ"
            setOnClickListener { showPresetsDialog() }
        }
        val stationsBtn = Button(this).apply {
            text = "⚡ Կայաններ"
            setOnClickListener { showStationsDialog() }
        }
        val chargeCalcBtn = Button(this).apply {
            text = "Լիցքավորում"
            setOnClickListener { showChargeCalcDialog() }
        }
        topTools1.addView(presetsBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topTools1.addView(stationsBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topTools1.addView(chargeCalcBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(topTools1, lp(8))

        // Գործիքների տող 2
        val topTools2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val offlineBtn = Button(this).apply {
            text = "Անցանց (կմ)"
            setOnClickListener { showOfflineCalcDialog() }
        }
        val histBtn = Button(this).apply {
            text = "Պատմություն"
            setOnClickListener { showHistory() }
        }
        val reportBtn = Button(this).apply {
            text = "Հաշվետվություն"
            setOnClickListener { showReportDialog() }
        }
        topTools2.addView(offlineBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topTools2.addView(histBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topTools2.addView(reportBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(topTools2, lp(2))

        fromEdit = createAddressInput("Որտեղից (մեկնարկի հասցե)")
        root.addView(fromEdit, lp(12))

        val gpsSocRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val gpsBtn = Button(this).apply {
            text = "📍 Իմ տեղը (GPS)"
            setOnClickListener { useMyLocation() }
        }
        socEdit = EditText(this).apply {
            hint = "Մարտկոց %"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(prefs.getString("soc_pct", "100"))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        gpsSocRow.addView(gpsBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        gpsSocRow.addView(socEdit, LinearLayout.LayoutParams(dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(gpsSocRow, lp(6))

        // Ամառ / Ձմեռ
        val seasonRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val summerBtn = Button(this).apply {
            text = "☀ Ամառ (17 կՎտժ)"
            setOnClickListener { setSeasonConsumption(17.0, "Ամառային ծախս՝ 17 կՎտժ/100 կմ") }
        }
        val winterBtn = Button(this).apply {
            text = "❄ Ձմեռ (21 կՎտժ)"
            setOnClickListener { setSeasonConsumption(21.0, "Ձմեռային ծախս՝ 21 կՎտժ/100 կմ") }
        }
        seasonRow.addView(summerBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        seasonRow.addView(winterBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(seasonRow, lp(6))

        // Տուրերի արագ կառավարում
        val tourRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        allOutsideCheck = CheckBox(this).apply {
            text = "Բոլորը քաղաքից դուրս"
            setOnCheckedChangeListener { _, isChecked ->
                stopRows.forEach { it.out.isChecked = isChecked }
            }
        }
        defaultWaitEdit = EditText(this).apply {
            hint = "Ստանդ. սպաս. (ր)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setBackgroundColor(Color.WHITE)
            setPadding(dp(8), dp(6), dp(8), dp(6))
        }
        tourRow.addView(allOutsideCheck, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        tourRow.addView(defaultWaitEdit, LinearLayout.LayoutParams(dp(140), ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(tourRow, lp(8))

        mountainCheck = CheckBox(this).apply {
            text = "⛰ Լեռնային երթուղի (+15% EV ծախս)"
            isChecked = prefs.getBoolean("mountain", false)
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean("mountain", isChecked).apply()
            }
        }
        root.addView(mountainCheck, lp(2))

        stopsCountView = TextView(this).apply {
            setTypeface(null, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Color.parseColor("#111827"))
        }
        root.addView(stopsCountView, lp(12))

        stopsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(stopsContainer, lp(4))
        addStopRow()

        val stopActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val addStopBtn = Button(this).apply {
            text = "+ Կանգառ"
            setOnClickListener { addStopRow() }
        }
        val returnBtn = Button(this).apply {
            text = "↩ Վերադարձ"
            setOnClickListener {
                val from = fromEdit.text.toString().trim()
                if (from.isEmpty()) {
                    toast("Նախ գրիր մեկնարկի հասցեն")
                } else {
                    addStopRow(prefillAddress = from, prefillWait = "0")
                }
            }
        }
        val clearBtn = Button(this).apply {
            text = "🗑 Մաքրել"
            setOnClickListener {
                stopsContainer.removeAllViews()
                stopRows.clear()
                allOutsideCheck.isChecked = false
                addStopRow()
                resultView.text = ""
                lastClientText = ""
                lastPoints = emptyList()
                shareBtn.isEnabled = false
                navBtn.isEnabled = false
            }
        }
        stopActions.addView(addStopBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stopActions.addView(returnBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        stopActions.addView(clearBtn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(stopActions, lp(8))

        val chargeLabel = TextView(this).apply {
            text = "Հաշվել հոսանքի ծախսը ըստ՝"
            setTypeface(null, Typeface.BOLD)
        }
        root.addView(chargeLabel, lp(12))

        chargeGroup = RadioGroup(this).apply { orientation = LinearLayout.HORIZONTAL }
        rbHome = RadioButton(this).apply {
            text = "Տուն (AC)"
            isChecked = prefs.getBoolean("use_home", true)
        }
        rbFast = RadioButton(this).apply {
            text = "Արագ կայան (DC)"
            isChecked = !prefs.getBoolean("use_home", true)
        }
        chargeGroup.addView(rbHome)
        chargeGroup.addView(rbFast)
        chargeGroup.setOnCheckedChangeListener { _, _ ->
            prefs.edit().putBoolean("use_home", rbHome.isChecked).apply()
        }
        root.addView(chargeGroup, lp(2))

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
        root.addView(timeRow, lp(10))
        updateTimeText()

        calcBtn = Button(this).apply {
            text = "ՀԱՇՎԵԼ ԳԻՆԸ ԵՎ ԾԱԽՍԸ"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1D4ED8"))
            setOnClickListener { calculate() }
        }
        root.addView(calcBtn, lp(14))

        val actionAfterCalc = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        shareBtn = Button(this).apply {
            text = "📤 Կիսել հաճախորդի հետ"
            isEnabled = false
            setOnClickListener { shareClientSummary() }
        }
        navBtn = Button(this).apply {
            text = "🧭 Yandex Navigator"
            isEnabled = false
            setOnClickListener { openYandexNavigator() }
        }
        actionAfterCalc.addView(shareBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actionAfterCalc.addView(navBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(actionAfterCalc, lp(6))

        resultView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(Color.parseColor("#111827"))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        root.addView(resultView, lp(10))

        val settingsTitle = TextView(this).apply {
            text = "Սակագին և EV կարգավորումներ"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#111827"))
        }
        root.addView(settingsTitle, lp(22))

        for ((key, label, def) in settings) {
            root.addView(TextView(this).apply { text = label }, lp(10))
            val ed = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                setText(prefs.getString(key, def))
                setSingleLine(true)
                setBackgroundColor(Color.WHITE)
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            settingEdits[key] = ed
            root.addView(ed, lp(2))
        }

        val saveBtn = Button(this).apply {
            text = "Պահպանել կարգավորումները"
            setOnClickListener {
                val e = prefs.edit()
                for ((k, ed) in settingEdits) e.putString(k, ed.text.toString().trim())
                e.putString("soc_pct", socEdit.text.toString().trim().ifEmpty { "100" })
                e.apply()
                toast("Պահպանվեց")
            }
        }
        root.addView(saveBtn, lp(14))
    }

    private fun createAddressInput(hintText: String): AutoCompleteTextView {
        val actv = AutoCompleteTextView(this).apply {
            hint = hintText
            setSingleLine(true)
            threshold = 3
            setBackgroundColor(Color.WHITE)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        var pendingSearch: Runnable? = null
        actv.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim() ?: ""
                pendingSearch?.let { mainHandler.removeCallbacks(it) }
                if (q.length < 3 || q == gpsLabel) return
                val task = Runnable {
                    suggestExecutor.execute {
                        try {
                            val list = fetchSuggestions(q)
                            if (list.isNotEmpty()) {
                                mainHandler.post {
                                    val adapter = ArrayAdapter(
                                        this@MainActivity,
                                        android.R.layout.simple_dropdown_item_1line,
                                        list
                                    )
                                    actv.setAdapter(adapter)
                                    if (actv.hasFocus()) actv.showDropDown()
                                }
                            }
                        } catch (_: Exception) {
                        }
                    }
                }
                pendingSearch = task
                mainHandler.postDelayed(task, 550)
            }
        })
        return actv
    }

    private fun fetchSuggestions(q: String): List<String> {
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=5" +
            "&countrycodes=am&accept-language=hy&q=" + URLEncoder.encode(q, "UTF-8")
        val arr = JSONArray(httpGet(url))
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val name = arr.getJSONObject(i).optString("display_name")
            if (name.isNotEmpty()) out.add(name)
        }
        return out
    }

    private fun setSeasonConsumption(kwhPer100: Double, msg: String) {
        val formatted = if (kwhPer100 % 1.0 == 0.0) kwhPer100.toInt().toString() else kwhPer100.toString()
        settingEdits["evcons"]?.setText(formatted)
        prefs.edit().putString("evcons", formatted).apply()
        toast(msg)
    }

    private fun showPresetsDialog() {
        val names = arrayOf(
            "Երևան → Գեղարդ → Գառնի → Քարերի սիմֆոնիա → Երևան",
            "Երևան → Սևան → Դիլիջան → Երևան",
            "Երևան → Խոր Վիրապ → Նորավանք → Երևան"
        )
        AlertDialog.Builder(this)
            .setTitle("Պատրաստի տուրերի շաբլոններ")
            .setItems(names) { _, which ->
                stopsContainer.removeAllViews()
                stopRows.clear()
                fromEdit.setText("Երևան")
                allOutsideCheck.isChecked = true
                mountainCheck.isChecked = true
                when (which) {
                    0 -> {
                        defaultWaitEdit.setText("30")
                        addStopRow("Գեղարդի վանք", "30")
                        addStopRow("Գառնու տաճար", "30")
                        addStopRow("Քարերի սիմֆոնիա", "30")
                        addStopRow("Երևան", "0")
                    }
                    1 -> {
                        defaultWaitEdit.setText("45")
                        addStopRow("Սևանավանք", "45")
                        addStopRow("Դիլիջան", "60")
                        addStopRow("Երևան", "0")
                    }
                    2 -> {
                        defaultWaitEdit.setText("40")
                        addStopRow("Խոր Վիրապ", "40")
                        addStopRow("Նորավանք", "45")
                        addStopRow("Երևան", "0")
                    }
                }
                toast("Շաբլոնը լրացվեց")
            }
            .setNegativeButton("Փակել", null)
            .show()
    }

    private fun showStationsDialog() {
        val anchor = fromEdit.text.toString().trim().ifEmpty {
            stopRows.firstOrNull { it.addr.text.toString().trim().isNotEmpty() }?.addr?.text?.toString()?.trim()
                ?: "Երևան"
        }
        AlertDialog.Builder(this)
            .setTitle("Արագ լիցքավորման կայաններ (DC)")
            .setItems(fastStations) { _, which ->
                val picked = fastStations[which]
                if (which <= 2) {
                    addStopRow(prefillAddress = picked, prefillWait = "15")
                } else {
                    openMapsStationSearch(picked)
                }
            }
            .setPositiveButton("Քարտեզում՝ «$anchor»-ի մոտ") { _, _ ->
                openMapsStationSearch("EV fast charger near $anchor Armenia")
            }
            .setNegativeButton("Փակել", null)
            .show()
    }

    private fun openMapsStationSearch(query: String) {
        try {
            val uri = Uri.parse("geo:0,0?q=" + Uri.encode(query))
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (_: Exception) {
            toast("Քարտեզի հավելված չգտնվեց")
        }
    }

    private fun showChargeCalcDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val curEd = EditText(this).apply {
            hint = "Ներկա մարտկոց (%)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(socEdit.text.toString().trim().ifEmpty { "20" })
        }
        val targetEd = EditText(this).apply {
            hint = "Ցանկալի մարտկոց (%)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("80")
        }
        val kwEd = EditText(this).apply {
            hint = "Կայանի հզորություն (կՎտ, օր. 60 կամ 7)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(if (rbHome.isChecked) "7" else "60")
        }
        box.addView(curEd)
        box.addView(targetEd)
        box.addView(kwEd)

        AlertDialog.Builder(this)
            .setTitle("Լիցքավորման հաշվիչ (Q05: ${num("batkwh", 52.0).toInt()} կՎտժ)")
            .setView(box)
            .setPositiveButton("Հաշվել") { _, _ ->
                val cur = (curEd.text.toString().toDoubleOrNull() ?: 20.0).coerceIn(0.0, 100.0)
                val target = (targetEd.text.toString().toDoubleOrNull() ?: 80.0).coerceIn(0.0, 100.0)
                val kw = max(1.0, kwEd.text.toString().replace(',', '.').toDoubleOrNull() ?: 60.0)
                if (target <= cur) {
                    toast("Ցանկալի % պիտի մեծ լինի ներկայից")
                    return@setPositiveButton
                }
                val batKwh = max(1.0, num("batkwh", 52.0))
                val needKwh = batKwh * ((target - cur) / 100.0)
                val kwhPrice = if (rbHome.isChecked) num("homekwh", 53.0) else num("fastkwh", 120.0)
                val cost = (needKwh * kwhPrice).roundToInt()
                val minutes = ((needKwh / kw) * 60.0).roundToInt()
                resultView.text =
                    "⚡ Լիցքավորման հաշվարկ ($cur% → $target%)\n" +
                    "Անհրաժեշտ է՝ ${String.format(Locale.US, "%.1f", needKwh)} կՎտժ\n" +
                    "Գինը՝ ${fmt(cost)} դրամ\n" +
                    "Մոտավոր ժամանակ (${kw} կՎտ)՝ ${minutes / 60} ժ ${minutes % 60} ր"
            }
            .setNegativeButton("Փակել", null)
            .show()
    }

    private fun showOfflineCalcDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }
        val kmEd = EditText(this).apply {
            hint = "Հեռավորություն (կմ)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        val minEd = EditText(this).apply {
            hint = "Տևողություն (րոպե)"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val waitEd = EditText(this).apply {
            hint = "Սպասում (րոպե)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("0")
        }
        val outCb = CheckBox(this).apply {
            text = "Քաղաքից դուրս սակագին"
            isChecked = allOutsideCheck.isChecked
        }
        box.addView(kmEd)
        box.addView(minEd)
        box.addView(waitEd)
        box.addView(outCb)

        AlertDialog.Builder(this)
            .setTitle("Անցանց (Offline) հաշվարկ")
            .setView(box)
            .setPositiveButton("Հաշվել") { _, _ ->
                val km = kmEd.text.toString().replace(',', '.').toDoubleOrNull() ?: 0.0
                val min = minEd.text.toString().toDoubleOrNull() ?: 0.0
                val wait = waitEd.text.toString().toIntOrNull() ?: 0
                if (km <= 0.0) {
                    toast("Գրիր կիլոմետրը")
                    return@setPositiveButton
                }
                val cityKm = if (outCb.isChecked) 0.0 else km
                val cityMin = if (outCb.isChecked) 0.0 else min
                val subKm = if (outCb.isChecked) km else 0.0
                val subMin = if (outCb.isChecked) min else 0.0
                val text = computeAndFormat(
                    routeSummary = "Անցանց երթուղի",
                    cityKm = cityKm,
                    cityMin = cityMin,
                    subKm = subKm,
                    subMin = subMin,
                    waitMin = wait,
                    h = hour,
                    mi = minute,
                    saveToHistory = true
                )
                resultView.text = text
                shareBtn.isEnabled = true
            }
            .setNegativeButton("Փակել", null)
            .show()
    }

    private fun openYandexNavigator() {
        if (lastPoints.size < 2) {
            toast("Նախ սեղմիր «Հաշվել գինը և ծախսը»")
            return
        }
        val start = lastPoints.first()
        val end = lastPoints.last()
        val sb = StringBuilder()
        sb.append("yandexnavi://build_route_on_map?")
            .append("lat_from=").append(start.first)
            .append("&lon_from=").append(start.second)
            .append("&lat_to=").append(end.first)
            .append("&lon_to=").append(end.second)

        if (lastPoints.size > 2) {
            for (i in 1 until lastPoints.size - 1) {
                val p = lastPoints[i]
                sb.append("&lat_via_").append(i - 1).append("=").append(p.first)
                    .append("&lon_via_").append(i - 1).append("=").append(p.second)
            }
        }

        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(sb.toString()))
            startActivity(intent)
        } catch (_: Exception) {
            val rtext = lastPoints.joinToString("~") { "${it.first},${it.second}" }
            val webUrl = "https://yandex.com/maps/?rtext=$rtext&rtt=auto"
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)))
            } catch (_: Exception) {
                toast("Yandex Navigator կամ բրաուզեր չգտնվեց")
            }
        }
    }

    private fun shareClientSummary() {
        if (lastClientText.isEmpty()) {
            toast("Նախ հաշվարկ կատարիր")
            return
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, lastClientText)
        }
        startActivity(Intent.createChooser(sendIntent, "Ուղարկել հաճախորդին"))
    }

    private fun addStopRow(prefillAddress: String = "", prefillWait: String? = null) {
        val waitText = prefillWait ?: defaultWaitEdit.text.toString().trim()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.WHITE)
            setPadding(dp(10), dp(8), dp(10), dp(6))
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val label = TextView(this).apply {
            setTypeface(null, Typeface.BOLD)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(Color.parseColor("#374151"))
        }
        val upBtn = Button(this).apply { text = "↑" }
        val downBtn = Button(this).apply { text = "↓" }
        val delBtn = Button(this).apply { text = "✕" }

        header.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(upBtn, LinearLayout.LayoutParams(dp(48), dp(40)))
        header.addView(downBtn, LinearLayout.LayoutParams(dp(48), dp(40)))
        header.addView(delBtn, LinearLayout.LayoutParams(dp(48), dp(40)))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val addr = createAddressInput("Հասցե").apply { setText(prefillAddress) }
        val wait = EditText(this).apply {
            hint = "սպաս. ր"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(waitText)
        }
        val out = CheckBox(this).apply {
            text = "Քաղաքից դուրս (դեպի այս կանգառ)"
            isChecked = allOutsideCheck.isChecked
        }

        val sr = StopRow(box, label, addr, wait, out)

        upBtn.setOnClickListener { moveStop(sr, -1) }
        downBtn.setOnClickListener { moveStop(sr, 1) }
        delBtn.setOnClickListener {
            if (stopRows.size <= 1) {
                toast("Պետք է առնվազն մեկ կանգառ")
            } else {
                stopsContainer.removeView(box)
                stopRows.remove(sr)
                updateStopLabels()
            }
        }

        row.addView(addr, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(wait, LinearLayout.LayoutParams(dp(95), ViewGroup.LayoutParams.WRAP_CONTENT))

        box.addView(header, lp(0))
        box.addView(row, lp(0))
        box.addView(out, lp(0))

        stopRows.add(sr)
        stopsContainer.addView(box, lp(6))
        updateStopLabels()
    }

    private fun moveStop(sr: StopRow, delta: Int) {
        val idx = stopRows.indexOf(sr)
        val target = idx + delta
        if (idx == -1 || target !in stopRows.indices) return
        stopRows.removeAt(idx)
        stopRows.add(target, sr)
        stopsContainer.removeView(sr.view)
        stopsContainer.addView(sr.view, target)
        updateStopLabels()
    }

    private fun updateStopLabels() {
        stopsCountView.text = "Կանգառներ (${stopRows.size} հատ)"
        stopRows.forEachIndexed { index, stopRow ->
            stopRow.label.text = "Կանգառ ${index + 1}"
        }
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
            } catch (_: SecurityException) {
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

    private fun num(key: String, def: Double): Double {
        val liveText = settingEdits[key]?.text?.toString()?.trim()
        val fromLive = liveText?.replace(',', '.')?.toDoubleOrNull()
        if (fromLive != null) return fromLive
        return prefs.getString(key, null)?.replace(',', '.')?.toDoubleOrNull() ?: def
    }

    private fun fmt(n: Int) = String.format(Locale.US, "%,d", n).replace(',', ' ')

    private fun computeAndFormat(
        routeSummary: String,
        cityKm: Double,
        cityMin: Double,
        subKm: Double,
        subMin: Double,
        waitMin: Int,
        h: Int,
        mi: Int,
        saveToHistory: Boolean
    ): String {
        val km = cityKm + subKm
        val minutes = cityMin + subMin
        val socPct = (socEdit.text.toString().trim().toDoubleOrNull() ?: 100.0).coerceIn(0.0, 100.0)

        val minPrice = num("minprice", 300.0)
        val inclKm = num("inclkm", 1.0)
        val inclMin = num("inclmin", 2.5)
        val cityKmPrice = num("citykm", 60.0)
        val cityMinPrice = num("citymin", 15.0)
        val subKmPrice = num("subkm", 130.0)
        val subMinPrice = num("submin", 15.0)
        val waitPerMin = num("waitmin", 25.0)
        val nightMult = num("night", 1.0)
        val rushMult = num("rush", 1.0)

        var mult = 1.0
        var reason = ""
        if (h >= 23 || h < 6) {
            mult = nightMult
            reason = "գիշերային"
        } else if (h in 8..9 || h in 17..18) {
            mult = rushMult
            reason = "խցանումի ժամ"
        }

        val cost = cityKm * cityKmPrice + cityMin * cityMinPrice +
            subKm * subKmPrice + subMin * subMinPrice
        val included = inclKm * cityKmPrice + inclMin * cityMinPrice
        val rawTrip = (minPrice + max(0.0, cost - included)) * mult
        val tripPrice = (rawTrip / 50.0).roundToInt() * 50
        val waitPrice = ((waitPerMin * waitMin) / 50.0).roundToInt() * 50
        val total = tripPrice + waitPrice

        val batKwh = max(1.0, num("batkwh", 52.0))
        val baseCons = num("evcons", 17.0)
        val effCons = if (mountainCheck.isChecked) baseCons * 1.15 else baseCons
        val useHome = rbHome.isChecked
        val kwhPrice = if (useHome) num("homekwh", 53.0) else num("fastkwh", 120.0)
        val chargeLabel = if (useHome) "Տուն AC" else "Արագ DC"
        val commPct = num("commpct", 0.0)

        val availKwh = batKwh * (socPct / 100.0)
        val usedKwh = (km / 100.0) * effCons
        val usedPct = (usedKwh / batKwh) * 100.0
        val afterSocPct = ((availKwh - usedKwh) / batKwh) * 100.0
        val evCost = (usedKwh * kwhPrice).roundToInt()
        val commCost = (total * (commPct / 100.0)).roundToInt()
        val netProfit = total - evCost - commCost

        lastClientText = buildString {
            append("Երթուղի՝ ").append(routeSummary).append("\n")
            append("Հեռավորություն՝ ").append(String.format(Locale.US, "%.1f", km)).append(" կմ (~").append(minutes.roundToInt()).append(" ր)\n")
            if (waitMin > 0) append("Սպասում՝ ").append(waitMin).append(" ր\n")
            append("Ընդհանուր արժեքը՝ ").append(fmt(total)).append(" դրամ")
        }

        if (saveToHistory) {
            val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val monthKey = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
            val dateStr = SimpleDateFormat("dd.MM HH:mm", Locale.US).format(Date())
            val rec = JSONObject().apply {
                put("day", dayKey)
                put("month", monthKey)
                put("total", total)
                put("evCost", evCost)
                put("commCost", commCost)
                put("net", netProfit)
                put("km", km)
                put("text", "$dateStr | ${fmt(total)} դրամ | Մաքուր՝ ${fmt(netProfit)} դրամ\n$routeSummary (${String.format(Locale.US, "%.1f", km)} կմ, ${String.format(Locale.US, "%.1f", usedKwh)} կՎտժ)")
            }
            saveHistoryRecord(rec)
        }

        val sb = StringBuilder()
        sb.append("Ընդամենը՝ ").append(fmt(total)).append(" դրամ\n")
        sb.append("Մաքուր եկամուտ՝ ").append(fmt(netProfit)).append(" դրամ\n\n")
        sb.append("Ճանապարհ՝ ").append(fmt(tripPrice)).append(" դրամ (")
            .append(String.format(Locale.US, "%.1f", km))
            .append(" կմ, ~").append(minutes.roundToInt()).append(" ր)\n")
        if (subKm > 0.0) {
            sb.append("Քաղաքից դուրս՝ ").append(String.format(Locale.US, "%.1f", subKm)).append(" կմ\n")
        }
        if (waitMin > 0) {
            sb.append("Սպասում՝ ").append(waitMin).append(" ր, ").append(fmt(waitPrice)).append(" դրամ\n")
        }
        sb.append("\n⚡ Changan Q05 (").append(String.format(Locale.US, "%.1f", effCons)).append(" կՎտժ/100 կմ, ").append(chargeLabel)
        if (mountainCheck.isChecked) sb.append(", լեռնային +15%")
        sb.append(")\n")
        sb.append("Էներգիա՝ ").append(String.format(Locale.US, "%.1f", usedKwh))
            .append(" կՎտժ (").append(String.format(Locale.US, "%.1f", usedPct)).append("% մարտկոց)\n")
        sb.append("Մարտկոցը հետո՝ ").append(String.format(Locale.US, "%.0f", afterSocPct)).append("%\n")
        if (afterSocPct < 15.0) {
            sb.append("⚠ Լիցքավորման կարիք կա ճանապարհին\n")
        }
        sb.append("Հոսանքի գին՝ ").append(fmt(evCost)).append(" դրամ\n")
        if (commCost > 0) {
            sb.append("Միջնորդավճար՝ ").append(fmt(commCost)).append(" դրամ\n")
        }
        sb.append("\nԺամ՝ ").append(String.format(Locale.US, "%02d:%02d", h, mi))
        if (mult != 1.0) sb.append(" (×").append(mult).append(" ").append(reason).append(")")
        return sb.toString()
    }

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
        shareBtn.isEnabled = false
        navBtn.isEnabled = false
        resultView.text = "Սկսում եմ հաշվարկը…"

        executor.execute {
            try {
                val la = myLat
                val lo = myLon
                val points = mutableListOf<Pair<Double, Double>>()
                val totalToLocate = stops.size + 1

                runOnUiThread { resultView.text = "Գտնում եմ հասցեները՝ 1 / $totalToLocate…" }
                if (from == gpsLabel && la != null && lo != null) {
                    points.add(Pair(la, lo))
                } else {
                    points.add(geocodeCached(from) ?: throw Exception("Չգտա հասցեն՝ $from"))
                }

                for ((index, s) in stops.withIndex()) {
                    runOnUiThread {
                        resultView.text = "Գտնում եմ հասցեները՝ ${index + 2} / $totalToLocate…"
                    }
                    if (s.first == gpsLabel && la != null && lo != null) {
                        points.add(Pair(la, lo))
                    } else {
                        points.add(geocodeCached(s.first) ?: throw Exception("Չգտա հասցեն՝ ${s.first}"))
                    }
                }

                runOnUiThread { resultView.text = "Հաշվում եմ երթուղին…" }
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

                val routeSummary = "$from → " + stops.joinToString(" → ") { it.first }
                val output = computeAndFormat(
                    routeSummary = routeSummary,
                    cityKm = cityKm,
                    cityMin = cityMin,
                    subKm = subKm,
                    subMin = subMin,
                    waitMin = waitMin,
                    h = h,
                    mi = mi,
                    saveToHistory = true
                )

                lastPoints = points

                runOnUiThread {
                    resultView.text = output
                    calcBtn.isEnabled = true
                    shareBtn.isEnabled = true
                    navBtn.isEnabled = lastPoints.size >= 2
                }
            } catch (e: Exception) {
                runOnUiThread {
                    resultView.text = "Սխալ՝ " + (e.message ?: "ինտերնետ չկա")
                    calcBtn.isEnabled = true
                }
            }
        }
    }

    private fun saveHistoryRecord(rec: JSONObject) {
        val raw = prefs.getString("history_v2", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val newArr = JSONArray()
        newArr.put(rec)
        val limit = if (arr.length() < 99) arr.length() else 99
        for (i in 0 until limit) {
            newArr.put(arr.getJSONObject(i))
        }
        prefs.edit().putString("history_v2", newArr.toString()).apply()
    }

    private fun showHistory() {
        val raw = prefs.getString("history_v2", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        if (arr.length() == 0) {
            toast("Պատմությունը դատարկ է")
            return
        }
        val items = Array(arr.length()) { arr.getJSONObject(it).optString("text") }
        AlertDialog.Builder(this)
            .setTitle("Վերջին հաշվարկները")
            .setItems(items, null)
            .setPositiveButton("Փակել", null)
            .setNeutralButton("Մաքրել") { _, _ ->
                prefs.edit().putString("history_v2", "[]").apply()
                toast("Պատմությունը մաքրվեց")
            }
            .show()
    }

    private fun showReportDialog() {
        val raw = prefs.getString("history_v2", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val month = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())

        var dTrips = 0; var dTotal = 0; var dEv = 0; var dNet = 0; var dKm = 0.0
        var mTrips = 0; var mTotal = 0; var mEv = 0; var mNet = 0; var mKm = 0.0

        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val total = o.optInt("total")
            val ev = o.optInt("evCost")
            val net = o.optInt("net")
            val km = o.optDouble("km")
            if (o.optString("day") == today) {
                dTrips++; dTotal += total; dEv += ev; dNet += net; dKm += km
            }
            if (o.optString("month") == month) {
                mTrips++; mTotal += total; mEv += ev; mNet += net; mKm += km
            }
        }

        val msg =
            "Այսօր ($today)\n" +
            "Պատվերներ՝ $dTrips | ${String.format(Locale.US, "%.1f", dKm)} կմ\n" +
            "Մուտք՝ ${fmt(dTotal)} դրամ\n" +
            "Հոսանք՝ ${fmt(dEv)} դրամ\n" +
            "Մաքուր՝ ${fmt(dNet)} դրամ\n\n" +
            "Այս ամիս ($month)\n" +
            "Պատվերներ՝ $mTrips | ${String.format(Locale.US, "%.1f", mKm)} կմ\n" +
            "Մուտք՝ ${fmt(mTotal)} դրամ\n" +
            "Հոսանք՝ ${fmt(mEv)} դրամ\n" +
            "Մաքուր՝ ${fmt(mNet)} դրամ"

        AlertDialog.Builder(this)
            .setTitle("Օրվա և ամսվա հաշվետվություն")
            .setMessage(msg)
            .setPositiveButton("Փակել", null)
            .show()
    }

    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.setRequestProperty("User-Agent", "TaxiDriverArmenia/3.0 (personal app)")
        c.connectTimeout = 10000
        c.readTimeout = 15000
        val code = c.responseCode
        if (code != 200) throw Exception("Սերվերի սխալ $code")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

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

    private fun geocode(q: String): Pair<Double, Double>? {
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1" +
            "&countrycodes=am&accept-language=hy&viewbox=44.35,40.30,44.65,40.05" +
            "&q=" + URLEncoder.encode(q, "UTF-8")
        val arr = JSONArray(httpGet(url))
        if (arr.length() == 0) return null
        val o = arr.getJSONObject(0)
        return Pair(o.getString("lat").toDouble(), o.getString("lon").toDouble())
    }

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

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
        suggestExecutor.shutdown()
    }
}
