package io.github.artbruno35.pokeidledeck

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Message
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.Space
import android.widget.TextView
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup

@SuppressLint("RequiresFeature")
class MainActivity : AppCompatActivity() {

    private lateinit var store: AccountStore
    private lateinit var accounts: MutableList<Account>
    private val webViews = LinkedHashMap<String, WebView>()
    private val frames = HashMap<String, FrameLayout>()
    private var currentId: String? = null

    /** Janelas abertas pelo site (ex.: login com Google), por conta. */
    private val popups = HashMap<String, MutableList<WebView>>()
    private var popupOverlay: FrameLayout? = null

    private lateinit var chips: ChipGroup
    private lateinit var deck: LinearLayout
    private lateinit var parking: FrameLayout
    private lateinit var empty: TextView

    /** Perfis isolados (cookies/localStorage separados por conta) — WebView 110+. */
    private val multiProfile by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
    private val docStartScript by lazy { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        setSupportActionBar(findViewById<MaterialToolbar>(R.id.toolbar))

        chips = findViewById(R.id.chips)
        deck = findViewById(R.id.deck)
        parking = findViewById(R.id.parking)
        empty = findViewById(R.id.empty)

        store = AccountStore(this)
        accounts = store.loadAccounts()
        if (accounts.isEmpty()) {
            accounts.add(Account.create("Conta 1"))
            store.saveAccounts(accounts)
        }
        currentId = store.currentId?.takeIf { id -> accounts.any { it.id == id } } ?: accounts.first().id

        accounts.filter { it.enabled }.forEach { ensureWebView(it) }
        refreshChips()
        layoutDeck()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (closeTopPopupOrGoBack()) return
                val wv = currentId?.let { webViews[it] }
                // Voltar não fecha o deck: só minimiza, para as contas seguirem rodando.
                if (wv != null && wv.canGoBack()) wv.goBack() else moveTaskToBack(true)
            }
        })

        if (!multiProfile && store.firstTime("sem_perfis")) {
            AlertDialog.Builder(this)
                .setTitle("Contas não isoladas")
                .setMessage(R.string.aviso_sem_perfis)
                .setPositiveButton("OK", null)
                .show()
        }
        if (store.keepAlive) startKeepAlive()
    }

    override fun onPause() {
        super.onPause()
        flushCookies()
    }

    override fun onDestroy() {
        if (isFinishing) {
            stopService(Intent(this, KeepAliveService::class.java))
            webViews.keys.toList().forEach { destroyWebView(it) }
        }
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        layoutDeck()
    }

    // ---------------------------------------------------------------- WebViews

    private fun profileName(acc: Account) = "conta_${acc.id}"

    /** Cria um WebView já no perfil isolado da conta, com as configurações comuns. */
    @SuppressLint("SetJavaScriptEnabled")
    private fun newWebView(acc: Account): WebView {
        val wv = WebView(this)
        // Tem que ser a primeira coisa feita com o WebView.
        if (multiProfile) WebViewCompat.setProfile(wv, profileName(acc))

        with(wv.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            // O login com Google costuma abrir uma janela (window.open); sem isso ela nunca aparece.
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = true
            // Sem o marcador "wv", o login com Google/Discord não recusa o WebView.
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace(Regex("Version/\\d+(\\.\\d+)* "), "")
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        wv.webChromeClient = chromeClient(acc)
        return wv
    }

    private fun chromeClient(acc: Account) = object : WebChromeClient() {
        override fun onCreateWindow(
            view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message
        ): Boolean {
            val popup = newWebView(acc)
            popup.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest): Boolean {
                    val uri = request.url
                    if (uri.scheme == "http" || uri.scheme == "https") return false
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                    return true
                }
            }
            showPopup(acc.id, popup)
            (resultMsg.obj as WebView.WebViewTransport).webView = popup
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) = closePopup(acc.id, window)
    }

    private fun ensureWebView(acc: Account): WebView {
        webViews[acc.id]?.let { return it }
        val wv = newWebView(acc)
        if (docStartScript) WebViewCompat.addDocumentStartJavaScript(wv, Tweaks.DOC_START, setOf("*"))

        val id = acc.id
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                if (uri.scheme == "http" || uri.scheme == "https") return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) = applyTweaks(id)
        }
        wv.setBackgroundColor(Color.BLACK)
        wv.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN && currentId != id) focusAccount(id)
            false
        }
        wv.loadUrl(GAME_URL)
        webViews[id] = wv
        return wv
    }

    // ---------------------------------------------------------------- Janelas (pop-ups)

    /** Mostra a janela por cima do deck, em tela cheia, com um botão para fechar. */
    private fun showPopup(id: String, popup: WebView) {
        popups.getOrPut(id) { mutableListOf() }.add(popup)
        val overlay = popupOverlay ?: run {
            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.WHITE)
                isClickable = true
            }
            val bar = TextView(this).apply {
                text = "✕  Fechar janela"
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#202020"))
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), 0, dp(16), 0)
                setOnClickListener { topPopup()?.let { (pid, w) -> closePopup(pid, w) } }
            }
            root.addView(bar, LinearLayout.LayoutParams(MATCH, dp(44)))
            val holder = FrameLayout(this)
            root.addView(holder, LinearLayout.LayoutParams(MATCH, 0, 1f))
            findViewById<ViewGroup>(android.R.id.content).addView(root, FrameLayout.LayoutParams(MATCH, MATCH))
            holder.also { popupOverlay = it }
        }
        overlay.addView(popup, FrameLayout.LayoutParams(MATCH, MATCH))
        popup.requestFocus()
    }

    private fun topPopup(): Pair<String, WebView>? {
        val child = popupOverlay?.takeIf { it.childCount > 0 }?.getChildAt(popupOverlay!!.childCount - 1)
            as? WebView ?: return null
        val id = popups.entries.firstOrNull { child in it.value }?.key ?: return null
        return id to child
    }

    private fun closePopup(id: String, popup: WebView) {
        popups[id]?.remove(popup)
        (popup.parent as? ViewGroup)?.removeView(popup)
        popup.destroy()
        val overlay = popupOverlay ?: return
        if (overlay.childCount == 0) {
            (overlay.parent?.parent as? ViewGroup)?.removeView(overlay.parent as View)
            popupOverlay = null
        }
    }

    private fun closePopupsOf(id: String) {
        popups[id]?.toList()?.forEach { closePopup(id, it) }
        popups.remove(id)
    }

    /** Voltar dentro da janela aberta, ou fechá-la. Devolve false se não há janela. */
    private fun closeTopPopupOrGoBack(): Boolean {
        val (id, w) = topPopup() ?: return false
        if (w.canGoBack()) w.goBack() else closePopup(id, w)
        return true
    }

    private fun destroyWebView(id: String) {
        closePopupsOf(id)
        val wv = webViews.remove(id) ?: return
        (wv.parent as? ViewGroup)?.removeView(wv)
        wv.stopLoading()
        wv.loadUrl("about:blank")
        wv.destroy()
    }

    private fun applyTweaks(id: String) {
        val acc = accounts.find { it.id == id } ?: return
        webViews[id]?.evaluateJavascript(Tweaks.apply(store.ultra, store.zoom, acc.muted), null)
    }

    private fun applyTweaksAll() = webViews.keys.forEach { applyTweaks(it) }

    private fun clearData(acc: Account) {
        webViews[acc.id]?.apply { clearCache(true); clearHistory() }
        if (multiProfile) {
            val profile = ProfileStore.getInstance().getOrCreateProfile(profileName(acc))
            profile.cookieManager.removeAllCookies(null)
            profile.cookieManager.flush()
            profile.webStorage.deleteAllData()
        } else {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        }
    }

    private fun flushCookies() {
        if (multiProfile) {
            accounts.forEach { acc ->
                runCatching { ProfileStore.getInstance().getProfile(profileName(acc))?.cookieManager?.flush() }
            }
        }
        CookieManager.getInstance().flush()
    }

    // ---------------------------------------------------------------- Layout

    private fun isLandscape() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun layoutDeck() {
        webViews.values.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        deck.removeAllViews()
        frames.clear()

        val active = accounts.filter { it.enabled }
        empty.isVisible = active.isEmpty()
        if (active.isEmpty()) return
        if (active.none { it.id == currentId }) currentId = active.first().id

        val per = store.perScreen.coerceIn(1, 4)
        val idx = active.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val start = (idx / per) * per
        val page = active.subList(start, minOf(start + per, active.size))
        val cols = when {
            per == 1 -> 1
            per == 4 -> 2
            isLandscape() -> 2
            else -> 1
        }
        val pad = if (per > 1) dp(2) else 0

        page.chunked(cols).forEach { rowAccounts ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            deck.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            rowAccounts.forEach { acc ->
                val frame = FrameLayout(this).apply { setPadding(pad, pad, pad, pad) }
                frame.addView(ensureWebView(acc), FrameLayout.LayoutParams(MATCH, MATCH))
                row.addView(frame, LinearLayout.LayoutParams(0, MATCH, 1f))
                frames[acc.id] = frame
            }
            repeat(cols - rowAccounts.size) {
                row.addView(Space(this), LinearLayout.LayoutParams(0, MATCH, 1f))
            }
        }

        // As contas fora da tela continuam carregadas, só escondidas.
        active.filter { it !in page }.forEach { acc ->
            parking.addView(ensureWebView(acc), FrameLayout.LayoutParams(MATCH, MATCH))
        }
        updateFrameHighlight()
    }

    private fun updateFrameHighlight() {
        val multi = frames.size > 1
        frames.forEach { (id, frame) ->
            frame.setBackgroundResource(
                if (multi && id == currentId) R.drawable.frame_active else R.drawable.frame_idle
            )
        }
    }

    /** Foca uma conta que já está visível na grade (toque dentro dela). */
    private fun focusAccount(id: String) {
        currentId = id
        store.currentId = id
        refreshChips()
        updateFrameHighlight()
    }

    private fun select(acc: Account) {
        if (!acc.enabled) {
            toast("Conta desligada — segure o nome dela para ligar")
            refreshChips()
            return
        }
        currentId = acc.id
        store.currentId = acc.id
        refreshChips()
        if (frames.containsKey(acc.id)) updateFrameHighlight() else layoutDeck()
    }

    private fun refreshChips() {
        chips.removeAllViews()
        accounts.forEach { acc ->
            val chip = Chip(this).apply {
                text = (if (acc.muted) "🔇 " else "") + acc.name
                isCheckable = true
                isCheckedIconVisible = false
                isChecked = acc.id == currentId && acc.enabled
                alpha = if (acc.enabled) 1f else 0.45f
                setOnClickListener { select(acc) }
                setOnLongClickListener { showAccountMenu(acc, it); true }
            }
            chips.addView(chip)
        }
    }

    // ---------------------------------------------------------------- Menu da conta

    private fun showAccountMenu(acc: Account, anchor: View) {
        val popup = PopupMenu(this, anchor)
        val m = popup.menu
        m.add(0, 1, 0, "Renomear")
        if (acc.enabled) m.add(0, 2, 1, "Recarregar")
        m.add(0, 3, 2, if (acc.muted) "Ativar som" else "Silenciar")
        m.add(0, 4, 3, if (acc.enabled) "Desligar" else "Ligar")
        m.add(0, 5, 4, "Apagar os dados (entrar de novo)")
        m.add(0, 6, 5, "Remover conta")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> renameAccount(acc)
                2 -> webViews[acc.id]?.reload()
                3 -> {
                    acc.muted = !acc.muted
                    store.saveAccounts(accounts)
                    applyTweaks(acc.id)
                    refreshChips()
                }
                4 -> {
                    acc.enabled = !acc.enabled
                    if (acc.enabled) ensureWebView(acc) else destroyWebView(acc.id)
                    if (acc.enabled) currentId = acc.id
                    store.saveAccounts(accounts)
                    refreshChips()
                    layoutDeck()
                }
                5 -> confirm("Apagar os dados de ${acc.name}?", "Você vai precisar entrar na conta de novo.") {
                    clearData(acc)
                    webViews[acc.id]?.loadUrl(GAME_URL)
                }
                6 -> confirm("Remover ${acc.name}?", "Os dados de login desta conta serão apagados.") {
                    removeAccount(acc)
                }
            }
            true
        }
        popup.show()
    }

    private fun renameAccount(acc: Account) {
        val input = EditText(this).apply { setText(acc.name); setSelection(text.length) }
        AlertDialog.Builder(this)
            .setTitle("Renomear")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    acc.name = name
                    store.saveAccounts(accounts)
                    refreshChips()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun addAccount() {
        val input = EditText(this).apply { setText("Conta ${accounts.size + 1}") }
        AlertDialog.Builder(this)
            .setTitle("Nova conta")
            .setView(input)
            .setPositiveButton("Adicionar") { _, _ ->
                val acc = Account.create(input.text.toString().trim().ifEmpty { "Conta ${accounts.size + 1}" })
                accounts.add(acc)
                store.saveAccounts(accounts)
                ensureWebView(acc)
                currentId = acc.id
                store.currentId = acc.id
                refreshChips()
                layoutDeck()
                if (!multiProfile) toast(getString(R.string.aviso_sem_perfis))
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun removeAccount(acc: Account) {
        clearData(acc)
        destroyWebView(acc.id)
        accounts.remove(acc)
        store.saveAccounts(accounts)
        if (multiProfile) {
            // O perfil só pode ser apagado depois que o WebView dele foi destruído.
            deck.postDelayed({
                runCatching { ProfileStore.getInstance().deleteProfile(profileName(acc)) }
            }, 1000)
        }
        refreshChips()
        layoutDeck()
    }

    // ---------------------------------------------------------------- Menu principal

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        menu.findItem(R.id.action_ultra).isChecked = store.ultra
        menu.findItem(R.id.action_ultra).title = if (store.ultra) "⚡ON" else "⚡"
        menu.findItem(R.id.action_keepalive).isChecked = store.keepAlive
        menu.findItem(R.id.action_zoom_reset).title = "Zoom: ${store.zoom}% (restaurar)"
        when (store.perScreen) {
            1 -> menu.findItem(R.id.layout_1).isChecked = true
            2 -> menu.findItem(R.id.layout_2).isChecked = true
            else -> menu.findItem(R.id.layout_4).isChecked = true
        }
        return super.onPrepareOptionsMenu(menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_add -> addAccount()
            R.id.layout_1 -> setPerScreen(1)
            R.id.layout_2 -> setPerScreen(2)
            R.id.layout_4 -> setPerScreen(4)
            R.id.action_ultra -> {
                store.ultra = !store.ultra
                applyTweaksAll()
                toast(if (store.ultra) "ULTRA ligado: menos animações" else "ULTRA desligado")
            }
            R.id.action_zoom_in -> setZoom(store.zoom + 10)
            R.id.action_zoom_out -> setZoom(store.zoom - 10)
            R.id.action_zoom_reset -> setZoom(100)
            R.id.action_reload_all -> webViews.values.forEach { it.reload() }
            R.id.action_keepalive -> {
                store.keepAlive = !store.keepAlive
                if (store.keepAlive) startKeepAlive() else stopService(Intent(this, KeepAliveService::class.java))
            }
            R.id.action_about -> AlertDialog.Builder(this)
                .setTitle(R.string.app_name)
                .setMessage(R.string.sobre)
                .setPositiveButton("OK", null)
                .show()
            else -> return super.onOptionsItemSelected(item)
        }
        invalidateOptionsMenu()
        return true
    }

    private fun setPerScreen(n: Int) {
        store.perScreen = n
        layoutDeck()
    }

    private fun setZoom(z: Int) {
        store.zoom = z.coerceIn(30, 200)
        applyTweaksAll()
        toast("Zoom: ${store.zoom}%")
    }

    private fun startKeepAlive() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        ContextCompat.startForegroundService(this, Intent(this, KeepAliveService::class.java))
    }

    // ---------------------------------------------------------------- Utilidades

    private fun confirm(title: String, message: String, onYes: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Sim") { _, _ -> onYes() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val GAME_URL = "https://pokeidle.io/"
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
