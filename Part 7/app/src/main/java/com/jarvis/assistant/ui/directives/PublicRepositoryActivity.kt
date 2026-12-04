package com.jarvis.assistant.ui.directives

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import androidx.lifecycle.lifecycleScope
import com.jarvis.assistant.R
import com.jarvis.assistant.data.github.PublicRepositoryClient
import com.jarvis.assistant.data.github.PublicRepositoryResult
import kotlinx.coroutines.launch

/** Only user-requested public repository metadata; no credential, write, or background path. */
class PublicRepositoryActivity : DirectiveActivity() {
    private val repositoryClient = PublicRepositoryClient()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        heading(getString(R.string.public_repo_title))
        label(getString(R.string.public_repo_detail))
        val query = input(getString(R.string.public_repo_input), 1).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val outcome = label(getString(R.string.public_repo_ready)).apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        var destination: Uri? = null
        val open = action(getString(R.string.public_repo_open)) {
            val uri = destination ?: return@action
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: ActivityNotFoundException) {
                notice(getString(R.string.public_repo_no_browser))
            } catch (_: SecurityException) {
                notice(getString(R.string.public_repo_no_browser))
            }
        }.apply { isEnabled = false }
        action(getString(R.string.public_repo_fetch)) { button ->
            val input = query.text?.toString().orEmpty()
            destination = null
            open.isEnabled = false
            button.isEnabled = false
            outcome.text = getString(R.string.public_repo_fetching)
            lifecycleScope.launch {
                try {
                    when (val result = repositoryClient.fetch(input)) {
                        is PublicRepositoryResult.Found -> {
                            val repo = result.repository
                            outcome.text = getString(
                                R.string.public_repo_summary,
                                repo.fullName,
                                repo.defaultBranch,
                                getString(if (repo.archived) R.string.public_repo_archived else R.string.public_repo_active),
                            )
                            destination = Uri.parse(repo.webUrl).takeIf {
                                it.scheme == "https" && it.host == "github.com" && it.userInfo == null && it.port == -1 &&
                                    it.query == null && it.fragment == null && it.path == "/${repo.fullName}"
                            }
                            open.isEnabled = destination != null
                        }
                        is PublicRepositoryResult.Unavailable -> outcome.setText(
                            when (result.reason.name) {
                                "INVALID_INPUT" -> R.string.public_repo_bad_input
                                "NOT_FOUND" -> R.string.public_repo_not_found
                                "RATE_LIMITED" -> R.string.public_repo_rate_limited
                                "NETWORK" -> R.string.public_repo_network
                                else -> R.string.public_repo_invalid_response
                            },
                        )
                    }
                } finally {
                    button.isEnabled = true
                }
            }
        }
    }
}
