import importlib.util
import tempfile
import unittest
from pathlib import Path


SCRIPT_PATH = (
    Path(__file__).resolve().parents[2]
    / ".github"
    / "scripts"
    / "patch-tauri-android-lifecycle.py"
)
SPEC = importlib.util.spec_from_file_location(
    "tauri_android_lifecycle_patch", SCRIPT_PATH
)
if SPEC is None or SPEC.loader is None:
    raise RuntimeError("Não foi possível carregar o patch Android do Tauri")
PATCH = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(PATCH)


PLUGIN_SOURCE = """package app.tauri.plugin

import android.app.Activity
import android.webkit.WebView
import java.util.*

abstract class Plugin(private val activity: Activity) {
  var handle: PluginHandle? = null
  private val listeners: MutableMap<String, MutableList<Channel>> = mutableMapOf()

  open fun load(webView: WebView) {}

  fun jsonMapper(): ObjectMapper {
    return handle!!.jsonMapper
  }
}
"""


PLUGIN_MANAGER_SOURCE = """package app.tauri.plugin

import android.content.res.Configuration
import android.content.Context
import android.content.Intent
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity

object PluginManager {
  private val plugins: HashMap<String, PluginHandle> = HashMap()
  var activity: AppCompatActivity? = null

  fun onCreate(activity: AppCompatActivity) {
    launchers[activity] = registerResultLaunchers(activity)
    if (this.activity == null) {
      this.activity = activity
    }
  }

  fun onResume(activity: AppCompatActivity) {
    for (plugin in plugins.values) {
      plugin.instance.triggerOnResume(activity)
    }
  }

  @JniMethod
  fun onWebViewCreated(webView: WebView) {
    for ((_, plugin) in plugins) {
      if (!plugin.loaded) {
        plugin.load(webView)
      }
    }
  }

  @JniMethod
  fun load(webView: WebView?, name: String, plugin: Plugin, config: String) {
    val handle = PluginHandle(this, name, plugin, config, jsonMapper)
    plugins[name] = handle
    if (webView != null) {
      plugin.load(webView)
    }
  }
}
"""


PLUGIN_HANDLE_SOURCE = """package app.tauri.plugin

import android.webkit.WebView
import java.lang.reflect.Method

class PluginHandle(
  private val manager: PluginManager,
  val name: String,
  val instance: Plugin,
  val config: String,
  val jsonMapper: ObjectMapper
) {
  var annotation: TauriPlugin?
  var loaded = false

  fun load(webView: WebView) {
    instance.load(webView)
    loaded = true
  }
}
"""


APP_PLUGIN_SOURCE = """package app.tauri

import android.app.Activity
import android.webkit.WebView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import app.tauri.annotation.Command
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Plugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject

@TauriPlugin
class AppPlugin(private val activity: Activity): Plugin(activity) {
  private val BACK_BUTTON_EVENT = "back-button"

  private var webView: WebView? = null

  override fun load(webView: WebView) {
    this.webView = webView
  }

  init {
    val callback = object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        if (!hasListener(BACK_BUTTON_EVENT)) {
          if (this@AppPlugin.webView?.canGoBack() == true) {
            this@AppPlugin.webView!!.goBack()
          } else {
            this.isEnabled = false
            this@AppPlugin.activity.onBackPressed()
            this.isEnabled = true
          }
        } else {
          val data = JSObject().apply {
            put("canGoBack", this@AppPlugin.webView?.canGoBack() ?: false)
          }
          trigger(BACK_BUTTON_EVENT, data)
        }
      }
    }
    (activity as AppCompatActivity).onBackPressedDispatcher.addCallback(activity, callback)
  }

  @Command
  fun exit(invoke: Invoke) {
    invoke.resolve()
    activity.finishAffinity()
  }
}
"""


class TauriAndroidLifecyclePatchTests(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        self.root = Path(self.temp_dir.name)
        android = self.root / "mobile/android/src/main/java/app/tauri"
        plugin_dir = android / "plugin"
        plugin_dir.mkdir(parents=True)
        (plugin_dir / "Plugin.kt").write_text(PLUGIN_SOURCE, encoding="utf-8")
        (plugin_dir / "PluginManager.kt").write_text(
            PLUGIN_MANAGER_SOURCE, encoding="utf-8"
        )
        (plugin_dir / "PluginHandle.kt").write_text(
            PLUGIN_HANDLE_SOURCE, encoding="utf-8"
        )
        (android / "AppPlugin.kt").write_text(APP_PLUGIN_SOURCE, encoding="utf-8")
        self.android_root = android

    def tearDown(self):
        self.temp_dir.cleanup()

    def create_android_project(self):
        project = self.root / "android-project"
        activity = project / "app/src/main/java/com/cinehub/app/MainActivity.kt"
        activity.parent.mkdir(parents=True, exist_ok=True)
        activity.write_text(
            "package com.cinehub.app\n\n"
            "import android.os.Bundle\n"
            "import androidx.activity.enableEdgeToEdge\n\n"
            "class MainActivity : TauriActivity() {\n"
            "  override fun onCreate(savedInstanceState: Bundle?) {\n"
            "    enableEdgeToEdge()\n"
            "    super.onCreate(savedInstanceState)\n"
            "  }\n"
            "}\n",
            encoding="utf-8",
        )
        return project, activity

    def read(self, relative):
        return (self.android_root / relative).read_text(encoding="utf-8")

    def test_patch_rebinds_plugin_manager_and_app_plugin(self):
        PATCH.apply_patch(self.root)
        plugin = self.read("plugin/Plugin.kt")
        manager = self.read("plugin/PluginManager.kt")
        handle = self.read("plugin/PluginHandle.kt")
        app_plugin = self.read("AppPlugin.kt")

        self.assertIn(
            "initialActivityReference = WeakReference(initialActivity)", plugin
        )
        self.assertIn("isChangingConfigurations", plugin)
        self.assertIn("protected fun currentActivity(): Activity?", plugin)
        self.assertIn("private val activity: Activity", plugin)
        self.assertNotIn("protected val activity: Activity", plugin)
        self.assertIn("open fun onWebViewReplaced()", plugin)
        self.assertIn("open fun onWebViewDestroyed(webView: WebView)", plugin)
        self.assertIn("initialActivityReference.get()?.takeUnless", plugin)
        self.assertIn("this.activity = activity", manager)
        self.assertIn("fun onCreate(activity: AppCompatActivity)", manager)
        self.assertIn("private fun activityFromContext(context: Context)", manager)
        self.assertIn("updateActivityFromWebView(webView)", manager)
        self.assertIn("plugin.load(webView)", manager)
        self.assertIn("fun onWebViewDestroyed(webView: WebView)", manager)
        self.assertIn("if (previousWebView === webView) return", handle)
        self.assertIn("instance.onWebViewDestroyed(previousWebView)", handle)
        self.assertIn("instance.onWebViewReplaced()", handle)
        self.assertIn("resumedActivityReference", app_plugin)
        self.assertIn("override fun onWebViewReplaced()", app_plugin)
        self.assertIn("override fun onWebViewDestroyed(webView: WebView)", app_plugin)
        self.assertIn(
            "(currentActivity() as? AppCompatActivity)?.let(::bindActivity)", app_plugin
        )
        self.assertIn("override fun registerListener(invoke: Invoke)", app_plugin)
        self.assertNotIn("private val activity: Activity", app_plugin)

    def test_app_plugin_upstream_drift_fails_closed(self):
        PATCH.apply_patch(self.root)
        app_plugin_file = self.android_root / "AppPlugin.kt"
        source = app_plugin_file.read_text(encoding="utf-8")
        source = source.replace(
            "private fun updateCallback()",
            "private fun updateCallbackForDrift()",
        )
        app_plugin_file.write_text(source, encoding="utf-8")
        with self.assertRaisesRegex(RuntimeError, "AppPlugin upstream source drifted"):
            PATCH.apply_patch(self.root)

    def test_patch_is_idempotent(self):
        PATCH.apply_patch(self.root)
        before = {
            path: (self.android_root / path).read_bytes()
            for path in (
                "plugin/Plugin.kt",
                "plugin/PluginManager.kt",
                "plugin/PluginHandle.kt",
                "AppPlugin.kt",
            )
        }
        PATCH.apply_patch(self.root)
        after = {path: (self.android_root / path).read_bytes() for path in before}
        self.assertEqual(before, after)

    def test_generated_main_activity_hosts_native_compose_idempotently(self):
        project, activity = self.create_android_project()
        PATCH.patch_generated_main_activity(project, "com.cinehub.app")
        first = activity.read_text(encoding="utf-8")
        self.assertIn("import com.cinehub.exoplayer.ui.CineHubComposeHost", first)
        self.assertIn("setContentView(CineHubComposeHost.create(this))", first)
        self.assertEqual(first.count("CineHubComposeHost.create(this)"), 1)
        PATCH.patch_generated_main_activity(project, "com.cinehub.app")
        self.assertEqual(activity.read_text(encoding="utf-8"), first)

    def test_generated_main_activity_rejects_template_drift(self):
        project, activity = self.create_android_project()
        source = activity.read_text(encoding="utf-8").replace(
            "class MainActivity : TauriActivity() {",
            "class MainActivity : AppCompatActivity() {",
        )
        activity.write_text(source, encoding="utf-8")
        with self.assertRaisesRegex(RuntimeError, "template drifted"):
            PATCH.patch_generated_main_activity(project, "com.cinehub.app")

    def test_android_platform_config_disables_tauri_windows_only_on_android(self):
        import json

        root = Path(__file__).resolve().parents[2]
        android_config = json.loads(
            (root / "src-tauri/tauri.android.conf.json").read_text(encoding="utf-8")
        )
        desktop_config = json.loads(
            (root / "src-tauri/tauri.conf.json").read_text(encoding="utf-8")
        )
        self.assertEqual(android_config["app"]["windows"], [])
        self.assertEqual(
            [window["label"] for window in desktop_config["app"]["windows"]], ["main"]
        )

    def test_upstream_source_drift_fails_closed(self):
        plugin_file = self.android_root / "plugin/Plugin.kt"
        plugin_file.write_text(
            PLUGIN_SOURCE.replace(
                "abstract class Plugin(private val activity: Activity)",
                "abstract class Plugin(private val host: Activity)",
            ),
            encoding="utf-8",
        )
        with self.assertRaisesRegex(
            RuntimeError, "expected exactly one upstream match"
        ):
            PATCH.apply_patch(self.root)


if __name__ == "__main__":
    unittest.main()
