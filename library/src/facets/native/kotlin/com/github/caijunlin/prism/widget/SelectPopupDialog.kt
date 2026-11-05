package com.github.caijunlin.prism.widget

import android.annotation.SuppressLint
import android.app.Dialog
import android.graphics.Bitmap
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.webkit.JavascriptInterface
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.Keep
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.github.caijunlin.prism.R
import com.github.caijunlin.prism.callback.WebViewClient
import com.github.caijunlin.prism.core.WebView
import org.json.JSONObject

/**
 * @author : caijunlin
 * @date   : 2026/11/05 13:00
 * @description : 独立的下拉选择弹窗 JS 通信桥与 UI 管理器继承自定义的 WebViewClient 自动管理生命周期与脚本注入
 */
@Keep
class SelectPopupDialog(private val webView: WebView) : WebViewClient() {

    private val context = webView.context
    private var dialog: Dialog? = null

    init {
        webView.addJavascriptInterface(this, "SelectJSBridge")
        webView.addWebViewClient(this)
    }

    /**
     * 重写自定义接口的 onPageStart
     * 页面开始加载（重载或跳转）时，清理旧弹窗资源
     */
    override fun onPageStart(view: WebView, url: String, favicon: Bitmap?) {
        webView.post {
            dismiss()
        }
    }

    /**
     * 重写自定义接口的 onPageFinish
     * 页面加载完毕后，自动注入拦截脚本
     */
    override fun onPageFinish(view: WebView, url: String) {
        val jsCode = """
            (function() {
                window._SelectCallbacks = window._SelectCallbacks || {};
                window.SUIRuntime = window.SUIRuntime || {};
                window.SUIRuntime.SUI = window.SUIRuntime.SUI || {};
                window.SUIRuntime.SUI.msg = window.SUIRuntime.SUI.msg || {};
                window.SUIRuntime.SUI.msg.ToBox = window.SUIRuntime.SUI.msg.ToBox || {};
                window.SUIRuntime.SUI.msg.ToBox.showSelect = function(t, e) {
                    if (!window.SelectJSBridge || !window.SelectJSBridge.show) {
                        return;
                    }
                    var callbackId = 'cb_' + Date.now() + '_' + Math.floor(Math.random() * 100000);
                    window._SelectCallbacks[callbackId] = function(selectedIndex) {
                        var optionsList = Array.isArray(t) ? t : (t.list || []);
                        if (selectedIndex >= 0 && selectedIndex < optionsList.length) {
                            var result = optionsList[selectedIndex];
                            if (typeof e === 'function') {
                                e(result); 
                            }
                        }
                        delete window._SelectCallbacks[callbackId];
                    };
                    window.SelectJSBridge.show(JSON.stringify(t), callbackId);
                };
            })();
        """.trimIndent()

        webView.post {
            webView.evaluateJavascript(jsCode, null)
        }
    }

    override fun destroy() {
        webView.post {
            dismiss()
        }
    }

    fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }

    @JavascriptInterface
    fun show(optionsJson: String, callbackId: String) {
        webView.post {
            try {
                val jsonObject = JSONObject(optionsJson)
                val jsonArray = jsonObject.optJSONArray("list")
                val defaultValue = jsonObject.optString("defaultValue", "")

                if (jsonArray == null || jsonArray.length() == 0) {
                    triggerJsCallback(callbackId, -1)
                    return@post
                }

                val optionsList = List(jsonArray.length()) { i -> jsonArray.getString(i) }

                dismiss()

                dialog = Dialog(context).apply {
                    requestWindowFeature(Window.FEATURE_NO_TITLE)
                    window?.setBackgroundDrawableResource(android.R.color.transparent)
                    window?.setDimAmount(0.5f)

                    @SuppressLint("InflateParams")
                    val view =
                        LayoutInflater.from(context).inflate(R.layout.dialog_select_popup, null)
                    val recyclerView = view.findViewById<RecyclerView>(R.id.rv_list)
                    recyclerView.layoutManager = LinearLayoutManager(context)

                    recyclerView.adapter = InnerAdapter(optionsList, defaultValue) { index ->
                        triggerJsCallback(callbackId, index)
                        dismiss()
                    }

                    val selectedIndex = optionsList.indexOf(defaultValue)
                    if (selectedIndex >= 0) {
                        recyclerView.scrollToPosition(selectedIndex)
                    }

                    setContentView(view)

                    window?.let { win ->
                        val displayMetrics = context.resources.displayMetrics
                        val maxWidthPx = (400 * displayMetrics.density).toInt()
                        val targetWidthPx = (displayMetrics.widthPixels * 0.9f).toInt()
                        val params = win.attributes
                        params.width = targetWidthPx.coerceAtMost(maxWidthPx)
                        win.attributes = params
                    }

                    setOnDismissListener {
                        this@SelectPopupDialog.dialog = null
                    }
                    setOnCancelListener {
                        triggerJsCallback(callbackId, -1)
                    }
                }

                dialog?.show()

            } catch (e: Exception) {
                e.printStackTrace()
                triggerJsCallback(callbackId, -1)
            }
        }
    }

    private fun triggerJsCallback(callbackId: String, selectedIndex: Int) {
        webView.evaluateJavascript(
            "if(window._SelectCallbacks['$callbackId']) { window._SelectCallbacks['$callbackId']($selectedIndex); }",
            null
        )
    }

    private class InnerAdapter(
        private val list: List<String>,
        private val defaultValue: String,
        private val onItemSelected: (Int) -> Unit
    ) : RecyclerView.Adapter<InnerAdapter.ViewHolder>() {

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tv_name)
            val ivCheck: ImageView = view.findViewById(R.id.iv_check)
            val vDivider: View = view.findViewById(R.id.v_divider)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_select_popup, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = list[position]
            holder.tvName.text = item
            holder.ivCheck.visibility = if (item == defaultValue) View.VISIBLE else View.INVISIBLE
            holder.vDivider.visibility =
                if (position == list.lastIndex) View.INVISIBLE else View.VISIBLE

            holder.itemView.setOnClickListener {
                onItemSelected(position)
            }
        }

        override fun getItemCount() = list.size
    }
}