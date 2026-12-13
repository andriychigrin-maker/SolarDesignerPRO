package com.solardesigner.pro

import android.app.Activity
import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient

// NEW FILE — put it next to MainActivity.kt, in the SAME folder:
// app/src/main/java/com/solardesigner/pro/PrintBridge.kt
// Do NOT put it in assets — .kt files in assets are not compiled.
// It gives the web page a working print path: the page calls
// AndroidPrint.printHtml(html) / AndroidPrint.printCurrentView(title)
// and the app opens the Android print dialog.
class PrintBridge(
    private val activity: Activity,
    private val webView: WebView
) {
    // Print a ready HTML document (reports, Stundenzettel, project, materials)
    @JavascriptInterface
    fun printHtml(html: String) {
        activity.runOnUiThread {
            val printWebView = WebView(activity)
            printWebView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    val printManager =
                        activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
                    val adapter = printWebView.createPrintDocumentAdapter("Solar Designer PRO")
                    printManager.print(
                        "Solar Designer PRO",
                        adapter,
                        PrintAttributes.Builder().build()
                    )
                }
            }
            printWebView.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
        }
    }

    // Print the currently visible page (canvas drawing A4 / A3)
    @JavascriptInterface
    fun printCurrentView(title: String) {
        activity.runOnUiThread {
            val printManager =
                activity.getSystemService(Context.PRINT_SERVICE) as PrintManager
            val adapter = webView.createPrintDocumentAdapter(title)
            printManager.print(
                title,
                adapter,
                PrintAttributes.Builder().build()
            )
        }
    }
}