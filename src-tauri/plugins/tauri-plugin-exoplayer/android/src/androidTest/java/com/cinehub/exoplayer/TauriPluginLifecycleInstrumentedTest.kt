package com.cinehub.exoplayer

import android.app.Activity
import android.content.Intent
import android.webkit.WebView
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import app.tauri.AppPlugin
import app.tauri.plugin.Plugin
import app.tauri.plugin.PluginManager
import java.lang.ref.WeakReference
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TauriPluginLifecycleInstrumentedTest {
    private class ActivityAwareProbePlugin(activity: Activity) : Plugin(activity) {
        private var webViewReference: WeakReference<WebView>? = null
        var loadCount = 0
            private set
        var destroyCount = 0
            private set

        override fun load(webView: WebView) {
            loadCount += 1
            webViewReference = WeakReference(webView)
        }

        override fun onWebViewDestroyed(webView: WebView) {
            if (webViewReference?.get() === webView) {
                webViewReference = null
                destroyCount += 1
            }
            super.onWebViewDestroyed(webView)
        }

        fun currentHostForTest(): Activity? = currentActivity()

        fun currentWebViewForTest(): WebView? = webViewReference?.get()
    }

    @Test
    fun existingPluginHandleReloadsForReplacementWebViewAndCurrentActivity() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val scenario = ActivityScenario.launch<TauriPluginLifecycleTestHostActivity>(
            Intent(context, TauriPluginLifecycleTestHostActivity::class.java)
        )
        val pluginName = "cinehub-lifecycle-probe-${UUID.randomUUID()}"
        val pluginReference = arrayOfNulls<ActivityAwareProbePlugin>(1)
        val oldWebViewReference = arrayOfNulls<WebView>(1)
        val replacementWebViewReference = arrayOfNulls<WebView>(1)

        try {
            scenario.onActivity { activity ->
                val plugin = ActivityAwareProbePlugin(activity)
                pluginReference[0] = plugin
                oldWebViewReference[0] = WebView(activity)
                PluginManager.load(null, pluginName, plugin, "{}")
                PluginManager.onWebViewCreated(requireNotNull(oldWebViewReference[0]))

                assertEquals(1, plugin.loadCount)
                assertSame(activity, plugin.currentHostForTest())
                assertSame(oldWebViewReference[0], plugin.currentWebViewForTest())
            }

            val oldWebView = requireNotNull(oldWebViewReference[0])
            // Exercise PluginHandle's identity fallback when Wry presents a new WebView
            // before the old weak reference has been explicitly retired by lifecycle callbacks.
            scenario.recreate()
            scenario.onActivity { replacementActivity ->
                val replacementWebView = WebView(replacementActivity)
                replacementWebViewReference[0] = replacementWebView
                PluginManager.onWebViewCreated(replacementWebView)
                // A late destroy notification for the previous identity must not clear the new binding.
                PluginManager.onWebViewDestroyed(oldWebView)
                oldWebView.destroy()

                val plugin = requireNotNull(pluginReference[0])
                assertEquals(
                    "The same process-wide Plugin instance must load the replacement WebView",
                    2,
                    plugin.loadCount
                )
                assertEquals(1, plugin.destroyCount)
                assertSame(
                    "Plugin base Activity access must resolve the resumed Tauri host",
                    replacementActivity,
                    plugin.currentHostForTest()
                )
                assertSame(replacementWebView, plugin.currentWebViewForTest())
            }
        } finally {
            replacementWebViewReference[0]?.let { replacement ->
                instrumentation.runOnMainSync {
                    PluginManager.onWebViewDestroyed(replacement)
                    replacement.destroy()
                }
            }
            scenario.close()
        }
    }

    @Test
    fun replacementWebViewContextPublishesHostBeforePluginManagerOnCreate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val initialScenario = ActivityScenario.launch<TauriPluginLifecycleTestHostActivity>(
            Intent(context, TauriPluginLifecycleTestHostActivity::class.java)
        )
        val pluginName = "cinehub-webview-first-${UUID.randomUUID()}"
        val pluginReference = arrayOfNulls<ActivityAwareProbePlugin>(1)
        val oldWebViewReference = arrayOfNulls<WebView>(1)

        try {
            initialScenario.onActivity { activity ->
                val plugin = ActivityAwareProbePlugin(activity)
                pluginReference[0] = plugin
                oldWebViewReference[0] = WebView(activity)
                PluginManager.load(null, pluginName, plugin, "{}")
                PluginManager.onWebViewCreated(requireNotNull(oldWebViewReference[0]))
            }
        } finally {
            initialScenario.close()
        }

        val replacementScenario = ActivityScenario.launch<TauriPluginWebViewFirstTestActivity>(
            Intent(context, TauriPluginWebViewFirstTestActivity::class.java)
        )
        val replacementWebViewReference = arrayOfNulls<WebView>(1)
        try {
            replacementScenario.onActivity { replacementActivity ->
                val replacementWebView = WebView(replacementActivity)
                replacementWebViewReference[0] = replacementWebView

                // This happens before TauriActivity.onCreate() would call PluginManager.onCreate().
                PluginManager.onWebViewCreated(replacementWebView)

                val plugin = requireNotNull(pluginReference[0])
                assertSame(
                    "PluginManager must identify the new host from the supplied WebView context",
                    replacementActivity,
                    plugin.currentHostForTest()
                )
                assertSame(replacementWebView, plugin.currentWebViewForTest())
                assertEquals(2, plugin.loadCount)
            }
        } finally {
            replacementWebViewReference[0]?.let { replacement ->
                instrumentation.runOnMainSync {
                    PluginManager.onWebViewDestroyed(replacement)
                    replacement.destroy()
                }
            }
            oldWebViewReference[0]?.let { oldWebView ->
                instrumentation.runOnMainSync { oldWebView.destroy() }
            }
            replacementScenario.close()
        }
    }

    @Test
    fun exoPlayerPluginBindsTheExactReplacementWebViewAfterActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val scenario = ActivityScenario.launch<TauriPluginLifecycleTestHostActivity>(
            Intent(context, TauriPluginLifecycleTestHostActivity::class.java)
        )
        val pluginName = "cinehub-exoplayer-lifecycle-${UUID.randomUUID()}"
        val pluginReference = arrayOfNulls<ExoPlayerPlugin>(1)
        val oldWebViewReference = arrayOfNulls<WebView>(1)
        val replacementWebViewReference = arrayOfNulls<WebView>(1)

        fun weakTarget(instance: Any, fieldName: String): Any? {
            val field = instance.javaClass.getDeclaredField(fieldName)
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            return (field.get(instance) as? WeakReference<Any>)?.get()
        }

        try {
            scenario.onActivity { activity ->
                val plugin = ExoPlayerPlugin(activity)
                pluginReference[0] = plugin
                oldWebViewReference[0] = WebView(activity)
                PluginManager.load(
                    requireNotNull(oldWebViewReference[0]),
                    pluginName,
                    plugin,
                    "{}"
                )
                assertSame(activity, weakTarget(plugin, "hostActivityReference"))
                assertSame(oldWebViewReference[0], weakTarget(plugin, "diagnosticWebViewReference"))
            }

            scenario.recreate()
            scenario.onActivity { replacementActivity ->
                val replacementWebView = WebView(replacementActivity)
                replacementWebViewReference[0] = replacementWebView
                PluginManager.onWebViewCreated(replacementWebView)

                val plugin = requireNotNull(pluginReference[0])
                assertSame(
                    "ExoPlayerPlugin must bind the exact WebView supplied by Tauri",
                    replacementWebView,
                    weakTarget(plugin, "diagnosticWebViewReference")
                )
                assertSame(
                    "ExoPlayerPlugin must use the new Tauri host Activity",
                    replacementActivity,
                    weakTarget(plugin, "hostActivityReference")
                )
            }
        } finally {
            replacementWebViewReference[0]?.let { replacement ->
                instrumentation.runOnMainSync {
                    PluginManager.onWebViewDestroyed(replacement)
                    replacement.destroy()
                }
            }
            scenario.close()
        }
    }

    @Test
    fun appPluginReattachesItsWebViewAndBackDispatcherAfterActivityRecreation() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val scenario = ActivityScenario.launch<TauriPluginLifecycleTestHostActivity>(
            Intent(context, TauriPluginLifecycleTestHostActivity::class.java)
        )
        val pluginName = "cinehub-app-plugin-lifecycle-${UUID.randomUUID()}"
        val pluginReference = arrayOfNulls<AppPlugin>(1)
        val oldWebViewReference = arrayOfNulls<WebView>(1)
        val replacementWebViewReference = arrayOfNulls<WebView>(1)

        fun weakTarget(instance: Any, fieldName: String): Any? {
            val field = instance.javaClass.getDeclaredField(fieldName)
            field.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            return (field.get(instance) as? WeakReference<Any>)?.get()
        }

        try {
            scenario.onActivity { activity ->
                val plugin = AppPlugin(activity)
                pluginReference[0] = plugin
                oldWebViewReference[0] = WebView(activity)
                PluginManager.load(
                    requireNotNull(oldWebViewReference[0]),
                    pluginName,
                    plugin,
                    "{}"
                )
                PluginManager.onResume(activity)
                assertSame(activity, weakTarget(plugin, "resumedActivityReference"))
                assertSame(oldWebViewReference[0], weakTarget(plugin, "webViewReference"))
            }

            val oldWebView = requireNotNull(oldWebViewReference[0])
            instrumentation.runOnMainSync {
                PluginManager.onWebViewDestroyed(oldWebView)
                oldWebView.destroy()
            }

            scenario.recreate()
            scenario.onActivity { replacementActivity ->
                val replacementWebView = WebView(replacementActivity)
                replacementWebViewReference[0] = replacementWebView
                PluginManager.onWebViewCreated(replacementWebView)

                val plugin = requireNotNull(pluginReference[0])
                assertSame(
                    "AppPlugin must move its Back callback to the recreated host Activity",
                    replacementActivity,
                    weakTarget(plugin, "resumedActivityReference")
                )
                assertSame(
                    "AppPlugin must stop retaining the destroyed WebView",
                    replacementWebView,
                    weakTarget(plugin, "webViewReference")
                )
            }
        } finally {
            replacementWebViewReference[0]?.let { replacement ->
                instrumentation.runOnMainSync {
                    PluginManager.onWebViewDestroyed(replacement)
                    replacement.destroy()
                }
            }
            scenario.close()
        }
    }
}
