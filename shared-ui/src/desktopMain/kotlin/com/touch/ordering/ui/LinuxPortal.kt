package com.touch.ordering.ui

import com.sun.jna.Callback
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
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
    fun gtk_widget_destroy(widget: Pointer)
    fun gtk_message_dialog_new(parent: Pointer, flags: Int, type: Int, buttons: Int,
                               format: String, vararg arguments: Any?): Pointer
    fun gtk_message_dialog_format_secondary_text(dialog: Pointer, format: String, vararg arguments: Any?)
    fun gtk_dialog_add_button(dialog: Pointer, label: String, response: Int): Pointer
    fun gtk_dialog_set_default_response(dialog: Pointer, response: Int)
    fun gtk_button_set_use_underline(button: Pointer, setting: Int)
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
    fun webkit_user_content_manager_register_script_message_handler_in_world(
        manager: Pointer, name: String, world: String
    ): Int
    fun webkit_user_content_manager_add_script(manager: Pointer, script: Pointer)
    fun webkit_user_script_new(script: String, frames: Int, whenToInject: Int,
                               allow: Pointer?, block: Pointer?): Pointer
    fun webkit_user_script_new_for_world(script: String, frames: Int, whenToInject: Int,
                                         world: String, allow: Pointer?, block: Pointer?): Pointer
    fun webkit_user_script_unref(script: Pointer)
    fun webkit_web_context_new_ephemeral(): Pointer
    fun webkit_web_context_is_ephemeral(context: Pointer): Int
    fun webkit_web_context_set_sandbox_enabled(context: Pointer, enabled: Int)
    fun webkit_web_context_get_sandbox_enabled(context: Pointer): Int
    fun webkit_web_view_get_type(): NativeLong
    fun webkit_web_view_get_uri(view: Pointer): String?
    fun webkit_web_view_load_uri(view: Pointer, uri: String)
    fun webkit_web_view_evaluate_javascript(view: Pointer, script: String, length: NativeLong,
                                           world: String?, source: String?, cancellable: Pointer?,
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
private const val DOCUMENT_LOADING = 0
private const val DOCUMENT_FINISHED = 3
private const val TOP_FRAME = 1
private const val DOCUMENT_START = 0
private const val DIALOG_MODAL_AND_DESTROY_WITH_PARENT = 3
private const val GTK_MESSAGE_QUESTION = 2
private const val GTK_BUTTONS_NONE = 0
private const val GTK_RESPONSE_ACCEPT = -3
private const val GTK_RESPONSE_CANCEL = -6
private const val PORTAL_CHANNEL = "emenu"
private const val PORTAL_WORLD = "e-menu-desktop-isolated"
private class PortalSandboxUnavailable : Exception()
internal const val PORTAL_WORKER_ARG = "--embedded-portal"

internal fun JsonObject.readText(key: String): String? = (this[key] as? JsonPrimitive)
    ?.takeIf { it.isString }?.content

internal fun readPortalMessage(text: String?): JsonObject? = text?.takeIf { it.length in 1..2048 }?.let {
    runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull()
}

private fun sendPortalEvent(action: String, pending: PortalConsent.Request? = null,
                            recordBranch: String? = null, problem: String? = null) {
    println(buildJsonObject {
        put("action", action)
        if (pending != null) {
            put("requestId", pending.id)
            put("company", pending.branch.companyId)
            put("branch", pending.branch.branchId)
        }
        if (recordBranch != null) put("branch", recordBranch)
        if (problem != null) put("problem", problem)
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
        LinuxPortal(policy, localPort != null, commandQueue, inputClosed).run()
    } catch (_: PortalSandboxUnavailable) {
        sendPortalEvent("unavailable", problem = "sandbox")
    } catch (_: LinkageError) {
        sendPortalEvent("unavailable")
    } catch (_: Exception) {
        sendPortalEvent("unavailable")
    }
}

private class LinuxPortal(
    private val policy: DesktopPortalPolicy,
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
    private val consent = PortalConsent(policy)
    private lateinit var browser: Pointer
    private lateinit var window: Pointer
    private lateinit var status: Pointer
    private var confirmation: Pointer? = null
    private var failedRenderer = false
    private var loadGeneration = 0L
    private var initialLoadFinished = false
    private var initialLoadFailed = false
    private var portalReady = false
    private var uid = ""

    private fun connect(target: Pointer, signal: String, callback: Callback) {
        callbacks.add(callback)
        check(gobject.g_signal_connect_data(target, signal, callback, null, null, 0).toLong() != 0L)
    }

    fun run() {
        check(gtk.gtk_init_check(null, null) != 0)
        // Staff credentials never survive closing this portal, whether we return from the menu,
        // lose enrollment or restart the app. DeviceStore belongs to the separate native session.
        val context = webkit.webkit_web_context_new_ephemeral()
        check(webkit.webkit_web_context_is_ephemeral(context) != 0)
        if (System.getenv("WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS") != null ||
            System.getenv("WEBKIT_ENABLE_DEBUG_PERMISSIONS_IN_SANDBOX") != null ||
            System.getenv("WEBKIT_FORCE_SANDBOX")?.let { it != "1" } == true) {
            throw PortalSandboxUnavailable()
        }
        webkit.webkit_web_context_set_sandbox_enabled(context, 1)
        if (webkit.webkit_web_context_get_sandbox_enabled(context) == 0) throw PortalSandboxUnavailable()
        if (local) System.err.println("Ephemeral portal context; WebKit renderer sandbox enabled")
        val manager = webkit.webkit_user_content_manager_new()
        connect(manager, "script-message-received::$PORTAL_CHANNEL", PointerSignal { _, value, _ -> onMessage(value) })
        check(webkit.webkit_user_content_manager_register_script_message_handler_in_world(
            manager, PORTAL_CHANNEL, PORTAL_WORLD
        ) != 0)
        val pageBridge = webkit.webkit_user_script_new(pageScript(), TOP_FRAME, DOCUMENT_START, null, null)
        val relay = webkit.webkit_user_script_new_for_world(
            relayScript(), TOP_FRAME, DOCUMENT_START, PORTAL_WORLD, null, null
        )
        listOf(pageBridge, relay).forEach {
            webkit.webkit_user_content_manager_add_script(manager, it)
            webkit.webkit_user_script_unref(it)
        }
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
        listOf("button-press-event", "key-press-event").forEach { signal ->
            connect(browser, signal, RequestSignal { _, _, _ ->
                consent.recordLocalWebGesture(location())
                0
            })
        }
        connect(browser, "notify::uri", PointerSignal { _, _, _ ->
            if (consent.pending != null && !consent.isCurrent(location())) cancelConsent()
        })
        connect(browser, "load-changed", LoadSignal { _, event, _ ->
            if (event == DOCUMENT_LOADING) {
                cancelConsent()
                loadGeneration++
                initialLoadFinished = false
                initialLoadFailed = false
            }
            if (event == DOCUMENT_FINISHED) {
                initialLoadFinished = !initialLoadFailed
                publishUid()
                confirmRenderedPortal()
            }
        })
        connect(browser, "web-process-terminated", LoadSignal { _, _, _ ->
            failedRenderer = true
            sendPortalEvent("unavailable", problem = "renderer")
            gtk.gtk_main_quit()
        })
        connect(browser, "load-failed", FailureSignal { _, _, _, _, _ ->
            initialLoadFailed = true
            gtk.gtk_label_set_text(status, "Could not load this page. Retry to return to the portal.")
            0
        })
        window = gtk.gtk_window_new(0)
        val title = if (local) "E-Menu [LOCAL] - Web app" else "E-Menu - Web app"
        gtk.gtk_window_set_title(window, title)
        gtk.gtk_window_set_default_size(window, 1024, 800)
        connect(window, "destroy", VoidSignal { _, _ -> gtk.gtk_main_quit() })
        val column = gtk.gtk_box_new(1, 0)
        val bar = gtk.gtk_box_new(0, 8)
        status = gtk.gtk_label_new("E-Menu Portal")
        val retry = gtk.gtk_button_new_with_label("Home / Retry")
        connect(retry, "clicked", VoidSignal { _, _ ->
            cancelConsent()
            gtk.gtk_label_set_text(status, "E-Menu Portal")
            webkit.webkit_web_view_load_uri(browser, policy.home.toString())
        })
        gtk.gtk_box_pack_start(bar, retry, 0, 0, 8)
        gtk.gtk_box_pack_start(bar, status, 0, 0, 0)
        gtk.gtk_box_pack_start(column, bar, 0, 1, 4)
        gtk.gtk_box_pack_start(column, browser, 1, 1, 0)
        gtk.gtk_container_add(window, column)
        val timer = TimerCallback {
            if (consent.pending != null && !consent.isCurrent(location())) cancelConsent()
            var close = inputClosed.get()
            while (true) {
                val command = commands.poll() ?: break
                when (command.readText("action")) {
                    "close" -> close = true
                    "uid" -> {
                        uid = command.readText("uid").orEmpty().takeIf { it.matches(DEVICE_ID) }.orEmpty()
                        publishUid()
                    }
                    "declined" -> if (command.readText("requestId") == consent.pending?.id) {
                        cancelConsent()
                        gtk.gtk_label_set_text(status,
                            "Menu unavailable. Check device access for this branch and try again.")
                    }
                    "confirm" -> command.readText("requestId")?.let { id ->
                        consent.verifiedRequest(id, location())?.let(::showNativeConfirmation)
                    }
                    "verified-approval" -> command.readText("requestId")?.let { id ->
                        consent.verifiedApproval(id, location())?.let { request ->
                            sendPortalEvent("ready-to-enter", request)
                        }
                    }
                }
            }
            if (close) { gtk.gtk_main_quit(); 0 } else 1
        }
        callbacks.add(timer)
        glib.g_timeout_add(100, timer, null)
        gtk.gtk_widget_show_all(window)
        gtk.gtk_window_present(window)
        gtk.gtk_widget_grab_focus(browser)
        sendPortalEvent("visible")
        webkit.webkit_web_view_load_uri(browser, policy.home.toString())
        gtk.gtk_main()
        if (!failedRenderer) sendPortalEvent("closed")
    }

    private fun location(): String = webkit.webkit_web_view_get_uri(browser).orEmpty()

    private fun confirmRenderedPortal() {
        // A frame can be visible before any renderer exists, and FINISHED also follows a failed
        // load. Ask the isolated top frame of the successful navigation to acknowledge execution.
        if (portalReady || failedRenderer || initialLoadFailed || !initialLoadFinished ||
            !policy.isBridgeOrigin(location())) return
        val origin = JsonPrimitive(policy.origin)
        val message = JsonPrimitive(buildJsonObject {
            put("action", "renderer-ready")
            put("generation", loadGeneration.toString())
        }.toString())
        val code = """
            if (window === window.top && location.origin === $origin) {
              window.webkit.messageHandlers.$PORTAL_CHANNEL.postMessage($message);
            }
        """.trimIndent()
        webkit.webkit_web_view_evaluate_javascript(
            browser, code, NativeLong(-1), PORTAL_WORLD, null, null, null, null
        )
    }

    private fun cancelConsent() {
        val dismissed = consent.invalidate()
        val dialog = confirmation
        confirmation = null
        if (dialog != null) gtk.gtk_widget_destroy(dialog)
        if (dismissed != null) sendPortalEvent("cancelled", dismissed)
    }

    private fun showNativeConfirmation(request: PortalConsent.Request) {
        check(confirmation == null)
        val dialog = gtk.gtk_message_dialog_new(
            window, DIALOG_MODAL_AND_DESTROY_WITH_PARENT, GTK_MESSAGE_QUESTION, GTK_BUTTONS_NONE,
            "%s", "Enter menu mode?"
        )
        confirmation = dialog
        val title = if (local) "E-Menu [LOCAL] - Confirm menu mode" else "E-Menu - Confirm menu mode"
        gtk.gtk_window_set_title(dialog, title)
        gtk.gtk_message_dialog_format_secondary_text(dialog, "%s",
            "Use this device to take orders for ${request.branch.branchId} (${request.branch.companyId}). " +
                "The current web sign-in will close.")
        val cancel = gtk.gtk_dialog_add_button(dialog, "Stay in web app", GTK_RESPONSE_CANCEL)
        val accept = gtk.gtk_dialog_add_button(dialog, "_Enter menu mode", GTK_RESPONSE_ACCEPT)
        gtk.gtk_button_set_use_underline(accept, 1)
        gtk.gtk_dialog_set_default_response(dialog, GTK_RESPONSE_CANCEL)
        connect(dialog, "response", LoadSignal { _, response, _ ->
            if (confirmation == dialog) {
                confirmation = null
                gtk.gtk_widget_destroy(dialog)
                val approved = if (response == GTK_RESPONSE_ACCEPT) {
                    consent.nativeApproved(request.id, location())
                } else null
                if (approved != null) sendPortalEvent("approved", approved)
                else cancelConsent()
            }
        })
        gtk.gtk_widget_show_all(dialog)
        gtk.gtk_widget_grab_focus(cancel)
        gtk.gtk_window_present(dialog)
    }

    private fun publishUid() {
        if (!policy.isBridgeOrigin(location())) return
        val origin = JsonPrimitive(policy.origin)
        val value = JsonPrimitive(uid)
        // Recheck in the main frame itself when the asynchronous evaluation runs. Only the public
        // device ID crosses into the DOM. No request, confirmation or capability ever does.
        val code = """
            if (window === window.top && location.origin === $origin) {
              document.dispatchEvent(new CustomEvent("e-menu-device-id", {detail:$value}));
            }
        """.trimIndent()
        webkit.webkit_web_view_evaluate_javascript(
            browser, code, NativeLong(-1), PORTAL_WORLD, null, null, null, null
        )
    }

    private fun onMessage(result: Pointer) {
        val target = location()
        if (!policy.isBridgeOrigin(target)) return
        val value = webkit.webkit_javascript_result_get_js_value(result)
        if (js.jsc_value_is_string(value) == 0) return
        val raw = js.jsc_value_to_string(value) ?: return
        val obj = try { readPortalMessage(raw.getString(0, "UTF-8")) } finally { glib.g_free(raw) } ?: return
        when (obj.readText("action")) {
            "ready" -> publishUid()
            "renderer-ready" -> if (!portalReady && !failedRenderer && !initialLoadFailed &&
                initialLoadFinished && obj.readText("generation") == loadGeneration.toString()) {
                portalReady = true
                sendPortalEvent("ready")
            }
            "request" -> if (portalReady) {
                val pending = consent.propose(target, obj.readText("company").orEmpty(),
                    obj.readText("branch").orEmpty()) ?: return
                sendPortalEvent("request", pending)
            }
            "records" -> if (portalReady && !local && consent.consumeLocalWebGesture(target)) {
                val branch = obj.readText("branch").orEmpty()
                if (branch.matches(RECORD_BRANCH)) sendPortalEvent("records", recordBranch = branch)
            }
        }
    }

    private fun pageScript(): String {
        val origin = JsonPrimitive(policy.origin)
        return """
            (() => {
              if (window !== window.top || location.origin !== $origin) return;
              const send = (action, data) => document.dispatchEvent(new CustomEvent(
                "e-menu-portal-request", {detail:JSON.stringify({action, ...data})}
              ));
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
              document.addEventListener("e-menu-device-id", (e) => {
                if (typeof e.detail === "string" && /^[a-zA-Z0-9_-]{0,128}$/.test(e.detail)) uid = e.detail;
              });
              const bridge = Object.freeze({
                isEmbedded: () => true,
                getDeviceUid: () => uid,
                enterKioskMode: (company, branch) => {
                  if (!expires || performance.now() > expires ||
                      typeof company !== "string" || typeof branch !== "string" ||
                      company.length > 120 || branch.length > 120) return;
                  expires = 0;
                  send("request", {company, branch});
                },
                openRecordsInBrowser: (branch) => {
                  if (typeof branch === "string" && branch.length <= 120 &&
                      navigator.userActivation?.isActive) send("records", {branch});
                }
              });
              Object.defineProperty(window, "AndroidKiosk", {value: bridge});
            })();
        """.trimIndent()
    }

    private fun relayScript(): String {
        val origin = JsonPrimitive(policy.origin)
        return """
            (() => {
              if (window !== window.top || location.origin !== $origin) return;
              const handler = window.webkit.messageHandlers.$PORTAL_CHANNEL;
              document.addEventListener("e-menu-portal-request", (event) => {
                if (typeof event.detail !== "string" || event.detail.length > 512) return;
                let message;
                try { message = JSON.parse(event.detail); } catch { return; }
                if (message?.action === "request" || message?.action === "records") {
                  handler.postMessage(event.detail);
                }
              });
              handler.postMessage('{"action":"ready"}');
            })();
        """.trimIndent()
    }
}

internal val DEVICE_ID = Regex("[a-zA-Z0-9_-]{1,128}")
internal val RECORD_BRANCH = Regex("branch-[a-z0-9-]{1,113}")
