#!/usr/bin/env python3
"""Apply CineHub's reviewed Android lifecycle patch to the locked Tauri crate.

The patch is intentionally pinned to Tauri 2.12.5. It changes only the Android
Kotlin sources in Cargo's registry cache; it never edits Cargo.lock or downloads
anything. A dependency upgrade must update this patch and its regression tests.
"""

from __future__ import annotations

import argparse
import tomllib
from pathlib import Path


SUPPORTED_TAURI_VERSION = "2.12.5"


def replace_once(source: str, old: str, new: str, label: str) -> str:
    if new in source:
        return source
    count = source.count(old)
    if count != 1:
        raise RuntimeError(
            f"{label}: expected exactly one upstream match, found {count}"
        )
    return source.replace(old, new, 1)


def patch_plugin(plugin_file: Path) -> None:
    source = plugin_file.read_text(encoding="utf-8")
    source = replace_once(
        source,
        "import java.util.*\n",
        "import java.util.*\nimport java.lang.ref.WeakReference\n",
        "Plugin WeakReference import",
    )
    source = replace_once(
        source,
        "abstract class Plugin(private val activity: Activity) {\n"
        "  var handle: PluginHandle? = null\n"
        "  private val listeners: MutableMap<String, MutableList<Channel>> = mutableMapOf()\n\n"
        "  open fun load(webView: WebView) {}\n",
        "abstract class Plugin(initialActivity: Activity) {\n"
        "  private val initialActivityReference = WeakReference(initialActivity)\n"
        "  var handle: PluginHandle? = null\n"
        "  private val listeners: MutableMap<String, MutableList<Channel>> = mutableMapOf()\n\n"
        "  /** The PluginManager owns the current host; never retain a destroyed Activity. */\n"
        "  private val activity: Activity\n"
        "    get() = currentActivity()\n"
        '      ?: throw IllegalStateException("No active Activity for plugin " + javaClass.simpleName)\n\n'
        "  protected fun currentActivity(): Activity? =\n"
        "    PluginManager.activity?.takeUnless { it.isFinishing || it.isDestroyed || it.isChangingConfigurations }\n"
        "      ?: initialActivityReference.get()?.takeUnless { it.isFinishing || it.isDestroyed || it.isChangingConfigurations }\n\n"
        "  open fun load(webView: WebView) {}\n\n"
        "  /** Called when a plugin is rebound to a different WebView. */\n"
        "  open fun onWebViewReplaced() {\n"
        "    listeners.clear()\n"
        "  }\n\n"
        "  /** Called before a host WebView is destroyed. */\n"
        "  open fun onWebViewDestroyed(webView: WebView) {\n"
        "    listeners.clear()\n"
        "  }\n",
        "Plugin Activity ownership and WebView retirement API",
    )
    plugin_file.write_text(source, encoding="utf-8")


def patch_plugin_manager(manager_file: Path) -> None:
    source = manager_file.read_text(encoding="utf-8")
    source = replace_once(
        source,
        "import android.content.Intent\n",
        "import android.content.Intent\nimport android.content.ContextWrapper\n",
        "PluginManager ContextWrapper import",
    )
    source = replace_once(
        source,
        "    if (this.activity == null) {\n      this.activity = activity\n    }\n",
        "    this.activity = activity\n",
        "PluginManager current Activity onCreate",
    )
    source = replace_once(
        source,
        "  fun onResume(activity: AppCompatActivity) {\n"
        "    for (plugin in plugins.values) {\n"
        "      plugin.instance.triggerOnResume(activity)\n"
        "    }\n"
        "  }\n",
        "  fun onResume(activity: AppCompatActivity) {\n"
        "    this.activity = activity\n"
        "    for (plugin in plugins.values) {\n"
        "      plugin.instance.triggerOnResume(activity)\n"
        "    }\n"
        "  }\n",
        "PluginManager current Activity onResume",
    )
    source = replace_once(
        source,
        "  @JniMethod\n"
        "  fun onWebViewCreated(webView: WebView) {\n"
        "    for ((_, plugin) in plugins) {\n"
        "      if (!plugin.loaded) {\n"
        "        plugin.load(webView)\n"
        "      }\n"
        "    }\n"
        "  }\n",
        "  private fun activityFromContext(context: Context): AppCompatActivity? {\n"
        "    var current = context\n"
        "    while (true) {\n"
        "      if (current is AppCompatActivity) return current\n"
        "      val wrapper = current as? ContextWrapper ?: return null\n"
        "      val next = wrapper.baseContext\n"
        "      if (next === current) return null\n"
        "      current = next\n"
        "    }\n"
        "  }\n\n"
        "  private fun updateActivityFromWebView(webView: WebView) {\n"
        "    activityFromContext(webView.context)\n"
        "      ?.takeUnless { it.isFinishing || it.isDestroyed || it.isChangingConfigurations }\n"
        "      ?.let { activity = it }\n"
        "  }\n\n"
        "  @JniMethod\n"
        "  fun onWebViewCreated(webView: WebView) {\n"
        "    // WebView context is the earliest reliable identity for a new Wry host.\n"
        "    updateActivityFromWebView(webView)\n"
        "    for (plugin in plugins.values) {\n"
        "      plugin.load(webView)\n"
        "    }\n"
        "  }\n\n"
        "  fun onWebViewDestroyed(webView: WebView) {\n"
        "    for (plugin in plugins.values) {\n"
        "      plugin.onWebViewDestroyed(webView)\n"
        "    }\n"
        "  }\n",
        "PluginManager WebView identity lifecycle",
    )
    source = replace_once(
        source,
        "    if (webView != null) {\n      plugin.load(webView)\n    }\n",
        "    if (webView != null) {\n"
        "      updateActivityFromWebView(webView)\n"
        "      handle.load(webView)\n"
        "    }\n",
        "PluginManager initial PluginHandle load",
    )
    manager_file.write_text(source, encoding="utf-8")


def patch_plugin_handle(handle_file: Path) -> None:
    source = handle_file.read_text(encoding="utf-8")
    source = replace_once(
        source,
        "import java.lang.reflect.Method\n",
        "import java.lang.reflect.Method\nimport java.lang.ref.WeakReference\n",
        "PluginHandle WeakReference import",
    )
    source = replace_once(
        source,
        "  var annotation: TauriPlugin?\n  var loaded = false\n",
        "  var annotation: TauriPlugin?\n"
        "  var loaded = false\n"
        "  private var loadedWebViewReference: WeakReference<WebView>? = null\n",
        "PluginHandle WebView identity field",
    )
    source = replace_once(
        source,
        "  fun load(webView: WebView) {\n"
        "    instance.load(webView)\n"
        "    loaded = true\n"
        "  }\n",
        "  fun load(webView: WebView) {\n"
        "    val previousWebViewReference = loadedWebViewReference\n"
        "    val previousWebView = previousWebViewReference?.get()\n"
        "    if (previousWebView === webView) return\n"
        "    loadedWebViewReference = null\n"
        "    loaded = false\n"
        "    if (previousWebView != null) {\n"
        "      instance.onWebViewDestroyed(previousWebView)\n"
        "    } else if (previousWebViewReference != null) {\n"
        "      // The old weak WebView may already be collected, but its JS channels\n"
        "      // must still be invalidated before binding the new page.\n"
        "      instance.onWebViewReplaced()\n"
        "    }\n"
        "    instance.load(webView)\n"
        "    loadedWebViewReference = WeakReference(webView)\n"
        "    loaded = true\n"
        "  }\n\n"
        "  fun onWebViewDestroyed(webView: WebView) {\n"
        "    val currentWebViewReference = loadedWebViewReference ?: return\n"
        "    val currentWebView = currentWebViewReference.get()\n"
        "    if (currentWebView != null && currentWebView !== webView) return\n"
        "    if (currentWebView == null) {\n"
        "      instance.onWebViewReplaced()\n"
        "    } else {\n"
        "      instance.onWebViewDestroyed(webView)\n"
        "    }\n"
        "    loadedWebViewReference = null\n"
        "    loaded = false\n"
        "  }\n",
        "PluginHandle per-WebView load and retirement",
    )
    handle_file.write_text(source, encoding="utf-8")


APP_PLUGIN = """// Copyright 2019-2024 Tauri Programme within The Commons Conservancy
// SPDX-License-Identifier: Apache-2.0
// SPDX-License-Identifier: MIT

package app.tauri

import android.app.Activity
import android.webkit.WebView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import app.tauri.annotation.Command
import app.tauri.annotation.TauriPlugin
import app.tauri.plugin.Plugin
import app.tauri.plugin.Invoke
import app.tauri.plugin.JSObject
import java.lang.ref.WeakReference

@TauriPlugin
class AppPlugin(initialActivity: Activity) : Plugin(initialActivity) {
  private val BACK_BUTTON_EVENT = "back-button"

  private var webViewReference: WeakReference<WebView>? = null
  private var resumedActivityReference: WeakReference<AppCompatActivity>? = null

  private val callback = object : OnBackPressedCallback(false) {
    override fun handleOnBackPressed() {
      val targetActivity = resumedActivityReference?.get()
      if (targetActivity == null) {
        isEnabled = false
        return
      }

      val targetWebView = webViewReference?.get()
      if (!hasListener(BACK_BUTTON_EVENT)) {
        if (targetWebView?.canGoBack() == true) {
          targetWebView.goBack()
        } else {
          isEnabled = false
          targetActivity.onBackPressed()
          updateCallback()
        }
      } else {
        val data = JSObject().apply {
          put("canGoBack", targetWebView?.canGoBack() ?: false)
        }
        trigger(BACK_BUTTON_EVENT, data)
      }
    }
  }

  override fun load(webView: WebView) {
    webViewReference = WeakReference(webView)
    (currentActivity() as? AppCompatActivity)?.let(::bindActivity)
    updateCallback()
  }

  override fun onWebViewDestroyed(webView: WebView) {
    if (webViewReference?.get() === webView) {
      webViewReference = null
    }
    super.onWebViewDestroyed(webView)
    updateCallback()
  }

  override fun onWebViewReplaced() {
    webViewReference = null
    super.onWebViewReplaced()
    updateCallback()
  }

  private fun bindActivity(activity: AppCompatActivity) {
    if (resumedActivityReference?.get() === activity) {
      updateCallback()
      return
    }
    callback.remove()
    resumedActivityReference = WeakReference(activity)
    activity.onBackPressedDispatcher.addCallback(activity, callback)
    updateCallback()
  }

  override fun onResume(activity: AppCompatActivity) {
    bindActivity(activity)
  }

  override fun onPause(activity: AppCompatActivity) {
    if (resumedActivityReference?.get() === activity) {
      callback.remove()
      resumedActivityReference = null
    }
  }

  override fun onDestroy(activity: AppCompatActivity) {
    if (resumedActivityReference?.get() === activity) {
      callback.remove()
      resumedActivityReference = null
    }
    // WebView ownership is released by PluginManager.onWebViewDestroyed(), which
    // carries the exact view identity and may run before or after another host resumes.
  }

  override fun registerListener(invoke: Invoke) {
    super.registerListener(invoke)
    updateCallback()
  }

  override fun removeListener(invoke: Invoke) {
    super.removeListener(invoke)
    updateCallback()
  }

  private fun updateCallback() {
    val targetActivity = resumedActivityReference?.get() ?: return
    targetActivity.runOnUiThread {
      if (resumedActivityReference?.get() === targetActivity) {
        callback.isEnabled =
          hasListener(BACK_BUTTON_EVENT) || webViewReference?.get()?.canGoBack() == true
      }
    }
  }

  // Called by the Rust side when the app exits so the activity (and any other activity
  // of the task, i.e. other windows) is closed gracefully instead of the process being killed.
  @Command
  fun exit(invoke: Invoke) {
    val targetActivity = currentActivity()
    if (targetActivity == null) {
      invoke.reject("No active Android Activity is available")
      return
    }
    invoke.resolve()
    targetActivity.finishAffinity()
  }
}
"""


def patch_app_plugin(app_plugin_file: Path) -> None:
    source = app_plugin_file.read_text(encoding="utf-8")
    if source == APP_PLUGIN:
        return

    expected_upstream_markers = (
        "class AppPlugin(private val activity: Activity): Plugin(activity)",
        'private val BACK_BUTTON_EVENT = "back-button"',
        "private var webView: WebView? = null",
        "val callback = object : OnBackPressedCallback(true)",
        "(activity as AppCompatActivity).onBackPressedDispatcher.addCallback(activity, callback)",
        "override fun load(webView: WebView)",
        "@Command\n  fun exit(invoke: Invoke)",
        "activity.finishAffinity()",
    )
    missing = [marker for marker in expected_upstream_markers if marker not in source]
    if missing:
        raise RuntimeError(
            "AppPlugin upstream source drifted; refusing to overwrite it: "
            + ", ".join(missing)
        )
    app_plugin_file.write_text(APP_PLUGIN, encoding="utf-8")


def patch_generated_main_activity(android_project_root: Path, app_package: str) -> None:
    package_parts = app_package.split(".")
    if not package_parts or not all(part.isidentifier() for part in package_parts):
        raise RuntimeError(f"Invalid Android application package: {app_package}")

    activity_file = (
        android_project_root
        / "app"
        / "src"
        / "main"
        / "java"
        / Path(*package_parts)
        / "MainActivity.kt"
    )
    if not activity_file.is_file():
        raise RuntimeError(
            "Tauri-generated MainActivity is missing: " + str(activity_file)
        )

    source = activity_file.read_text(encoding="utf-8")
    if f"package {app_package}\n" not in source:
        raise RuntimeError(
            "Tauri-generated MainActivity package differs from the configured "
            + f"application identifier {app_package}"
        )
    expected_activity = "class MainActivity : TauriActivity() {"
    if source.count(expected_activity) != 1:
        raise RuntimeError(
            "Tauri-generated MainActivity template drifted; refusing to replace "
            + "its native host declaration"
        )

    source = replace_once(
        source,
        "import androidx.activity.enableEdgeToEdge\n",
        "import androidx.activity.enableEdgeToEdge\n"
        "import com.cinehub.exoplayer.ui.CineHubComposeHost\n",
        "Generated MainActivity Compose host import",
    )
    source = replace_once(
        source,
        "    super.onCreate(savedInstanceState)\n",
        "    super.onCreate(savedInstanceState)\n"
        "    setContentView(CineHubComposeHost.create(this))\n",
        "Generated MainActivity native Compose content view",
    )
    if source.count("CineHubComposeHost.create(this)") != 1:
        raise RuntimeError(
            "Generated MainActivity must install exactly one native Compose host"
        )
    activity_file.write_text(source, encoding="utf-8")


def apply_patch(
    tauri_source_root: Path,
    android_project_root: Path | None = None,
    app_package: str | None = None,
) -> None:
    android_root = (
        tauri_source_root
        / "mobile"
        / "android"
        / "src"
        / "main"
        / "java"
        / "app"
        / "tauri"
    )
    plugin_root = android_root / "plugin"

    required = (
        plugin_root / "Plugin.kt",
        plugin_root / "PluginManager.kt",
        plugin_root / "PluginHandle.kt",
        android_root / "AppPlugin.kt",
    )
    missing = [str(path) for path in required if not path.is_file()]
    if missing:
        raise RuntimeError(
            "Tauri Android sources are incomplete: " + ", ".join(missing)
        )

    patch_plugin(required[0])
    patch_plugin_manager(required[1])
    patch_plugin_handle(required[2])
    patch_app_plugin(required[3])

    # Validate the actual source after patching, not just the replacement strings.
    checks = {
        required[0]: (
            "initialActivityReference",
            "onWebViewReplaced",
            "onWebViewDestroyed",
        ),
        required[1]: (
            "this.activity = activity",
            "activityFromContext(webView.context)",
            "updateActivityFromWebView(webView)",
            "plugin.load(webView)",
            "onWebViewDestroyed",
        ),
        required[2]: (
            "loadedWebViewReference",
            "instance.onWebViewReplaced()",
            "onWebViewDestroyed",
        ),
        required[3]: (
            "resumedActivityReference",
            "override fun onResume",
            "override fun onWebViewReplaced",
            "override fun onWebViewDestroyed",
        ),
    }
    for path, markers in checks.items():
        patched = path.read_text(encoding="utf-8")
        absent = [marker for marker in markers if marker not in patched]
        if absent:
            raise RuntimeError(
                f"Lifecycle patch validation failed for {path}: {absent}"
            )
    if android_project_root is not None:
        if app_package is None:
            raise RuntimeError("--app-package is required with --android-project")
        patch_generated_main_activity(android_project_root, app_package)
    elif app_package is not None:
        raise RuntimeError("--app-package cannot be used without --android-project")


def resolve_tauri_source(cargo_lock: Path, cargo_registry: Path) -> Path:
    with cargo_lock.open("rb") as lock_file:
        lock = tomllib.load(lock_file)
    versions = {
        package["version"]
        for package in lock.get("package", [])
        if package.get("name") == "tauri"
    }
    if versions != {SUPPORTED_TAURI_VERSION}:
        raise RuntimeError(
            "This reviewed Android lifecycle patch supports only tauri "
            + SUPPORTED_TAURI_VERSION
            + "; Cargo.lock contains "
            + ", ".join(sorted(versions))
        )

    candidates = list(
        cargo_registry.glob(
            "*/tauri-"
            + SUPPORTED_TAURI_VERSION
            + "/mobile/android/src/main/java/app/tauri"
        )
    )
    if len(candidates) != 1:
        raise RuntimeError(
            "Expected exactly one Tauri Android source tree for version "
            + SUPPORTED_TAURI_VERSION
            + "; found "
            + str(len(candidates))
        )
    return candidates[0].parents[6]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--source-root",
        type=Path,
        help="Tauri crate root (used by fixture tests); skips Cargo.lock discovery",
    )
    parser.add_argument(
        "--cargo-lock",
        type=Path,
        default=Path("src-tauri/Cargo.lock"),
    )
    parser.add_argument(
        "--cargo-registry",
        type=Path,
        default=Path.home() / ".cargo" / "registry" / "src",
    )
    parser.add_argument(
        "--android-project",
        type=Path,
        help="Tauri-generated Android project whose MainActivity should host Compose",
    )
    parser.add_argument(
        "--app-package",
        default="com.cinehub.app",
        help="Android application identifier used by the generated MainActivity",
    )
    args = parser.parse_args()

    if args.source_root:
        tauri_source_root = args.source_root
    else:
        tauri_source_root = resolve_tauri_source(args.cargo_lock, args.cargo_registry)
    apply_patch(
        tauri_source_root,
        args.android_project,
        args.app_package if args.android_project else None,
    )
    print("Tauri Android lifecycle patch applied for " + SUPPORTED_TAURI_VERSION)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
