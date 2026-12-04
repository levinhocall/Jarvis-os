package com.jarvis.assistant.ui.directives

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.View
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import com.jarvis.assistant.R
import com.jarvis.assistant.data.github.PublicRepositoryClient
import com.jarvis.assistant.data.github.PublicRepositoryResult
import com.jarvis.assistant.data.github.PublicRepositoryMetadata
import kotlinx.coroutines.Job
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
        val branchOutcome = label("").apply {
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setTextIsSelectable(true)
            visibility = View.GONE
        }
        var selected: PublicRepositoryMetadata? = null
        var branchLookup: Job? = null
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
        val branch = action(getString(R.string.public_repo_branch_fetch)) { button ->
            val repo = selected ?: return@action
            button.isEnabled = false
            branchOutcome.visibility = View.VISIBLE
            branchOutcome.setText(R.string.public_repo_fetching)
            branchLookup = lifecycleScope.launch {
                try {
                    val result = repositoryClient.fetchDefaultBranch(repo)
                    if (selected !== repo) return@launch
                    when (result) {
                        is PublicRepositoryResult.BranchFound -> branchOutcome.text =
                            getString(R.string.public_repo_branch_summary, result.head.branch, result.head.sha)
                        is PublicRepositoryResult.Unavailable -> branchOutcome.setText(reason(result.reason))
                        is PublicRepositoryResult.Found -> branchOutcome.setText(R.string.public_repo_invalid_response)
                    }
                } finally {
                    if (selected === repo) button.isEnabled = true
                }
            }
        }.apply { isEnabled = false }
        action(getString(R.string.public_repo_fetch)) { button ->
            val input = query.text?.toString().orEmpty()
            destination = null
            selected = null
            branchLookup?.cancel()
            branchOutcome.visibility = View.GONE
            branch.isEnabled = false
            open.isEnabled = false
            button.isEnabled = false
            outcome.text = getString(R.string.public_repo_fetching)
            lifecycleScope.launch {
                try {
                    when (val result = repositoryClient.fetch(input)) {
                        is PublicRepositoryResult.Found -> {
                            val repo = result.repository
                            selected = repo
                            branch.isEnabled = true
                            outcome.text = getString(
                                R.string.public_repo_summary,
                                repo.fullName,
                                repo.defaultBranch,
                                getString(if (repo.archived) R.string.public_repo_archived else R.string.public_repo_active),
                            )
                            destination = repo.webUrl.toUri().takeIf {
                                it.scheme == "https" && it.host == "github.com" && it.userInfo == null && it.port == -1 &&
                                    it.query == null && it.fragment == null && it.path == "/${repo.fullName}"
                            }
                            open.isEnabled = destination != null
                        }
                        is PublicRepositoryResult.Unavailable -> outcome.setText(reason(result.reason))
                        is PublicRepositoryResult.BranchFound -> outcome.setText(R.string.public_repo_invalid_response)
                    }
                } finally {
                    button.isEnabled = true
                }
            }
        }
    }

    private fun reason(reason: PublicRepositoryResult.Reason) = when (reason) {
        PublicRepositoryResult.Reason.INVALID_INPUT -> R.string.public_repo_bad_input
        PublicRepositoryResult.Reason.NOT_FOUND -> R.string.public_repo_not_found
        PublicRepositoryResult.Reason.RATE_LIMITED -> R.string.public_repo_rate_limited
        PublicRepositoryResult.Reason.NETWORK -> R.string.public_repo_network
        PublicRepositoryResult.Reason.INVALID_RESPONSE -> R.string.public_repo_invalid_response
    }
}
