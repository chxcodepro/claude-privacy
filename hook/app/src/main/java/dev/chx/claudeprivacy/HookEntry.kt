package dev.chx.claudeprivacy

import android.app.Application
import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.util.TimeZone as IcuTimeZone
import android.net.ConnectivityManager
import android.net.DnsResolver
import android.net.LinkProperties
import android.net.Network
import android.net.Uri
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.provider.Settings
import android.telephony.TelephonyManager
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage.LoadPackageParam
import okhttp3.Authenticator
import okhttp3.ConnectionPool
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.net.URL
import java.util.Collections
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

internal fun hiddenPackages(flags: JSONObject): Set<String> {
    if (!flags.optBoolean("packages")) return emptySet()
    return buildSet {
        add("com.onepassword.android")
        add("com.google.android.apps.healthdata")
        add("com.google.android.apps.maps")
        if (flags.opt("allowPlayStore") != true) add("com.android.vending")
    }
}

class HookEntry : IXposedHookLoadPackage {
    private class EntryShell : Activity() {
        override fun onCreate(savedInstanceState: Bundle?) = super.onCreate(null)

        override fun onNewIntent(intent: Intent) {
            super.onNewIntent(intent)
            setIntent(intent)
        }
    }
    private data class VerifiedExit(
        val ip: String, val iface: String, val network: Network, val country: String, val timezone: String?,
    )
    private data class ProbeNetwork(val network: Network, val link: LinkProperties)
    private val networkWorker = Executors.newSingleThreadExecutor()
    private val assessmentLock = Any()
    private var currentAttempt: ExitAttempt? = null
    private val networkState = Object()
    private var defaultNetwork: Network? = null
    private var probeNetwork: ProbeNetwork? = null
    private val exiting = AtomicBoolean(false)
    private val audited = Collections.synchronizedSet(mutableSetOf<String>())
    private val firewallOrder = Any()
    private val foreground = AtomicBoolean(false)
    private val generation = AtomicInteger()
    private val privacyFailure = AtomicReference<WireContractException?>()
    // LSPosed constructs the entry before ActivityThread prepares the main looper.
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var startedActivities = 0
    private var visible: Activity? = null
    private var pane: LaunchGateView? = null
    private var paneOwner: Activity? = null
    private var admittedGeneration = -1
    private val admitted get() = admittedGeneration == generation.get()
    private var handoff = false
    private var webViewSpoof: WebViewSpoof? = null
    private var startupConfig: JSONObject? = null

    override fun handleLoadPackage(lpparam: LoadPackageParam) {
        val target = TargetApp.forPackage(lpparam.packageName) ?: return
        // The PDF renderer runs with an isolated UID and has no network permission or bridge access.
        if (android.os.Process.isIsolated()) return
        val mainProcess = lpparam.processName == target.packageName
        XposedHelpers.findAndHookMethod(Application::class.java, "attach", Context::class.java, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val context = param.args[0] as Context
                DiagnosticEvents.record("attach_start")
                try {
                    if (mainProcess) blockAtColdStart(context)
                    val config = JSONObject(bridge(context, "config"))
                    applySpoof(context, lpparam, config, target)
                    startupConfig = config
                    DiagnosticEvents.record("attach_ready")
                } catch (error: Throwable) {
                    reportFailure(context, "hook_failed", error)
                    param.throwable = SecurityException("Claude Hook blocked startup", error)
                }
            }
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!mainProcess) return
                val context = param.args[0] as Context
                if (param.hasThrowable()) {
                    if (startupConfig != null) try { bridge(context, "block", "hook_failed") } catch (_: Throwable) { }
                    return
                }
                try {
                    val config = startupConfig ?: throw IllegalStateException("Missing startup config")
                    watchForeground(param.thisObject as Application, context, config)
                    watchNetwork(context, config)
                } catch (error: Throwable) {
                    reportFailure(context, "hook_failed", error)
                    param.throwable = SecurityException("Claude Hook could not register lifecycle", error)
                }
            }
        })
        if (!mainProcess) return
        XposedHelpers.findAndHookMethod(
            Instrumentation::class.java, "newActivity", ClassLoader::class.java, String::class.java, Intent::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!admitted && (param.args[1] as String).startsWith("com.anthropic.claude.")) {
                        param.result = EntryShell()
                    }
                }
            }
        )
    }

    private fun blockAtColdStart(context: Context) {
        val deadline = SystemClock.elapsedRealtime() + 2800
        while (true) {
            try {
                bridge(context, "block", "startup")
                return
            } catch (error: IllegalArgumentException) {
                if (error.message != "Unknown authority dev.chx.claudeprivacy.bridge" ||
                    SystemClock.elapsedRealtime() >= deadline
                ) throw error
                Thread.sleep(120)
            }
        }
    }

    private fun bridge(context: Context, method: String, arg: String? = null, extras: Bundle? = null): String {
        return try {
            context.contentResolver.call(Uri.parse("content://dev.chx.claudeprivacy.bridge"), method, arg, extras)?.getString("result")
                ?: throw IllegalStateException("Privacy bridge unavailable")
        } catch (error: IllegalStateException) {
            if (error.message == "WATCHDOG_UNAVAILABLE")
                throw ExitDenied(ExitRejection.WATCHDOG_UNAVAILABLE, cause = error)
            throw error
        }
    }

    private fun reportFailure(context: Context, reason: String, error: Throwable): Boolean {
        DiagnosticEvents.record("gate_failed", "reason=$reason", "code=${DiagnosticEvents.failureCode(error)}")
        val detail = "${error.javaClass.simpleName}: ${error.message.orEmpty()}".take(600)
        Log.e("ClaudePrivacyGate", detail, error)
        XposedBridge.log("Claude Hook: $detail")
        val extras = if (error is ExitDenied) null else Bundle().apply { putString("detail", detail) }
        return try { bridge(context, "block", reason, extras); true } catch (_: Throwable) { false }
    }

    private fun blockPrivacyFailure(context: Context, error: WireContractException) {
        if (!privacyFailure.compareAndSet(null, error)) return
        cancelAssessment()
        synchronized(firewallOrder) {
            if (!reportFailure(context, "hook_failed", error)) {
                // Ending the lease owner also revokes access when the root bridge has failed.
                android.os.Process.killProcess(android.os.Process.myPid())
                return
            }
        }
        main.post {
            admittedGeneration = -1
            val config = startupConfig ?: return@post
            (visible ?: paneOwner)?.let { beginAssessment(it, context, config) }
        }
    }

    private fun probeCloudflare(network: Network, addresses: List<Inet4Address>, attempt: ExitAttempt): ExitObservation {
        val url = "https://$EXIT_PROBE_HOST/cdn-cgi/trace"
        // A system HTTP/SOCKS proxy needs its own restricted firewall path. Never silently bypass it.
        check(ProxySelector.getDefault()?.select(URI(url)).orEmpty().none { it.type() != Proxy.Type.DIRECT }) {
            "Exit probe requires VPN or direct routing, not a system proxy"
        }
        val client = OkHttpClient.Builder()
            .socketFactory(network.socketFactory)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    if (hostname == EXIT_PROBE_HOST) addresses else throw UnknownHostException(hostname)
            })
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            .proxy(Proxy.NO_PROXY)
            .cookieJar(CookieJar.NO_COOKIES)
            .authenticator(Authenticator.NONE)
            .proxyAuthenticator(Authenticator.NONE)
            .followRedirects(false)
            .followSslRedirects(false)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
        val request = Request.Builder().url(url)
            .header("Cache-Control", "no-store")
            .build()
        val call = client.newCall(request)
        attempt.track(call)
        attempt.checkActive()
        return call.execute().use { response ->
            check(response.code == 200) { "Cloudflare trace HTTP ${response.code}" }
            val source = checkNotNull(response.body).source()
            check(!source.request(4097L)) { "Cloudflare trace response too large" }
            parseCloudflareTrace(source.readUtf8())
        }
    }

    private fun awaitProbeNetwork(attempt: ExitAttempt): ProbeNetwork {
        val deadline = SystemClock.elapsedRealtime() + 5000
        synchronized(networkState) {
            while (true) {
                attempt.checkActive()
                probeNetwork?.let { return it }
                val remaining = deadline - SystemClock.elapsedRealtime()
                if (remaining <= 0) throw SocketTimeoutException("Waiting for current network")
                networkState.wait(remaining)
            }
        }
    }

    private fun resolveProbeAddresses(network: Network, attempt: ExitAttempt): List<Inet4Address> {
        val answer = CompletableFuture<List<InetAddress>>()
        val cancellation = CancellationSignal()
        attempt.track(cancellation)
        attempt.checkActive()
        DnsResolver.getInstance().query(network, EXIT_PROBE_HOST, DnsResolver.TYPE_A,
            DnsResolver.FLAG_EMPTY, Executor { it.run() }, cancellation,
            object : DnsResolver.Callback<List<InetAddress>> {
                override fun onAnswer(addresses: List<InetAddress>, rcode: Int) {
                    if (rcode == 0) answer.complete(addresses)
                    else answer.completeExceptionally(UnknownHostException("Cloudflare DNS response failed"))
                }
                override fun onError(error: DnsResolver.DnsException) {
                    answer.completeExceptionally(UnknownHostException("Cloudflare DNS lookup failed").apply { initCause(error) })
                }
            })
        val addresses = try {
            answer.get(5, TimeUnit.SECONDS).filterIsInstance<Inet4Address>().distinct()
        } catch (error: ExecutionException) {
            throw error.cause ?: error
        } catch (_: TimeoutException) {
            throw SocketTimeoutException("Cloudflare DNS lookup timed out")
        } finally {
            cancellation.cancel()
        }
        attempt.checkActive()
        if (addresses.isEmpty()) throw UnknownHostException("Cloudflare probe has no IPv4 address")
        return addresses
    }

    private fun verifyExit(context: Context, attempt: ExitAttempt): VerifiedExit {
        attempt.stage = "config"
        val config = JSONObject(bridge(context, "config"))
        val entries = config.getJSONArray("allowedIps")
        val allowed = List(entries.length(), entries::getString)
        requireAllowlisted(allowed)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        attempt.stage = "network"
        val (network, link) = awaitProbeNetwork(attempt)
        if (connectivity.activeNetwork != network) throw IOException("Network changed during probe")
        check(link.httpProxy == null) { "Exit probe requires VPN or direct routing, not a system proxy" }
        val iface = checkNotNull(link.interfaceName) { "No network interface" }
        attempt.stage = "dns"
        val addresses = resolveProbeAddresses(network, attempt)
        attempt.stage = "probe_rule"
        synchronized(firewallOrder) {
            attempt.checkActive()
            check(generation.get() == attempt.generation)
            bridge(context, "probe", addresses.joinToString(",") { checkNotNull(it.hostAddress) })
        }
        attempt.stage = "https"
        val (ip, country) = probeCloudflare(network, addresses, attempt)
        attempt.checkActive()
        if (connectivity.activeNetwork != network) throw IOException("Network changed during probe")
        val zone = IcuTimeZone.getAvailableIDs(IcuTimeZone.SystemTimeZoneType.CANONICAL_LOCATION, country, null)
            .singleOrNull()
        synchronized(firewallOrder) {
            attempt.checkActive()
            check(generation.get() == attempt.generation)
            attempt.stage = "observed"
            bridge(context, "observed", "$ip,$country,${zone ?: "-"}")
            permittedCountry(ip, country)
            requireAllowlisted(allowed, ip)
        }
        val savedZone = config.optJSONObject("ipTimezones")?.optString(ip)
            ?.takeIf { it in TimeZone.getAvailableIDs() }
        val configuredZone = config.optString("timezone", "UTC")
        val effectiveZone = if (config.getJSONObject("spoof").optBoolean("timezone")) {
            if (config.optString("timezoneMode") == "ip") zone ?: savedZone ?: configuredZone else configuredZone
        } else null
        return VerifiedExit(ip, iface, network, country, effectiveZone)
    }

    private fun watchNetwork(context: Context, config: JSONObject) {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                val changed = synchronized(networkState) {
                    if (defaultNetwork == network) false else {
                        defaultNetwork = network
                        probeNetwork = null
                        networkState.notifyAll()
                        true
                    }
                }
                if (changed) changed()
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                val changed = synchronized(networkState) {
                    if (defaultNetwork != network) return
                    val previous = probeNetwork
                    probeNetwork = linkProperties.takeIf { it.interfaceName != null }
                        ?.let { ProbeNetwork(network, it) }
                    networkState.notifyAll()
                    previous?.link != linkProperties
                }
                if (changed) changed()
            }

            override fun onLost(network: Network) {
                val changed = synchronized(networkState) {
                    if (defaultNetwork != network) false else {
                        defaultNetwork = null
                        probeNetwork = null
                        networkState.notifyAll()
                        true
                    }
                }
                if (changed) changed()
            }

            private fun changed() {
                if (exiting.get()) return
                val change = invalidate(context, "network_changed")
                main.post {
                    if (generation.get() != change) return@post
                    admittedGeneration = -1
                    (visible ?: paneOwner)?.let { beginAssessment(it, context, config) }
                }
            }
        })
    }

    private fun beginAssessment(activity: Activity, context: Context, config: JSONObject) {
        if (!foreground.get() || activity.isFinishing || exiting.get()) return
        admittedGeneration = -1
        val session = newAssessment()
        val attempt = session.generation
        DiagnosticEvents.record("assessment_started", "attempt=$attempt")
        val view = if (paneOwner === activity) checkNotNull(pane).also { it.checking() } else {
            pane?.dismiss()
            LaunchGateView(activity,
                onRetry = { beginAssessment(activity, context, config) },
                onExit = { exitApplication(activity, context) },
            ).also { pane = it; paneOwner = activity }
        }
        if (privacyFailure.get() != null) {
            view.denied("隐私接口发生变化，已锁定联网。请导出诊断日志。", retryable = false)
            return
        }
        val pending = networkWorker.submit {
            val result = runCatching {
                var exit: VerifiedExit? = null
                for (round in 0..1) {
                    session.checkActive()
                    session.stage = "block"
                    synchronized(firewallOrder) {
                        check(generation.get() == attempt)
                        bridge(context, "block", "startup")
                    }
                    try {
                        exit = verifyExit(context, session)
                        break
                    } catch (error: Throwable) {
                        session.checkActive()
                        if (round == 1 || !retryableExitFailure(error)) throw error
                        DiagnosticEvents.record("assessment_retry", "stage=${session.stage}", "code=${DiagnosticEvents.failureCode(error)}")
                        Thread.sleep(500)
                    }
                }
                val verified = checkNotNull(exit)
                session.checkActive()
                verified.timezone?.let(::setDefaultTimezone)
                webViewSpoof?.updateZone(TimeZone.getDefault().id)
                val appliedTimezone = verified.timezone?.takeIf { TimeZone.getDefault().id == it }
                if (verified.timezone != null) audit("timezone") { appliedTimezone != null }
                val appliedLanguage = Locale.getDefault().takeIf {
                    config.getJSONObject("spoof").optBoolean("language") &&
                        it == Locale.forLanguageTag(config.getString("language"))
                }?.toLanguageTag()
                synchronized(firewallOrder) {
                    session.checkActive()
                    val current = context.getSystemService(ConnectivityManager::class.java).activeNetwork
                    check(generation.get() == attempt && foreground.get() && current == verified.network && !exiting.get())
                    session.stage = "allow"
                    bridge(context, "allow", listOf(verified.ip, verified.iface, verified.country,
                        appliedTimezone ?: "-", appliedLanguage ?: "-").joinToString(","))
                }
            }
            val error = result.exceptionOrNull()
            synchronized(firewallOrder) {
                if (generation.get() != attempt) return@submit
                if (error != null) {
                    DiagnosticEvents.record("assessment_failed", "stage=${session.stage}", "code=${DiagnosticEvents.failureCode(error)}")
                    reportFailure(context, (error as? ExitDenied)?.rejection?.status ?: "probe_failed", error)
                }
            }
            main.post {
                if (generation.get() != attempt || !foreground.get() || activity.isFinishing) return@post
                if (error != null) {
                    val denial = error as? ExitDenied
                    view.denied(when (denial?.rejection) {
                        ExitRejection.EMPTY_LIST -> "请先在模块设置中添加允许的公网 IPv4。"
                        ExitRejection.NOT_LISTED -> "当前 IPv4 未在允许列表：${denial.ip}"
                        ExitRejection.MAINLAND -> "中国大陆公网 IPv4 已锁定：${denial.ip}"
                        ExitRejection.REGION_UNKNOWN -> "未能确认 IP 归属地，请检查网络后重试。"
                        ExitRejection.WATCHDOG_UNAVAILABLE -> "出口守护未运行，请在模块设置点「启动守护」，再重新打开 Claude。"
                        null -> when (session.stage) {
                            "dns" -> "域名解析失败，请检查网络后重新核验。"
                            "network" -> "网络尚未就绪，请稍后重新核验。"
                            "https" -> "出口连接失败，请检查网络后重新核验。"
                            else -> "出口核验失败，请检查网络后重新核验。"
                        }
                    })
                } else {
                    DiagnosticEvents.record("assessment_passed", "attempt=$attempt")
                    view.passed {
                        if (generation.get() == attempt && foreground.get() && !activity.isFinishing) {
                            enter(activity, context, attempt)
                        }
                    }
                }
            }
        }
        session.track(pending)
        main.postDelayed({
            if (!session.isDone && errorTimeout(context, attempt) && pane === view) {
                view.denied("出口核验超时，请检查网络后重试。")
            }
        }, 20000)
    }

    private fun errorTimeout(context: Context, attempt: Int): Boolean {
        if (admitted || generation.get() != attempt) return false
        invalidate(context, "probe_failed")
        return true
    }

    private fun newAssessment(): ExitAttempt {
        val previous: ExitAttempt?
        val next: ExitAttempt
        synchronized(assessmentLock) {
            previous = currentAttempt
            next = ExitAttempt(generation.incrementAndGet())
            currentAttempt = next
        }
        previous?.cancel()
        return next
    }

    private fun cancelAssessment(): Int {
        val previous: ExitAttempt?
        val next: Int
        synchronized(assessmentLock) {
            next = generation.incrementAndGet()
            previous = currentAttempt
            currentAttempt = null
        }
        previous?.cancel()
        return next
    }

    private fun invalidate(context: Context, reason: String): Int {
        DiagnosticEvents.record("gate_invalidated", "reason=$reason")
        val next = cancelAssessment()
        networkWorker.execute {
            synchronized(firewallOrder) {
                if (generation.get() == next) try { bridge(context, "block", reason) } catch (_: Throwable) { }
            }
        }
        return next
    }

    private fun exitApplication(activity: Activity, context: Context) {
        if (!exiting.compareAndSet(false, true)) return
        foreground.set(false)
        admittedGeneration = -1
        cancelAssessment()
        pane?.dismiss()
        pane = null
        paneOwner = null
        activity.finishAndRemoveTask()
        Thread({
            try {
                synchronized(firewallOrder) { bridge(context, "block", "background") }
            } finally {
                android.os.Process.killProcess(android.os.Process.myPid())
            }
        }, "ClaudeHookExit").start()
    }

    private fun enter(activity: Activity, context: Context, attempt: Int) {
        admittedGeneration = attempt
        if (activity !is EntryShell) {
            pane?.dismiss()
            pane = null
            paneOwner = null
            return
        }
        handoff = true
        try {
            val target = Intent(activity.intent).setClassName(
                context.packageName, checkNotNull(activity.componentName).className
            )
            // MainActivity is singleTop; retire its placeholder before relaunching.
            activity.finish()
            activity.startActivity(target)
        } catch (error: Throwable) {
            handoff = false
            admittedGeneration = -1
            reportFailure(context, "hook_failed", error)
        }
        main.postDelayed({
            if (!handoff) return@postDelayed
            handoff = false
            admittedGeneration = -1
            closeForeground(context)
        }, 3000)
    }

    private fun closeForeground(context: Context) {
        foreground.set(false)
        admittedGeneration = -1
        if (!exiting.get()) invalidate(context, "background")
    }

    private fun watchForeground(application: Application, context: Context, config: JSONObject) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) { }
            override fun onActivityStarted(activity: Activity) {
                val first = startedActivities++ == 0
                foreground.set(true)
                if (handoff && activity !is EntryShell) handoff = false
                if (first && !admitted) beginAssessment(activity, context, config)
            }
            override fun onActivityResumed(activity: Activity) {
                visible = activity
                if (!admitted && paneOwner !== activity) beginAssessment(activity, context, config)
            }
            override fun onActivityPaused(activity: Activity) {
                if (visible === activity) visible = null
            }
            override fun onActivityStopped(activity: Activity) {
                if (visible === activity) visible = null
                if (paneOwner === activity) {
                    pane?.dismiss()
                    pane = null
                    paneOwner = null
                }
                if (--startedActivities == 0 && !handoff) closeForeground(context)
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) { }
            override fun onActivityDestroyed(activity: Activity) { }
        })
    }

    private fun applySpoof(context: Context, lpparam: LoadPackageParam, config: JSONObject, target: TargetApp) {
        val spoof = config.getJSONObject("spoof")
        val values = config.getJSONObject("values")
        if (spoof.optBoolean("timezone")) setConfiguredTimezone(config)
        if (spoof.optBoolean("language")) Locale.setDefault(Locale.forLanguageTag(config.optString("language", "en-US")))

        if (spoof.optBoolean("androidId")) {
            val id = values.getString("androidId")
            if (!id.matches(Regex("[0-9a-f]{16}"))) throw SecurityException("Invalid fake Android ID")
            XposedBridge.hookAllMethods(Settings.Secure::class.java, "getString", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.size > 1 && param.args[1] == Settings.Secure.ANDROID_ID) param.result = id
                }
            })
        }
        if (spoof.optBoolean("device")) {
            mapOf("MANUFACTURER" to values.getString("manufacturer"), "BRAND" to values.getString("brand"), "MODEL" to values.getString("model"), "DEVICE" to values.getString("device"), "PRODUCT" to values.getString("product"))
                .forEach { (field, value) -> XposedHelpers.setStaticObjectField(android.os.Build::class.java, field, value) }
        }
        if (spoof.optBoolean("build")) {
            val release = android.os.Build.VERSION.RELEASE
            val fingerprint = values.getString("buildFingerprint").replace("{release}", release)
            mapOf("TAGS" to "release-keys", "TYPE" to "user", "FINGERPRINT" to fingerprint)
                .forEach { (field, value) -> XposedHelpers.setStaticObjectField(android.os.Build::class.java, field, value) }
        }
        if (spoof.optBoolean("hardware")) {
            XposedHelpers.setStaticObjectField(android.os.Build::class.java, "SUPPORTED_ABIS", arrayOf("arm64-v8a", "armeabi-v7a"))
        }
        if (spoof.optBoolean("carrier")) hookCarrier(values)
        val app = context.applicationInfo
        val apks = (listOf(app.sourceDir) + app.splitSourceDirs.orEmpty()).map(::File)
        val blockedHosts = hookTelemetryHosts(spoof)
        WirePrivacyHooks(lpparam.classLoader, ::audit) { blockPrivacyFailure(context, it) }
            .install(apks, config, target.wireTargets, blockedHosts)
        hookPackageProbe(hiddenPackages(spoof))
        hookSentry(lpparam, spoof)
        webViewSpoof = WebViewSpoof(
            spoof.optBoolean("language"), spoof.optBoolean("timezone"),
            config.optString("language", "en-US"), TimeZone.getDefault().id
        ).also { it.install() }
        logNativeReadback(context, config)
        if (target == TargetApp.CLAUDE) ProtectionScope.inside {
            val protection = ProtectionConfig.fromConfig(config)
            val reporter = CollectionReporter(context)
            val environment = EnvironmentHooks(context, lpparam.classLoader, protection, values, reporter)
                .install(spoof.optBoolean("root"))
            val collection = CollectionHooks(context, protection, reporter) { record ->
                exiting.set(true)
                cancelAssessment()
                enforceCollectionBlock(
                    revoke = { bridge(context, "block", "collection_blocked") },
                    record = record,
                    exit = { android.os.Process.killProcess(android.os.Process.myPid()) },
                    onFailure = { DiagnosticEvents.record("collection_block_failed") },
                )
            }.install(lpparam.classLoader)
            val sensitive = SensitiveReadHooks(context, protection, reporter) { foreground.get() }.install()
            reporter.start(protection, environment + collection + sensitive)
        }
    }

    private fun audit(name: String, readback: () -> Boolean) {
        if (audited.add(name)) {
            val result = runCatching(readback).fold({ if (it) "verified" else "mismatch" }, { "unavailable" })
            Log.i("ClaudePrivacyAudit", "$name=$result")
        }
    }

    private fun logNativeReadback(context: Context, config: JSONObject) {
        val spoof = config.getJSONObject("spoof")
        val values = config.getJSONObject("values")
        if (spoof.optBoolean("language")) audit("language") {
            Locale.getDefault() == Locale.forLanguageTag(config.getString("language"))
        }
        if (spoof.optBoolean("androidId")) audit("androidId") {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) == values.getString("androidId")
        }
        if (spoof.optBoolean("device")) audit("device") {
            android.os.Build.MANUFACTURER == values.getString("manufacturer") &&
                android.os.Build.BRAND == values.getString("brand") &&
                android.os.Build.MODEL == values.getString("model") &&
                android.os.Build.DEVICE == values.getString("device") &&
                android.os.Build.PRODUCT == values.getString("product")
        }
        if (spoof.optBoolean("build")) audit("buildFingerprint") {
            android.os.Build.FINGERPRINT == values.getString("buildFingerprint").replace("{release}", android.os.Build.VERSION.RELEASE)
        }
        if (spoof.optBoolean("hardware")) audit("abi") {
            android.os.Build.SUPPORTED_ABIS.contentEquals(arrayOf("arm64-v8a", "armeabi-v7a"))
        }
        if (spoof.optBoolean("carrier")) audit("carrier") {
            val telephony = context.getSystemService(TelephonyManager::class.java)
            telephony.networkOperatorName == values.getString("carrierName") &&
                telephony.simCountryIso == values.getString("simCountry") &&
                telephony.networkCountryIso == values.getString("networkCountry")
        }
    }

    private fun setConfiguredTimezone(config: JSONObject) =
        setDefaultTimezone(config.optString("timezone", "UTC"))

    private fun setDefaultTimezone(zone: String) {
        if (zone !in TimeZone.getAvailableIDs()) throw SecurityException("Invalid configured timezone")
        TimeZone.setDefault(TimeZone.getTimeZone(zone))
    }

    private fun hookCarrier(values: JSONObject) {
        val methods = mapOf(
            "getNetworkOperatorName" to values.getString("carrierName"), "getSimCountryIso" to values.getString("simCountry"), "getNetworkCountryIso" to values.getString("networkCountry"),
            "getSimOperator" to "", "getNetworkOperator" to "", "getSimCarrierIdName" to ""
        )
        methods.forEach { (method, value) -> XposedBridge.hookAllMethods(TelephonyManager::class.java, method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) { param.result = value }
        }) }
        mapOf("getSimCarrierId" to -1, "getPhoneType" to 0).forEach { (method, value) ->
            XposedBridge.hookAllMethods(TelephonyManager::class.java, method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) { param.result = value }
            })
        }
    }

    private fun hookPackageProbe(hidden: Set<String>) {
        if (hidden.isEmpty()) return
        val manager = Class.forName("android.app.ApplicationPackageManager")
        XposedBridge.hookAllMethods(manager, "getPackageInfo", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.firstOrNull() in hidden) param.throwable = PackageManager.NameNotFoundException()
            }
        })
    }

    private fun hookSentry(lpparam: LoadPackageParam, spoof: JSONObject) {
        val names = mapOf(
            "setAttachScreenshot" to "sentryScreenshot",
            "setAttachViewHierarchy" to "sentryHierarchy",
            "setSendDefaultPii" to "sentryPii"
        )
        for (className in listOf("io.sentry.SentryOptions", "io.sentry.android.core.SentryAndroidOptions")) {
            val clazz = XposedHelpers.findClassIfExists(className, lpparam.classLoader) ?: continue
            for ((method, setting) in names) {
                if (!spoof.optBoolean(setting)) continue
                XposedBridge.hookAllMethods(clazz, method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) { if (param.args.isNotEmpty()) param.args[0] = false }
                    override fun afterHookedMethod(param: MethodHookParam) {
                        audit(setting) {
                            !param.hasThrowable() && XposedHelpers.callMethod(param.thisObject, method.replaceFirst("set", "is")) == false
                        }
                    }
                })
            }
        }
    }

    private class BlockedTelemetryHost(val host: String) : UnknownHostException("Blocked telemetry host: $host")

    private fun hookTelemetryHosts(spoof: JSONObject): Set<String> {
        val blocked = buildSet {
            if (spoof.optBoolean("sentryTelemetry")) add("ingest.us.sentry.io")
            if (spoof.optBoolean("datadog")) {
                add("browser-intake-datadoghq.com")
                add("browser-intake-us5-datadoghq.com")
                add("browser-intake-datadoghq.eu")
                add("browser-intake-ddog-gov.com")
            }
            if (spoof.optBoolean("firebaseId")) add("firebaseinstallations.googleapis.com")
            if (spoof.optBoolean("fcm")) add("fcmregistrations.googleapis.com")
            if (spoof.optBoolean("sift")) add(SIFT_HOST)
            if (spoof.optBoolean("plaid")) {
                add("production.plaid.com")
                add("sandbox.plaid.com")
                add("analytics.plaid.com")
            }
        }
        if (blocked.isEmpty()) return emptySet()
        fun isBlocked(host: String) = blocked.any { host.equals(it, true) || host.endsWith(".$it", true) }
        val dnsHooks = XposedBridge.hookAllMethods(InetAddress::class.java, "getAllByName", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val host = param.args.firstOrNull() as? String ?: return
                if (isBlocked(host)) param.throwable = BlockedTelemetryHost(host)
            }
        })
        val urlHooks = XposedBridge.hookAllMethods(URL::class.java, "openConnection", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val host = (param.thisObject as URL).host
                if (isBlocked(host)) param.throwable = BlockedTelemetryHost(host)
            }
        })
        return blocked.filterTo(mutableSetOf()) { host ->
            // openConnection creates a handle; without connect() it does not send a request.
            val failure = runCatching { URL("https://$host/").openConnection() }.exceptionOrNull()
            val verified = dnsHooks.isNotEmpty() && urlHooks.isNotEmpty() &&
                failure is BlockedTelemetryHost && failure.host == host
            audit("javaBlock:$host") { verified }
            if (host == SIFT_HOST && !verified) throw WireContractException(
                "Sift 域名阻断自检失败，已锁定联网。请检查 Hook 作用域并导出诊断日志。"
            )
            verified
        }
    }

}
