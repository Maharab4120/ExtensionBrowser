package com.extbrowser

import android.app.Application
import android.util.Log
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

class App : Application() {

    lateinit var runtime: GeckoRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runtime = GeckoRuntime.getDefault(this)

        // Important: without a prompt delegate, extension installs may stall/hang.
        runtime.webExtensionController.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(
                extension: WebExtension,
                permissions: Array<out String>,
                origins: Array<out String>
            ): org.mozilla.geckoview.GeckoResult<WebExtension.PermissionPromptResponse>? {
                Log.i("ExtBrowser", "Extension install prompt: ${extension.metaData?.name ?: extension.id}")
                return org.mozilla.geckoview.GeckoResult.fromValue(
                    WebExtension.PermissionPromptResponse(true, true)
                )
            }
        }
    }

    companion object {
        fun of(context: android.content.Context): App = context.applicationContext as App
    }
}
