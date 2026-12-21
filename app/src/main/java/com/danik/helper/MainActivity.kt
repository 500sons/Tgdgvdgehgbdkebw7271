package com.danik.helper

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.danik.helper.ai.DanikEngine
import com.danik.helper.control.DanikAccessibilityService
import com.danik.helper.control.PhoneActions
import com.danik.helper.overlay.FloatingDanikService
import com.danik.helper.view.DanikView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.appbar.MaterialToolbar
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val app get() = application as DanikApp
    private val prefs get() = app.prefs
    private val engine get() = app.engine
    private val main = Handler(Looper.getMainLooper())

    private lateinit var bottomNav: NavigationBarView
    private lateinit var pageChat: View
    private lateinit var pagePhone: View
    private lateinit var pageTools: View
    private lateinit var pageFiles: View
    private lateinit var pageSettings: View

    private lateinit var heroDanik: DanikView
    private lateinit var statusTitle: TextView
    private lateinit var statusSubtitle: TextView
    private lateinit var chatList: RecyclerView
    private lateinit var editInput: EditText
    private lateinit var chatAdapter: ChatAdapter

    private var currentDir: File = Environment.getExternalStorageDirectory()
    private lateinit var filesAdapter: FileAdapter

    private var syncingUi = false
    private var pendingEnableOverlay = false
    private var lastOverlayRunning = false

    // Tools state
    private var allApps: List<Pair<String, String>> = emptyList()
    private var appsLoaded = false
    private var appsLoading = false
    private lateinit var appsAdapter: AppsAdapter
    private val iconCache = HashMap<String, Drawable?>()

    private val engineListener = object : DanikEngine.Listener {
        override fun onMessagesChanged() {
            chatList.post {
                if (!isFinishing) {
                    chatAdapter.notifyDataSetChanged()
                    if (chatAdapter.itemCount > 0) chatList.scrollToPosition(chatAdapter.itemCount - 1)
                }
            }
        }

        override fun onDanikVisual(mode: DanikView.Mode, title: String, subtitle: String) {
            heroDanik.setMode(mode)
            statusTitle.text = title
            statusSubtitle.text = subtitle
            updateDanceButtons()
        }
    }

    private val overlayBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val running = intent?.getBooleanExtra("running", FloatingDanikService.isRunning) ?: FloatingDanikService.isRunning
            if (lastOverlayRunning && !running) {
                toast("Даник скрылся 🫧 Включить его обратно можно в приложении!")
            }
            lastOverlayRunning = running
            syncUi()
        }
    }

    private val overlayPermLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (pendingEnableOverlay && Settings.canDrawOverlays(this)) {
            pendingEnableOverlay = false
            doStartOverlayService()
        }
        syncUi()
    }

    private val a11ySettingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        syncUi()
    }

    private val simplePermSettingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        syncUi()
        loadFiles()
    }

    private val mediaPermissionsLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        syncUi()
        loadFiles()
    }

    private val notifPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        syncUi()
    }

    private val micPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        syncUi()
        if (granted) {
            toast("Микрофон включён! Теперь жми 🎙 прямо на пузыре Даника поверх любых приложений! 🫧")
        } else {
            toast("Без разрешения на микрофон голосовые команды прямо из пузыря работать не будут 😕")
        }
    }

    private val voiceInputLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val text = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                bottomNav.selectedItemId = R.id.nav_chat
                showTab(0)
                engine.send(text)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bottomNav = findViewById(R.id.bottomNav)
        pageChat = findViewById(R.id.pageChat)
        pagePhone = findViewById(R.id.pagePhone)
        pageTools = findViewById(R.id.pageTools)
        pageFiles = findViewById(R.id.pageFiles)
        pageSettings = findViewById(R.id.pageSettings)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.inflateMenu(R.menu.main_menu)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_tts -> {
                    prefs.ttsEnabled = !prefs.ttsEnabled
                    if (!prefs.ttsEnabled) app.voice.stop()
                    toast(if (prefs.ttsEnabled) "Голос Даника включён! Теперь озвучиваю ответы 🔊" else "Голосовые ответы выключены 🔇")
                    syncUi()
                    true
                }
                R.id.action_overlay -> {
                    setOverlayEnabled(!FloatingDanikService.isRunning)
                    true
                }
                else -> false
            }
        }

        setupChatTab()
        setupPhoneTab()
        setupToolsTab()
        setupFilesTab()
        setupSettingsTab()

        bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_chat -> showTab(0)
                R.id.nav_phone -> showTab(1)
                R.id.nav_tools -> showTab(2)
                R.id.nav_files -> showTab(3)
                R.id.nav_settings -> showTab(4)
            }
            true
        }

        engine.addListener(engineListener)
        lastOverlayRunning = FloatingDanikService.isRunning
        syncUi()
        handleLaunchIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLaunchIntent(intent)
    }

    private fun handleLaunchIntent(intent: Intent?) {
        if (intent == null) return
        when {
            intent.getBooleanExtra("open_files_tab", false) -> {
                intent.removeExtra("open_files_tab")
                bottomNav.selectedItemId = R.id.nav_files
                showTab(3)
            }
            intent.getBooleanExtra("request_mic", false) -> {
                intent.removeExtra("request_mic")
                intent.removeExtra("open_phone_tab")
                bottomNav.selectedItemId = R.id.nav_phone
                showTab(1)
                main.postDelayed({ requestMicPermission() }, 250L)
            }
            intent.getBooleanExtra("open_phone_tab", false) -> {
                intent.removeExtra("open_phone_tab")
                bottomNav.selectedItemId = R.id.nav_phone
                showTab(1)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(DanikPrefs.ACTION_OVERLAY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(overlayBroadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(overlayBroadcastReceiver, filter)
        }
    }

    override fun onStop() {
        super.onStop()
        try { unregisterReceiver(overlayBroadcastReceiver) } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        syncUi()
        if (::pageTools.isInitialized && pageTools.visibility == View.VISIBLE) {
            updateTimerLabel()
            findViewById<TextView>(R.id.txtDeviceInfo).text = PhoneActions.deviceInfo(this)
        }
    }

    override fun onDestroy() {
        try { engine.removeListener(engineListener) } catch (_: Exception) {}
        super.onDestroy()
    }

    @Deprecated("Back press")
    override fun onBackPressed() {
        val id = bottomNav.selectedItemId
        if (id != R.id.nav_chat) {
            bottomNav.selectedItemId = R.id.nav_chat
        } else {
            super.onBackPressed()
        }
    }

    private fun showTab(index: Int) {
        pageChat.visibility = if (index == 0) View.VISIBLE else View.GONE
        pagePhone.visibility = if (index == 1) View.VISIBLE else View.GONE
        pageTools.visibility = if (index == 2) View.VISIBLE else View.GONE
        pageFiles.visibility = if (index == 3) View.VISIBLE else View.GONE
        pageSettings.visibility = if (index == 4) View.VISIBLE else View.GONE
        if (index == 1 || index == 4) syncUi()
        if (index == 2) {
            findViewById<TextView>(R.id.txtDeviceInfo).text = PhoneActions.deviceInfo(this)
            renderNotes()
            updateTimerLabel()
            updateDanceButtons()
            ensureAppsLoaded()
        }
        if (index == 3) loadFiles()
    }

    // ---------------- TAB 1: CHAT & DANIK ----------------

    private fun setupChatTab() {
        heroDanik = findViewById(R.id.danikView)
        statusTitle = findViewById(R.id.statusTitle)
        statusSubtitle = findViewById(R.id.statusSubtitle)
        editInput = findViewById(R.id.editInput)

        heroDanik.setMode(DanikView.Mode.IDLE)
        chatAdapter = ChatAdapter(engine.messages) { text -> engine.speakMessage(text) }
        chatList = findViewById(R.id.chatList)
        chatList.layoutManager = LinearLayoutManager(this).apply { stackFromEnd = true }
        chatList.adapter = chatAdapter

        findViewById<MaterialButton>(R.id.btnHeroDance).setOnClickListener { engine.send("Станцуй!") }
        findViewById<MaterialButton>(R.id.btnHeroGreet).setOnClickListener { engine.send("Марш!") }
        findViewById<MaterialButton>(R.id.btnHeroBubble).setOnClickListener {
            setOverlayEnabled(!FloatingDanikService.isRunning)
        }

        val quickChips = findViewById<ChipGroup>(R.id.quickChips)
        for (i in 0 until quickChips.childCount) {
            val child = quickChips.getChildAt(i)
            if (child is Chip) {
                child.setOnClickListener {
                    val label = child.text.toString()
                    if (label.startsWith("Погода")) engine.send("Погода в ${prefs.weatherCity}")
                    else engine.send(label)
                }
            }
        }

        findViewById<MaterialSwitch>(R.id.switchOverlayChat).setOnCheckedChangeListener { _, checked ->
            if (!syncingUi) setOverlayEnabled(checked)
        }

        findViewById<MaterialButton>(R.id.btnSend).setOnClickListener {
            val t = editInput.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) {
                editInput.setText("")
                engine.send(t)
            }
        }
        editInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                findViewById<MaterialButton>(R.id.btnSend).performClick()
                true
            } else false
        }

        findViewById<MaterialButton>(R.id.btnMic).setOnClickListener { launchVoiceInput() }
    }

    private fun launchVoiceInput() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ru-RU")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Говори Данику… 🎙")
        }
        try {
            voiceInputLauncher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            toast("Голосовой ввод не найден на телефоне 😕 Можно просто напечатать Данику!")
        }
    }

    // ---------------- TAB 2: PHONE & PERMISSIONS ----------------

    private fun setupPhoneTab() {
        findViewById<MaterialButton>(R.id.btnGrantOverlay).setOnClickListener {
            pendingEnableOverlay = true
            requestOverlayPermissionIntent()
        }
        findViewById<MaterialSwitch>(R.id.switchOverlayPhone).setOnCheckedChangeListener { _, checked ->
            if (!syncingUi) setOverlayEnabled(checked)
        }

        findViewById<MaterialButton>(R.id.btnGrantA11y).setOnClickListener {
            toast("В списке найди «Даник — управление телефоном» (Helper Danik) и включи переключатель 🦾")
            try {
                a11ySettingsLauncher.launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            } catch (_: Exception) {}
        }

        findViewById<MaterialButton>(R.id.btnGrantFiles).setOnClickListener { requestAllFilesAccess() }
        findViewById<MaterialButton>(R.id.btnGrantMedia).setOnClickListener { requestMediaPerms() }
        findViewById<MaterialButton>(R.id.btnGrantNotif).setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                try {
                    val i = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    simplePermSettingsLauncher.launch(i)
                } catch (_: Exception) {}
            }
        }
        findViewById<MaterialButton>(R.id.btnGrantMic).setOnClickListener { requestMicPermission() }
        findViewById<MaterialButton>(R.id.btnIgnoreBattery).setOnClickListener {
            try {
                simplePermSettingsLauncher.launch(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                )
            } catch (_: Exception) {
                try {
                    simplePermSettingsLauncher.launch(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (_: Exception) {}
            }
        }

        findViewById<MaterialButton>(R.id.btnActHome).setOnClickListener { toast(PhoneActions.pressHome(this)) }
        findViewById<MaterialButton>(R.id.btnActBack).setOnClickListener { toast(PhoneActions.pressBack(this)) }
        findViewById<MaterialButton>(R.id.btnActRecents).setOnClickListener { toast(PhoneActions.pressRecents(this)) }
        findViewById<MaterialButton>(R.id.btnActVolUp).setOnClickListener {
            PhoneActions.volume(this, android.media.AudioManager.ADJUST_RAISE)
        }
        findViewById<MaterialButton>(R.id.btnActVolDown).setOnClickListener {
            PhoneActions.volume(this, android.media.AudioManager.ADJUST_LOWER)
        }
        findViewById<MaterialButton>(R.id.btnActTorch).setOnClickListener { toast(PhoneActions.torch(this, null)) }
        findViewById<MaterialButton>(R.id.btnActNotif).setOnClickListener { toast(PhoneActions.openNotifications(this)) }
        findViewById<MaterialButton>(R.id.btnActLock).setOnClickListener { toast(PhoneActions.lockScreen(this)) }

        findViewById<MaterialButton>(R.id.btnActShot).setOnClickListener {
            val svc = DanikAccessibilityService.instance
            if (svc == null) {
                toast(PhoneActions.noA11yHint())
            } else {
                toast("Перехожу на рабочий стол — снимаю скриншот через 2 секунды… 📸")
                svc.goHome()
                main.postDelayed({
                    svc.captureScreenToGallery { _, msg -> PhoneActions.toast(this, msg) }
                }, 2000L)
            }
        }

        findViewById<MaterialButton>(R.id.btnReadScreen).setOnClickListener {
            if (DanikAccessibilityService.instance == null) {
                toast(PhoneActions.noA11yHint())
                return@setOnClickListener
            }
            toast("Даник читает рабочий стол и ответит голосом! 👀🔊")
            engine.askAboutCurrentScreen(forceSpeak = true)
        }

        findViewById<MaterialButton>(R.id.btnOpenWifi).setOnClickListener {
            PhoneActions.openSettingsAction(this, Settings.ACTION_WIFI_SETTINGS, "Wi-Fi")
        }
        findViewById<MaterialButton>(R.id.btnOpenBluetooth).setOnClickListener {
            PhoneActions.openSettingsAction(this, Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth")
        }
        findViewById<MaterialButton>(R.id.btnOpenBrightness).setOnClickListener {
            PhoneActions.openSettingsAction(this, Settings.ACTION_DISPLAY_SETTINGS, "Экран")
        }

        val editClick = findViewById<EditText>(R.id.editClickText)
        findViewById<MaterialButton>(R.id.btnClickText).setOnClickListener {
            val t = editClick.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) {
                toast("Перехожу на 2 секунды в последнее окно и ищу «$t»…")
                DanikAccessibilityService.instance?.recents()
                main.postDelayed({ toast(PhoneActions.clickOnScreen(this, t)) }, 1100L)
            }
        }

        val editType = findViewById<EditText>(R.id.editTypeText)
        findViewById<MaterialButton>(R.id.btnTypeText).setOnClickListener {
            val t = editType.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) toast(PhoneActions.typeOnScreen(this, t))
        }
    }

    private fun requestMicPermission() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            toast("Микрофон уже разрешён! Жми 🎙 на пузыре или в окошке Даника 🎙")
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        syncUi()
    }

    private fun requestOverlayPermissionIntent() {
        try {
            overlayPermLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            try {
                overlayPermLauncher.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
            } catch (_: Exception) {
                toast("На телефоне открой настройки → Приложения → Helper Danik → Поверх других окон")
            }
        }
    }

    private fun requestAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                simplePermSettingsLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
                )
                return
            } catch (_: Exception) {}
            try {
                simplePermSettingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                return
            } catch (_: Exception) {}
        }
        requestMediaPerms()
    }

    private fun requestMediaPerms() {
        val perms = when {
            Build.VERSION.SDK_INT >= 33 -> arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
            Build.VERSION.SDK_INT >= 29 -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        mediaPermissionsLauncher.launch(perms)
    }

    private fun setOverlayEnabled(enable: Boolean) {
        if (enable) {
            if (!Settings.canDrawOverlays(this)) {
                pendingEnableOverlay = true
                MaterialAlertDialogBuilder(this)
                    .setTitle("Разрешение «Поверх приложений» 🫧")
                    .setMessage("Чтобы Даник летал поверх других приложений, Android просит дать ему доступ на следующем экране.\n\nНайди «Helper Danik» (или «Даник») в списке и включи переключатель. Крестик ✕ на пузыре полностью скроет его, а включить обратно сможешь здесь!")
                    .setPositiveButton("Открыть настройки") { _, _ -> requestOverlayPermissionIntent() }
                    .setNegativeButton("Пока не надо") { _, _ ->
                        pendingEnableOverlay = false
                        syncUi()
                    }
                    .show()
                syncUi()
                return
            }
            doStartOverlayService()
        } else {
            prefs.overlayEnabled = false
            try { stopService(Intent(this, FloatingDanikService::class.java)) } catch (_: Exception) {}
            syncUi()
        }
    }

    private fun doStartOverlayService() {
        prefs.overlayEnabled = true
        val serviceIntent = Intent(this, FloatingDanikService::class.java)
        try {
            ContextCompat.startForegroundService(this, serviceIntent)
            toast("Плавающий Даник включён! Жми 🎙 на пузыре и говори команду голосом 🫧")
        } catch (e: Exception) {
            try { startService(serviceIntent) } catch (_: Exception) {}
        }
        main.postDelayed({ syncUi() }, 350)
    }

    // ---------------- TAB: TOOLS & NEW FEATURES ----------------

    private fun setupToolsTab() {
        findViewById<MaterialButton>(R.id.btnEndlessDance).setOnClickListener {
            engine.toggleEndlessDance()
            updateDanceButtons()
        }

        findViewById<ChipGroup>(R.id.danceTempoGroup).setOnCheckedChangeListener { _, checkedId ->
            if (syncingUi) return@setOnCheckedChangeListener
            prefs.danceTempo = when (checkedId) {
                R.id.chipTempoSlow -> 0
                R.id.chipTempoFast -> 2
                else -> 1
            }
            app.applyDanceTempo()
            val label = when (prefs.danceTempo) {
                0 -> "Медленный темп 🐢"
                2 -> "Быстрый темп ⚡"
                else -> "Нормальный темп 🎶"
            }
            txtRandomText("$label! Попроси Даника станцевать, чтобы оценить 💃")
        }

        findViewById<MaterialButton>(R.id.btnCoin).setOnClickListener {
            val r = listOf("Орёл! 🦅", "Решка! 🪙").random()
            txtRandomText(r)
        }
        findViewById<MaterialButton>(R.id.btnDice).setOnClickListener {
            val n = (1..6).random()
            txtRandomText("Выпало: ${"⚀⚁⚂⚃⚄⚅"[n - 1]}  $n")
        }
        findViewById<MaterialButton>(R.id.btnTellJoke).setOnClickListener {
            txtRandomText("😄 " + LocalBrain.jokes.random())
        }
        findViewById<MaterialButton>(R.id.btnPickRandom).setOnClickListener {
            val raw = findViewById<EditText>(R.id.editRandomItems).text?.toString().orEmpty()
            val parts = raw.split(',', ';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isEmpty()) {
                txtRandomText("Впиши хотя бы 2 варианта через запятую — например: пицца, суши, борщ 🍕")
            } else {
                val chosen = parts.random()
                txtRandomText("🎯 Даник выбирает: $chosen!\nПроверка жребия прошла 😎")
                if (engine.computeMode() != DanikView.Mode.DANCE) engine.announceResult("Я выбираю: $chosen! Договорились! 🎯", danceMs = 4500L)
            }
        }

        val editMinutes = findViewById<EditText>(R.id.editTimerMinutes)
        fun startTimerSec(sec: Long, label: String) {
            TimerManager.start(this, sec, label) { main.post { updateTimerLabel() } }
            updateTimerLabel()
            toast("Таймер запущен! Даник позовёт уведомлением и вибрацией ⏱")
        }
        findViewById<MaterialButton>(R.id.btnStartMinutesTimer).setOnClickListener {
            val mins = editMinutes.text?.toString()?.trim()?.toLongOrNull() ?: 5L
            val safe = mins.coerceIn(1L, 720L)
            startTimerSec(safe * 60L, "Таймер на $safe мин")
        }
        findViewById<MaterialButton>(R.id.btnTimer1m).setOnClickListener { startTimerSec(60L, "Таймер на 1 мин") }
        findViewById<MaterialButton>(R.id.btnTimer5m).setOnClickListener { startTimerSec(300L, "Таймер на 5 мин") }
        findViewById<MaterialButton>(R.id.btnTimer15m).setOnClickListener { startTimerSec(900L, "Таймер на 15 мин") }
        findViewById<MaterialButton>(R.id.btnStopTimer).setOnClickListener {
            TimerManager.cancel()
            updateTimerLabel()
            toast("Таймер остановлен 🔕")
        }
        updateTimerLabel()

        findViewById<MaterialButton>(R.id.btnAddNote).setOnClickListener {
            val edit = findViewById<EditText>(R.id.editNewNote)
            val t = edit.text?.toString()?.trim().orEmpty()
            if (t.isNotEmpty()) {
                val list = prefs.getNotes()
                list.add(t)
                prefs.setNotes(list)
                edit.setText("")
                renderNotes()
                toast("Заметка сохранена! 📝")
            }
        }
        renderNotes()

        val rvApps = findViewById<RecyclerView>(R.id.appsRecycler)
        appsAdapter = AppsAdapter { pkg, label ->
            val ok = PhoneActions.launchPackage(this, pkg)
            if (ok) {
                toast("Открываю «$label»! 📱")
                if (prefs.overlayEnabled && !FloatingDanikService.isRunning && Settings.canDrawOverlays(this)) {
                    main.postDelayed({ doStartOverlayService() }, 1500L)
                }
            } else {
                toast("Не получилось открыть «$label» 😕")
            }
        }
        rvApps.layoutManager = LinearLayoutManager(this)
        rvApps.adapter = appsAdapter

        findViewById<EditText>(R.id.editAppSearch).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterApps(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        findViewById<TextView>(R.id.txtDeviceInfo).text = PhoneActions.deviceInfo(this)

        findViewById<MaterialButton>(R.id.btnWeatherBtn).setOnClickListener {
            bottomNav.selectedItemId = R.id.nav_chat
            showTab(0)
            engine.send("Погода в ${prefs.weatherCity}")
        }
        findViewById<MaterialButton>(R.id.btnCalendarBtn).setOnClickListener {
            val (_, msg) = PhoneActions.addCalendarEvent(this)
            toast(msg)
        }
        findViewById<MaterialButton>(R.id.btnFindPhoneSignal).setOnClickListener {
            SoundHelper.signalFindPhone(this)
        }

        val editTr = findViewById<EditText>(R.id.editTranslateText)
        findViewById<MaterialButton>(R.id.btnTrEn).setOnClickListener {
            val t = editTr.text?.toString()?.trim().orEmpty()
            if (t.isBlank()) {
                toast("Впиши сначала текст для перевода ✍️")
            } else {
                bottomNav.selectedItemId = R.id.nav_chat
                showTab(0)
                engine.askTranslation(t, toEnglish = true)
            }
        }
        findViewById<MaterialButton>(R.id.btnTrRu).setOnClickListener {
            val t = editTr.text?.toString()?.trim().orEmpty()
            if (t.isBlank()) {
                toast("Впиши сначала текст для перевода ✍️")
            } else {
                bottomNav.selectedItemId = R.id.nav_chat
                showTab(0)
                engine.askTranslation(t, toEnglish = false)
            }
        }

        syncDanceTempoChips()
        updateDanceButtons()
    }

    private fun txtRandomText(text: String) {
        val tv = findViewById<TextView>(R.id.txtRandomResult) ?: return
        tv.text = text
        tv.animate().cancel()
        tv.scaleX = 0.94f
        tv.scaleY = 0.94f
        tv.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
    }

    private fun syncDanceTempoChips() {
        syncingUi = true
        try {
            findViewById<Chip>(R.id.chipTempoSlow).isChecked = prefs.danceTempo == 0
            findViewById<Chip>(R.id.chipTempoNormal).isChecked = prefs.danceTempo == 1
            findViewById<Chip>(R.id.chipTempoFast).isChecked = prefs.danceTempo == 2
        } finally {
            syncingUi = false
        }
    }

    private fun updateDanceButtons() {
        if (!::pageTools.isInitialized) return
        val btn = findViewById<MaterialButton>(R.id.btnEndlessDance) ?: return
        btn.text = if (engine.isEndlessDance()) "⏹ Остановить бесконечный танец" else "💃 Танцевать без остановки"
    }

    private fun updateTimerLabel() {
        if (!::pageTools.isInitialized) return
        val tv = findViewById<TextView>(R.id.txtTimerState) ?: return
        if (TimerManager.isRunning) {
            val s = TimerManager.remainingSeconds.coerceAtLeast(0L)
            val mm = s / 60
            val ss = s % 60
            tv.text = "⏱ Идёт отсчёт: %02d:%02d — жди звук Даника!".format(mm, ss)
        } else {
            tv.text = "Таймер сейчас не идёт 😎 Выбери время ниже!"
        }
    }

    private fun renderNotes() {
        if (!::pageTools.isInitialized) return
        val container = findViewById<LinearLayout>(R.id.notesContainer) ?: return
        container.removeAllViews()
        val notes = prefs.getNotes()
        if (notes.isEmpty()) {
            val empty = TextView(this).apply {
                text = "Пока заметок нет. Напиши выше или скажи Данику в чате: «Запомни купить молоко»! 📝"
                setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.m3_on_surface_variant))
                textSize = 13f
                setPadding(dp(4), dp(8), dp(4), dp(4))
            }
            container.addView(empty)
            return
        }
        for (idx in notes.indices.reversed()) {
            val noteText = notes[idx]
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, dp(3))
            }
            val label = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = "• $noteText"
                textSize = 14.5f
                setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.m3_on_surface))
            }
            val del = MaterialButton(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(36)).apply { leftMargin = dp(6) }
                insetTop = 0
                insetBottom = 0
                minimumWidth = 0
                minimumHeight = 0
                text = "✕"
                textSize = 14f
            }
            del.setOnClickListener {
                val cur = prefs.getNotes().toMutableList()
                if (idx < cur.size && cur[idx] == noteText) {
                    cur.removeAt(idx)
                    prefs.setNotes(cur)
                    renderNotes()
                } else {
                    prefs.setNotes(cur.filter { it != noteText })
                    renderNotes()
                }
            }
            row.addView(label)
            row.addView(del)
            container.addView(row)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun ensureAppsLoaded() {
        if (appsLoaded || appsLoading) {
            filterApps(findViewById<EditText>(R.id.editAppSearch).text?.toString().orEmpty())
            return
        }
        appsLoading = true
        Thread {
            val list = ArrayList<Pair<String, String>>()
            try {
                val pm = packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolved = pm.queryIntentActivities(intent, 0)
                val seen = HashSet<String>()
                for (ri in resolved) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (seen.contains(pkg)) continue
                    seen.add(pkg)
                    val label = try { ri.loadLabel(pm).toString() } catch (_: Exception) { pkg }
                    list.add(Pair(label, pkg))
                }
                list.sortBy { it.first.lowercase(Locale.getDefault()) }
            } catch (_: Exception) {}
            main.post {
                appsLoading = false
                appsLoaded = true
                allApps = list
                filterApps(findViewById<EditText>(R.id.editAppSearch).text?.toString().orEmpty())
            }
        }.start()
    }

    private fun filterApps(query: String) {
        val q = query.trim().lowercase(Locale.getDefault())
        val filtered = if (q.isEmpty()) allApps else allApps.filter { it.first.lowercase(Locale.getDefault()).contains(q) }
        appsAdapter.setItems(filtered)
    }

    // ---------------- TAB: FILES ----------------

    private fun setupFilesTab() {
        filesAdapter = FileAdapter()
        val rv = findViewById<RecyclerView>(R.id.filesRecycler)
        rv.layoutManager = LinearLayoutManager(this)
        rv.adapter = filesAdapter

        val root = Environment.getExternalStorageDirectory()
        fun goDir(path: File) {
            currentDir = path
            loadFiles()
        }
        findViewById<Chip>(R.id.chipFilesRoot).setOnClickListener { goDir(root) }
        findViewById<Chip>(R.id.chipFilesDownload).setOnClickListener { goDir(File(root, "Download")) }
        findViewById<Chip>(R.id.chipFilesDCIM).setOnClickListener { goDir(File(root, "DCIM")) }
        findViewById<Chip>(R.id.chipFilesDocs).setOnClickListener { goDir(File(root, "Documents")) }
        findViewById<Chip>(R.id.chipFilesPictures).setOnClickListener { goDir(File(root, "Pictures")) }
        findViewById<Chip>(R.id.chipFilesMusic).setOnClickListener { goDir(File(root, "Music")) }
        findViewById<Chip>(R.id.chipFilesMovies).setOnClickListener { goDir(File(root, "Movies")) }

        findViewById<MaterialButton>(R.id.btnUpDir).setOnClickListener {
            val parent = currentDir.parentFile
            val rootPath = root.absolutePath
            if (parent != null && (currentDir.absolutePath == rootPath || currentDir.absolutePath.startsWith(rootPath))) {
                currentDir = parent
                loadFiles()
            } else {
                currentDir = root
                loadFiles()
            }
        }
        findViewById<MaterialButton>(R.id.btnRefreshFiles).setOnClickListener { loadFiles() }
        findViewById<MaterialButton>(R.id.btnGrantAllFiles).setOnClickListener { requestAllFilesAccess() }
        loadFiles()
    }

    private fun loadFiles() {
        findViewById<TextView>(R.id.txtCurrentPath).text = currentDir.absolutePath
        val hintView = findViewById<TextView>(R.id.txtFilesHint)
        val list = mutableListOf<File>()
        try {
            val arr = currentDir.listFiles()
            if (arr != null) {
                list.addAll(arr.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase(Locale.getDefault()) }))
                hintView.text = "Объектов: ${list.size} • Нажми на папку, чтобы открыть. Удерживай файл, чтобы поделиться или удалить."
            } else {
                hintView.text = "Папка пустая или нужен «Доступ ко всем файлам». Нажми кнопку «Доступ ко всем файлам» ниже! 📂"
            }
        } catch (e: Exception) {
            hintView.text = "Не удалось прочитать папку. Дай разрешение «Все файлы» через кнопку ниже! 📂"
        }
        filesAdapter.setData(list)
    }

    private fun openFileWithSystem(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val ext = file.extension.lowercase(Locale.getDefault())
            var mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                startActivity(intent)
            } catch (_: ActivityNotFoundException) {
                mime = "*/*"
                startActivity(Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, mime)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                })
            }
        } catch (e: Exception) {
            toast("Не смог открыть файл: ${e.localizedMessage}")
        }
    }

    private fun shareFile(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase(Locale.getDefault())) ?: "*/*"
            val i = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "Поделиться файлом"))
        } catch (e: Exception) {
            toast("Не получилось поделиться файлом 😕")
        }
    }

    private fun deleteFile(file: File) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Удалить «${file.name}»?")
            .setMessage("Файл будет удалён с телефона. Ты уверен?")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Удалить") { _, _ ->
                try {
                    val ok = if (file.isDirectory) file.deleteRecursively() else file.delete()
                    toast(if (ok) "Удалено 🗑" else "Не удалось удалить (нужен доступ ко всем файлам)")
                } catch (e: Exception) {
                    toast("Не удалось удалить файл")
                }
                loadFiles()
            }
            .show()
    }

    // ---------------- TAB: SETTINGS (NO API KEY SHOWN HERE!) ----------------

    private fun setupSettingsTab() {
        findViewById<MaterialSwitch>(R.id.switchOverlaySettings).setOnCheckedChangeListener { _, checked ->
            if (!syncingUi) setOverlayEnabled(checked)
        }
        findViewById<MaterialButton>(R.id.btnShowBubbleNow).setOnClickListener { setOverlayEnabled(true) }

        val sizeGroup = findViewById<ChipGroup>(R.id.sizeChipGroup)
        sizeGroup.setOnCheckedChangeListener { _, checkedId ->
            if (syncingUi) return@setOnCheckedChangeListener
            val s = when (checkedId) {
                R.id.chipSizeSmall -> 0
                R.id.chipSizeLarge -> 2
                else -> 1
            }
            prefs.bubbleSize = s
            if (FloatingDanikService.isRunning) {
                stopService(Intent(this, FloatingDanikService::class.java))
                main.postDelayed({ doStartOverlayService() }, 200L)
            }
        }

        findViewById<MaterialSwitch>(R.id.switchTts).setOnCheckedChangeListener { _, checked ->
            if (!syncingUi) {
                prefs.ttsEnabled = checked
                if (!checked) app.voice.stop()
                syncUi()
            }
        }
        findViewById<MaterialSwitch>(R.id.switchBoot).setOnCheckedChangeListener { _, checked ->
            if (!syncingUi) prefs.bootAutoStart = checked
        }

        findViewById<MaterialButton>(R.id.btnSaveWeatherCity).setOnClickListener {
            val city = findViewById<EditText>(R.id.editWeatherCity).text?.toString()?.trim().orEmpty()
            if (city.isNotBlank()) {
                prefs.weatherCity = city
                toast("Город для погоды сохранён: $city 🌤 Теперь просто говори «Погода» или «Погода» Данику!")
            } else {
                toast("Напиши название города, например Москва, Мехико или Сочи")
            }
        }

        findViewById<MaterialButton>(R.id.btnClearChat).setOnClickListener {
            engine.clearChat()
            toast("Чат очищен 🧹")
        }
        findViewById<MaterialButton>(R.id.btnClearNotes).setOnClickListener {
            prefs.setNotes(emptyList())
            renderNotes()
            toast("Все заметки Даника очищены 🗑")
        }
        findViewById<MaterialButton>(R.id.btnOpenActions).setOnClickListener {
            PhoneActions.openUrl(this, DanikPrefs.GITHUB_ACTIONS_URL)
        }
    }

    // ---------------- SYNC UI ----------------

    private fun syncUi() {
        if (isFinishing) return
        syncingUi = true
        try {
            val running = FloatingDanikService.isRunning
            findViewById<MaterialSwitch>(R.id.switchOverlayChat).isChecked = running
            findViewById<MaterialSwitch>(R.id.switchOverlayPhone).isChecked = running
            findViewById<MaterialSwitch>(R.id.switchOverlaySettings).isChecked = running

            findViewById<MaterialButton>(R.id.btnHeroBubble).text = if (running) "🫧 Скрыть" else "🫧 Пузырь"

            findViewById<MaterialSwitch>(R.id.switchTts).isChecked = prefs.ttsEnabled
            findViewById<MaterialSwitch>(R.id.switchBoot).isChecked = prefs.bootAutoStart

            findViewById<Chip>(R.id.chipSizeSmall).isChecked = prefs.bubbleSize == 0
            findViewById<Chip>(R.id.chipSizeMedium).isChecked = prefs.bubbleSize == 1
            findViewById<Chip>(R.id.chipSizeLarge).isChecked = prefs.bubbleSize == 2
            findViewById<Chip>(R.id.chipTempoSlow).isChecked = prefs.danceTempo == 0
            findViewById<Chip>(R.id.chipTempoNormal).isChecked = prefs.danceTempo == 1
            findViewById<Chip>(R.id.chipTempoFast).isChecked = prefs.danceTempo == 2

            val weatherCityEdit = findViewById<EditText>(R.id.editWeatherCity)
            if (!weatherCityEdit.hasFocus()) weatherCityEdit.setText(prefs.weatherCity)

            val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
            toolbar.menu.findItem(R.id.action_tts)?.apply {
                setIcon(if (prefs.ttsEnabled) R.drawable.ic_volume else R.drawable.ic_volume_off)
                title = if (prefs.ttsEnabled) "Голос вкл" else "Голос выкл"
            }

            findViewById<TextView>(R.id.txtPermOverlay).text = if (Settings.canDrawOverlays(this)) {
                "Статус: разрешено ✅ Пузырь ${if (running) "сейчас на экране 🫧 (жми 🎙 для голосовых команд!)" else "сейчас скрыт (включи переключатель ниже)"}."
            } else {
                "Статус: пока запрещено ⚠️ Нажми кнопку ниже, чтобы разрешить Данику показываться поверх других приложений."
            }

            val a11y = DanikAccessibilityService.isEnabled(this)
            findViewById<TextView>(R.id.txtPermA11y).text = if (a11y) {
                "Статус: включено ✅ Даник может нажимать кнопки на экране, возвращать «Домой» и «Назад», делать скриншоты и читать текст!"
            } else {
                "Статус: выключено. Нажми кнопку ниже → в открывшемся списке найди «Даник — управление телефоном» (Helper Danik) → включи переключатель. Root не нужен!"
            }

            val filesOk = PhoneActions.allFilesAllowed()
            findViewById<TextView>(R.id.txtPermFiles).text = if (filesOk) {
                "Статус: доступ к файлам разрешён ✅ Даник видит папки и файлы во вкладке «Файлы»."
            } else {
                "Статус: полный доступ к папкам пока не дан ⚠️ Нажми «Дать доступ ко всем файлам» ниже."
            }

            val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            findViewById<TextView>(R.id.txtPermMic).text = if (micOk) {
                "Статус: микрофон разрешён ✅ Жми 🎙 на пузыре Даника поверх любых приложений и говори «Станцуй!», «Погода», «Открой YouTube»!"
            } else {
                "Статус: микрофон пока закрыт. Нажми кнопку выше — и Даник сможет слушать голосовые команды прямо поверх приложений! 🎙"
            }
            updateDanceButtons()
        } finally {
            syncingUi = false
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
    }

    // ---------------- ADAPTERS ----------------

    private inner class ChatAdapter(
        private val items: List<ChatMessage>,
        private val onSpeak: (String) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        override fun getItemViewType(position: Int): Int = if (items[position].isUser) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val layout = if (viewType == 1) R.layout.item_chat_user else R.layout.item_chat_danik
            val view = LayoutInflater.from(parent.context).inflate(layout, parent, false)
            return object : RecyclerView.ViewHolder(view) {}
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = items[position]
            holder.itemView.findViewById<TextView>(R.id.txtMessage).text = item.text
            if (!item.isUser) {
                val speak = holder.itemView.findViewById<TextView>(R.id.btnSpeak)
                speak.setOnClickListener { onSpeak(item.text) }
            }
        }
    }

    private inner class AppsAdapter(
        private val onOpen: (pkg: String, label: String) -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val items = ArrayList<Pair<String, String>>()

        fun setItems(list: List<Pair<String, String>>) {
            items.clear()
            items.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app, parent, false)
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val (label, pkg) = items[position]
            holder.itemView.findViewById<TextView>(R.id.txtAppName).text = label
            val iv = holder.itemView.findViewById<ImageView>(R.id.imgAppIcon)
            iv.tag = pkg
            val cached = iconCache[pkg]
            if (cached != null) {
                iv.setImageDrawable(cached)
            } else {
                iv.setImageResource(R.mipmap.ic_launcher)
                Thread {
                    val d: Drawable? = try { packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }
                    main.post {
                        if (d != null) {
                            if (iconCache.size < 500) iconCache[pkg] = d
                            if (iv.tag == pkg) iv.setImageDrawable(d)
                        }
                    }
                }.start()
            }
            holder.itemView.setOnClickListener { onOpen(pkg, label) }
        }
    }

    private inner class FileAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private val data = ArrayList<File>()
        private val dateFormat = SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault())

        fun setData(list: List<File>) {
            data.clear()
            data.addAll(list)
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_file, parent, false)
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun getItemCount(): Int = data.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val f = data[position]
            holder.itemView.findViewById<TextView>(R.id.txtFileName).text = f.name
            val icon = if (f.isDirectory) "📁" else PhoneActions.fileEmoji(f.name)
            holder.itemView.findViewById<TextView>(R.id.txtFileIcon).text = icon
            val meta = holder.itemView.findViewById<TextView>(R.id.txtFileMeta)
            if (f.isDirectory) {
                val cnt = try { f.listFiles()?.size ?: 0 } catch (_: Exception) { 0 }
                meta.text = "Папка • $cnt объектов • ${dateFormat.format(Date(f.lastModified()))}"
            } else {
                meta.text = "${PhoneActions.formatSize(f.length())} • ${dateFormat.format(Date(f.lastModified()))}"
            }

            holder.itemView.setOnClickListener {
                if (f.isDirectory) {
                    currentDir = f
                    loadFiles()
                } else {
                    openFileWithSystem(f)
                }
            }
            holder.itemView.setOnLongClickListener {
                if (f.isDirectory) {
                    deleteFile(f)
                } else {
                    MaterialAlertDialogBuilder(this@MainActivity)
                        .setTitle(f.name)
                        .setItems(arrayOf("📤 Поделиться", "🗑 Удалить")) { _, which ->
                            if (which == 0) shareFile(f) else deleteFile(f)
                        }
                        .show()
                }
                true
            }
        }
    }
}
