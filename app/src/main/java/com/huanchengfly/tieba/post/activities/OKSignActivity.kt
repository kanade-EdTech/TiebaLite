package com.huanchengfly.tieba.post.activities

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Button
import android.widget.ProgressBar
import android.widget.TextView
import com.huanchengfly.tieba.post.R
import com.huanchengfly.tieba.post.sign.*
import com.huanchengfly.tieba.post.utils.ThemeUtil

class OKSignActivity : BaseActivity(), SharedPreferences.OnSharedPreferenceChangeListener {
    private val accounts by lazy { getSharedPreferences("accountData", MODE_PRIVATE) }
    private val results by lazy { SignJobs.preferences(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_sign)
        ThemeUtil.setTranslucentThemeBackground(findViewById(R.id.background))
        setSupportActionBar(findViewById(R.id.toolbar) as androidx.appcompat.widget.Toolbar)
        supportActionBar?.apply {
            setTitle(R.string.title_oksign)
            setDisplayHomeAsUpEnabled(true)
        }
        if (savedInstanceState == null && intent.action != SignJobs.VIEW_RESULTS) SignJobs.start(this)
    }

    override fun onStart() {
        super.onStart()
        accounts.registerOnSharedPreferenceChangeListener(this)
        results.registerOnSharedPreferenceChangeListener(this)
        render()
    }

    override fun onStop() {
        accounts.unregisterOnSharedPreferenceChangeListener(this)
        results.unregisterOnSharedPreferenceChangeListener(this)
        super.onStop()
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) = render()

    private fun render() {
        val uid = SignJobs.source.account(this)?.uid
        val batch = uid?.let { SignJobs.read(this, it) }
        val active = batch?.active == true && batch.day == signDay()
        val status = findViewById(R.id.sign_status) as TextView
        val summary = findViewById(R.id.sign_summary) as TextView
        val items = findViewById(R.id.sign_items) as TextView
        val progress = findViewById(R.id.sign_progress) as ProgressBar
        val button = findViewById(R.id.sign_action) as Button
        progress.isIndeterminate = active && batch!!.items.isEmpty()
        progress.max = batch?.items?.size ?: 0
        progress.progress = batch?.done ?: 0
        status.text = when {
            uid == null -> "请先登录"
            batch == null -> "暂无签到记录"
            batch.day != signDay() -> "${batch.day} · ${batch.phase.label}"
            batch.items.isEmpty() -> batch.phase.label
            else -> "${batch.phase.label}   ${batch.done} / ${batch.items.size}"
        }
        summary.text = if (batch == null) "" else listOfNotNull(
                if (batch.items.isNotEmpty()) batch.summary() else null,
                if (batch.phase == Phase.COMPLETE && batch.items.isEmpty()) "没有可签到的吧" else null,
                if (batch.incomplete) "关注列表不完整，请稍后重新核对" else null,
                if (active) "可以离开此页面，联网后系统会继续调度" else null,
                if (batch.items.any { it.state == State.UNKNOWN }) "待确认的吧只核对状态，不重复提交" else null
        ).joinToString("\n")
        items.text = batch?.items?.joinToString("\n") {
            "${it.name}吧    ${it.state.label}  ${it.reason}".trimEnd()
        }
        val login = uid == null
        button.text = when {
            login -> "登录"
            batch?.phase == Phase.LOGIN -> "已重新登录，继续签到"
            active -> "取消签到"
            batch == null || batch.day != signDay() -> "开始签到"
            batch.phase == Phase.COMPLETE -> "检查未签到的吧"
            else -> "继续签到并核对结果"
        }
        button.setOnClickListener {
            when {
                login -> startActivity(Intent(this, LoginActivity::class.java))
                active -> SignJobs.cancel(this, uid, false)
                else -> SignJobs.start(this, retry = true)
            }
        }
    }
}
