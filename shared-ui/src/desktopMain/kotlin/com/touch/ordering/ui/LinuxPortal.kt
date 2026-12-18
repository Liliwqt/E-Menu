package com.touch.ordering.ui

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlinx.serialization.json.*

private interface Gtk : Library {
    fun gtk_init_check(argc: Pointer?, argv: Pointer?): Int
    fun gtk_window_new(type: Int): Pointer
    fun gtk_window_set_title(window: Pointer, title: String)
    fun gtk_window_set_default_size(window: Pointer, width: Int, height: Int)
    fun gtk_box_new(orientation: Int, spacing: Int): Pointer
    fun gtk_box_pack_start(box: Pointer, child: Pointer, expand: Int, fill: Int, padding: Int)
    fun gtk_container_add(container: Pointer, child: Pointer)
    fun gtk_label_new(text: String): Pointer
    fun gtk_label_set_text(label: Pointer, text: String)
    fun gtk_button_new_with_label(text: String): Pointer
    fun gtk_widget_show_all(widget: Pointer)
    fun gtk_widget_grab_focus(widget: Pointer)
    fun gtk_window_present(window: Pointer)
    fun gtk_main()
    fun gtk_main_quit()
}

private interface Glib : Library {
    fun g_timeout_add(interval: Int, callback: TimerCallback, data: Pointer?): Int
    fun g_free(memory: Pointer)
}

private interface GObject : Library {
    fun g_signal_connect_data(instance: Pointer, name: String, callback: Callback,
                              data: Pointer?, destroy: Pointer?, flags: Int): NativeLong
    fun g_object_new(type: NativeLong, first: String, vararg properties: Any?): Pointer
}

private interface WebKit : Library {
    fun webkit_user_content_manager_new(): Pointer
    fun webkit_user_content_manager_register_script_message_handler(manager: Pointer, name: String): Int
    fun webkit_user_content_manager_add_script(manager: Pointer, script: Pointer)
    fun webkit_user_script_new(script: String, frames: Int, whenToInject: Int,
                               allow: Pointer?, block: Pointer?): Pointer
    fun webkit_user_script_unref(script: Pointer)
    fun webkit_website_data_manager_new(first: String, vararg properties: Any?): Pointer
    fun webkit_web_context_new_with_website_data_manager(manager: Pointer): Pointer
    fun webkit_web_context_get_cookie_manager(context: Pointer): Pointer
    fun webkit_cookie_manager_set_persistent_storage(manager: Pointer, path: String, format: Int)
    fun webkit_web_view_get_type(): NativeLong
    fun webkit_web_view_get_uri(view: Pointer): String?
    fun webkit_web_view_load_uri(view: Pointer, uri: String)
    fun webkit_web_view_run_javascript(view: Pointer, script: String, cancellable: Pointer?,
                                       callback: Pointer?, data: Pointer?)
    fun webkit_web_view_get_settings(view: Pointer): Pointer
    fun webkit_settings_set_allow_file_access_from_file_urls(settings: Pointer, value: Int)
    fun webkit_settings_set_allow_universal_access_from_file_urls(settings: Pointer, value: Int)
    fun webkit_settings_set_javascript_can_open_windows_automatically(settings: Pointer, value: Int)
    fun webkit_settings_set_enable_developer_extras(settings: Pointer, value: Int)
    fun webkit_navigation_policy_decision_get_navigation_action(decision: Pointer): Pointer
    fun webkit_navigation_action_get_request(action: Pointer): Pointer
    fun webkit_uri_request_get_uri(request: Pointer): String?
    fun webkit_policy_decision_ignore(decision: Pointer)
    fun webkit_response_policy_decision_is_mime_type_supported(decision: Pointer): Int
    fun webkit_permission_request_deny(request: Pointer)
    fun webkit_file_chooser_request_cancel(request: Pointer)
    fun webkit_download_cancel(download: Pointer)
    fun webkit_javascript_result_get_js_value(result: Pointer): Pointer
}

private interface JavaScriptCore : Library {
    fun jsc_value_is_string(value: Pointer): Int
    fun jsc_value_to_string(value: Pointer): Pointer?
}

private fun interface VoidSignal : Callback { fun invoke(instance: Pointer, data: Pointer?) }
private fun interface PointerSignal : Callback { fun invoke(instance: Pointer, value: Pointer, data: Pointer?) }
private fun interface DecisionSignal : Callback {
    fun invoke(instance: Pointer, value: Pointer, type: Int, data: Pointer?): Int
}
private fun interface RequestSignal : Callback { fun invoke(instance: Pointer, request: Pointer, data: Pointer?): Int }
private fun interface LoadSignal : Callback { fun invoke(instance: Pointer, event: Int, data: Pointer?) }
private fun interface FailureSignal : Callback {
    fun invoke(instance: Pointer, event: Int, uri: Pointer?, error: Pointer?, data: Pointer?): Int
}
private fun interface TimerCallback : Callback { fun invoke(data: Pointer?): Int }

private const val NAVIGATION = 0
private const val NEW_WINDOW = 1
private const val RESPONSE = 2
private const val DOCUMENT_FINISHED = 3
private const val TOP_FRAME = 1
private const val DOCUMENT_START = 0
private const val COOKIE_SQLITE = 1
private const val PORTAL_CHANNEL = "emenu"
internal const val PORTAL_WORKER_ARG = "--embedded-portal"

internal fun JsonObject.readText(key: String): String? = (this[key] as? JsonPrimitive)
    ?.takeIf { it.isString }?.content

internal fun readPortalMessage(text: String?): JsonObject? = text?.takeIf { it.length in 1..2048 }?.let {
    runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull()
}

private fun sendPortalEvent(action: String, branch: DeviceBranch? = null, recordBranch: String? = null) {
    println(buildJsonObject {
        put("action", action)
        if (branch != null) {
            put("company", branch.companyId)
            put("branch", branch.branchId)
        }
        if (recordBranch != null) put("branch", recordBranch)
    })
}

/**
 * Run GTK and WebKit on their own main thread/process. The JNI surface is confined to this worker;
 * the portal receives a small JS contract, never a Java object or the native Firebase credentials.
 */
internal fun runLinuxPortal() {
    try {
        val input = System.`in`.bufferedReader()
        val config = readPortalMessage(input.readLine()) ?: return
        val localPort = (config["fixturePort"] as? JsonPrimitive)?.intOrNull
        val policy = localPort?.let(DesktopPortalPolicy::loopback) ?: DesktopPortalPolicy.production
        val profilePath = requireNotNull(config.readText("profile"))
        val profile = Path.of(profilePath)
        require(profile.isAbsolute && profile.fileName.toString() == "portal")
        val commandQueue = LinkedBlockingQueue<JsonObject>(8)
        val inputClosed = java.util.concurrent.atomic.AtomicBoolean()
        thread(name = "portal-control", isDaemon = true) {
            try {
                input.lineSequence().forEach { line ->
                    readPortalMessage(line)?.let { commandQueue.put(it) }
                }
            } finally {
                inputClosed.set(true)
            }
        }
        LinuxPortal(policy, profile, localPort != null, commandQueue, inputClosed).run()
    } catch (_: LinkageError) {
        sendPortalEvent("unavailable")
    } catch (_: Exception) {
        sendPortalEvent("unavailable")
    }
}

private class LinuxPortal(
    private val policy: DesktopPortalPolicy,
    private val profile: Path,
    private val local: Boolean,
    private val commands: LinkedBlockingQueue<JsonObject>,
    private val inputClosed: java.util.concurrent.atomic.AtomicBoolean
) {
    private val gtk = Native.load("libgtk-3.so.0", Gtk::class.java)
    private val glib = Native.load("libglib-2.0.so.0", Glib::class.java)
    private val gobject = Native.load("libgobject-2.0.so.0", GObject::class.java)
    private val webkit = Native.load("libwebkit2gtk-4.1.so.0", WebKit::class.java)
    private val js = Native.load("libjavascriptcoregtk-4.1.so.0", JavaScriptCore::class.java)
    private val callbacks = mutableListOf<Callback>()
    private val nonce = ByteArray(24).also(SecureRandom()::nextBytes)
        .let(Base64.getUrlEncoder().withoutPadding()::encodeToString)
    private lateinit var browser: Pointer
    private lateinit var status: Pointer
    private var uid = ""

    private fun connect(target: Pointer, signal: String, callback: Callback) {
        callbacks.add(callback)
        check(gobject.g_signal_connect_data(target, signal, callback, null, null, 0).toLong() != 0L)
    }

    fun run() {
        check(gtk.gtk_init_check(null, null) != 0)
        val privateDirectory = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
        Files.createDirectories(profile.resolve("data"), privateDirectory)
        Files.createDirectories(profile.resolve("cache"), privateDirectory)
        val data = webkit.webkit_website_data_manager_new(
            "base-data-directory", profile.resolve("data").toString(),
            "base-cache-directory", profile.resolve("cache").toString(), null
        )
        val context = webkit.webkit_web_context_new_with_website_data_manager(data)
        webkit.webkit_cookie_manager_set_persistent_storage(
            webkit.webkit_web_context_get_cookie_manager(context),
            profile.resolve("cookies.sqlite").toString(), COOKIE_SQLITE
        )
        val manager = webkit.webkit_user_content_manager_new()
        connect(manager, "script-message-received::$PORTAL_CHANNEL", PointerSignal { _, value, _ -> onMessage(value) })
        check(webkit.webkit_user_content_manager_register_script_message_handler(manager, PORTAL_CHANNEL) != 0)
        val script = webkit.webkit_user_script_new(script(), TOP_FRAME, DOCUMENT_START, null, null)
        webkit.webkit_user_content_manager_add_script(manager, script)
        webkit.webkit_user_script_unref(script)
        browser = gobject.g_object_new(
            webkit.webkit_web_view_get_type(), "web-context", context, "user-content-manager", manager, null
        )
        val settings = webkit.webkit_web_view_get_settings(browser)
        webkit.webkit_settings_set_allow_file_access_from_file_urls(settings, 0)
        webkit.webkit_settings_set_allow_universal_access_from_file_urls(settings, 0)
        webkit.webkit_settings_set_javascript_can_open_windows_automatically(settings, 0)
        webkit.webkit_settings_set_enable_developer_extras(settings, 0)
        connect(context, "download-started", PointerSignal { _, download, _ -> webkit.webkit_download_cancel(download) })
        connect(browser, "permission-request", RequestSignal { _, request, _ -> webkit.webkit_permission_request_deny(request); 1 })
        connect(browser, "run-file-chooser", RequestSignal { _, request, _ -> webkit.webkit_file_chooser_request_cancel(request); 1 })
        connect(browser, "decide-policy", DecisionSignal { _, decision, type, _ ->
            val deny = when (type) {
                NAVIGATION -> {
                    val request = webkit.webkit_navigation_action_get_request(
                        webkit.webkit_navigation_policy_decision_get_navigation_action(decision)
                    )
                    !policy.permitsNavigation(webkit.webkit_uri_request_get_uri(request).orEmpty())
                }
                NEW_WINDOW -> true
                RESPONSE -> webkit.webkit_response_policy_decision_is_mime_type_supported(decision) == 0
                else -> true
            }
            if (deny) {
                webkit.webkit_policy_decision_ignore(decision)
                1
            } else 0
        })
        connect(browser, "load-changed", LoadSignal { _, event, _ ->
            if (event == DOCUMENT_FINISHED) publishUid()
        })
        connect(browser, "load-failed", FailureSignal { _, _, _, _, _ ->
            gtk.gtk_label_set_text(status, "Could not load this page. Retry to return to the portal.")
            0
        })
        val window = gtk.gtk_window_new(0)
        val title = if (local) "E-Menu [LOCAL] - Web app" else "E-Menu - Web app"
        gtk.gtk_window_set_title(window, title)
        gtk.gtk_window_set_default_size(window, 1024, 800)
        connect(window, "destroy", VoidSignal { _, _ -> gtk.gtk_main_quit() })
        val column = gtk.gtk_box_new(1, 0)
        val bar = gtk.gtk_box_new(0, 8)
        status = gtk.gtk_label_new("E-Menu Portal")
        val retry = gtk.gtk_button_new_with_label("Home / Retry")
        connect(retry, "clicked", VoidSignal { _, _ ->
            gtk.gtk_label_set_text(status, "E-Menu Portal")
            webkit.webkit_web_view_load_uri(browser, policy.home.toString())
        })
        gtk.gtk_box_pack_start(bar, retry, 0, 0, 8)
        gtk.gtk_box_pack_start(bar, status, 0, 0, 0)
        gtk.gtk_box_pack_start(column, bar, 0, 1, 4)
        gtk.gtk_box_pack_start(column, browser, 1, 1, 0)
        gtk.gtk_container_add(window, column)
        val timer = TimerCallback {
            var close = inputClosed.get()
            while (true) {
                val command = commands.poll() ?: break
                when (command.readText("action")) {
                    "close" -> close = true
                    "uid" -> {
                        uid = command.readText("uid").orEmpty().takeIf { it.matches(DEVICE_ID) }.orEmpty()
                        publishUid()
                    }
                    "declined" -> gtk.gtk_label_set_text(
                        status, "Menu unavailable. Check device access for this branch and try again."
                    )
                }
            }
            if (close) { gtk.gtk_main_quit(); 0 } else 1
        }
        callbacks.add(timer)
        glib.g_timeout_add(100, timer, null)
        gtk.gtk_widget_show_all(window)
        gtk.gtk_window_present(window)
        gtk.gtk_widget_grab_focus(browser)
        webkit.webkit_web_view_load_uri(browser, policy.home.toString())
        sendPortalEvent("visible")
        gtk.gtk_main()
        sendPortalEvent("closed")
    }

    private fun publishUid() {
        if (!policy.isBridgeOrigin(webkit.webkit_web_view_get_uri(browser).orEmpty())) return
        val detail = buildJsonObject { put("nonce", nonce); put("uid", uid) }
        webkit.webkit_web_view_run_javascript(
            browser, "window.dispatchEvent(new CustomEvent('e-menu-device-id',{detail:$detail}));", null, null, null
        )
    }

    private fun onMessage(result: Pointer) {
        val target = webkit.webkit_web_view_get_uri(browser).orEmpty()
        if (!policy.isBridgeOrigin(target)) return
        val value = webkit.webkit_javascript_result_get_js_value(result)
        if (js.jsc_value_is_string(value) == 0) return
        val raw = js.jsc_value_to_string(value) ?: return
        val obj = try { readPortalMessage(raw.getString(0, "UTF-8")) } finally { glib.g_free(raw) } ?: return
        if (obj.readText("nonce") != nonce) return
        when (obj.readText("action")) {
            "ready" -> publishUid()
            "enter" -> {
                val branch = policy.requestedBranch(target, obj.readText("company").orEmpty(),
                    obj.readText("branch").orEmpty()) ?: return
                sendPortalEvent("enter", branch)
            }
            "records" -> if (!local) {
                val branch = obj.readText("branch").orEmpty()
                if (branch.matches(RECORD_BRANCH)) sendPortalEvent("records", recordBranch = branch)
            }
        }
    }

    private fun script(): String {
        val origin = JsonPrimitive(policy.origin)
        val key = JsonPrimitive(nonce)
        return """
            (() => {
              if (window !== window.top || location.origin !== $origin) return;
              const nonce = $key;
              const handler = window.webkit.messageHandlers.$PORTAL_CHANNEL;
              const send = (action, data) => handler.postMessage(JSON.stringify({action, nonce, ...data}));
              let uid = "";
              let expires = 0;
              document.addEventListener("click", (e) => {
                if (e.isTrusted && e.target instanceof Element &&
                    e.target.closest('button[aria-label="Enter device mode"]')) expires = performance.now() + 30000;
              }, true);
              document.addEventListener("submit", (e) => {
                if (e.isTrusted && e.target instanceof Element &&
                    e.target.closest('[aria-labelledby="kr-title"]')) expires = performance.now() + 30000;
              }, true);
              window.addEventListener("e-menu-device-id", (e) => {
                if (e.detail?.nonce === nonce) uid = e.detail.uid;
              });
              const bridge = Object.freeze({
                isEmbedded: () => true,
                getDeviceUid: () => uid,
                enterKioskMode: (company, branch) => {
                  if (!expires || performance.now() > expires ||
                      typeof company !== "string" || typeof branch !== "string" ||
                      company.length > 120 || branch.length > 120) return;
                  expires = 0;
                  send("enter", {company, branch});
                },
                openRecordsInBrowser: (branch) => {
                  if (typeof branch === "string" && branch.length <= 120 &&
                      navigator.userActivation?.isActive) send("records", {branch});
                }
              });
              Object.defineProperty(window, "AndroidKiosk", {value: bridge});
              send("ready", {});
            })();
        """.trimIndent()
    }
}

internal val DEVICE_ID = Regex("[a-zA-Z0-9_-]{1,128}")
internal val RECORD_BRANCH = Regex("branch-[a-z0-9-]{1,113}")
