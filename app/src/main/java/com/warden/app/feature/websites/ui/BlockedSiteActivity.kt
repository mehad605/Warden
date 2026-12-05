package com.warden.app.feature.websites.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.warden.app.databinding.ActivityBlockedSiteBinding

/**
 * Lightweight, instant-loading local block page (`warden://blocked`) displayed whenever a user
 * attempts to open a permanently-blocked website.
 *
 * Uses pure native views (zero WebView RAM overhead, zero network I/O, < 20 ms load) and routes
 * both Back and "Return Home" directly to the Android Home launcher.
 */
class BlockedSiteActivity : AppCompatActivity() {
    private var binding: ActivityBlockedSiteBinding? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val viewBinding = ActivityBlockedSiteBinding.inflate(layoutInflater)
        binding = viewBinding
        setContentView(viewBinding.root)

        applyInsets(viewBinding.root)
        bindDomain(viewBinding, intent.getStringExtra(EXTRA_DOMAIN).orEmpty())

        viewBinding.btnBlockedReturnHome.setOnClickListener { navigateHome() }
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = navigateHome()
            },
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val viewBinding = binding ?: return
        bindDomain(viewBinding, intent.getStringExtra(EXTRA_DOMAIN).orEmpty())
    }

    override fun onDestroy() {
        binding = null
        super.onDestroy()
    }

    private fun bindDomain(
        binding: ActivityBlockedSiteBinding,
        domain: String,
    ) {
        if (domain.isNotBlank()) {
            binding.tvBlockedDomainPill.visibility = View.VISIBLE
            binding.tvBlockedDomainPill.text = domain
        } else {
            binding.tvBlockedDomainPill.visibility = View.GONE
        }
    }

    private fun applyInsets(root: View) {
        val baseTop = root.paddingTop
        val baseBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(view.paddingLeft, baseTop + bars.top, view.paddingRight, baseBottom + bars.bottom)
            insets
        }
    }

    private fun navigateHome() {
        val homeIntent =
            Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
        startActivity(homeIntent)
        finish()
    }

    companion object {
        /** Intent extra carrying the matched normalized domain (e.g. `pornhub.com`). */
        const val EXTRA_DOMAIN: String = "extra_blocked_domain"

        /** Creates a single-task intent launching this local block screen for [domain]. */
        fun createIntent(
            context: Context,
            domain: String,
        ): Intent =
            Intent(context, BlockedSiteActivity::class.java).apply {
                putExtra(EXTRA_DOMAIN, domain)
                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
    }
}
