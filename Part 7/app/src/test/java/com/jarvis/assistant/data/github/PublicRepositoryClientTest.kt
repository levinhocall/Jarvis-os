package com.jarvis.assistant.data.github

import com.google.gson.JsonParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PublicRepositoryClientTest {
    @Test fun refusesNonRepositoryAndCredentialBearingInputsBeforeNetwork() = runBlocking {
        val client = PublicRepositoryClient()
        val invalid = listOf(
            "https://user@github.com/owner/repo", "https://github.com/owner/repo/tree/main",
            "https://github.com/owner/repo?x=1", "https://other.example/owner/repo", "owner/..", "owner/repo#",
        )
        for (input in invalid) {
            assertEquals(
                PublicRepositoryResult.Unavailable(PublicRepositoryResult.Reason.INVALID_INPUT),
                client.fetch(input),
            )
        }
    }

    @Test fun encodesBranchAsSingleSegmentOnFixedGitHubApiHost() {
        assertEquals(
            "https://api.github.com/repos/Owner/Repo/branches/release%2Fandroid",
            PublicRepositoryClient.branchEndpoint(repo)?.toString(),
        )
        assertNull(PublicRepositoryClient.branchEndpoint(repo.copy(defaultBranch = "../outside")))
        assertNull(PublicRepositoryClient.branchEndpoint(repo.copy(fullName = "Owner/../Repo")))
    }

    @Test fun verifiesOnlyMatchingBranchAndCommitIdentity() {
        val commitUrl = "https://api.github.com/repos/Owner/Repo/commits/$sha"
        fun branch(name: String, commit: String, url: String) = JsonParser.parseString(
            """{"name":"$name","commit":{"sha":"$commit","url":"$url"}}""",
        ).asJsonObject

        assertEquals(
            PublicBranchHead(repo.defaultBranch, sha),
            PublicRepositoryClient.decodeBranch(branch(repo.defaultBranch, sha, commitUrl), repo),
        )
        assertNull(PublicRepositoryClient.decodeBranch(branch("main", sha, commitUrl), repo))
        assertNull(PublicRepositoryClient.decodeBranch(branch(repo.defaultBranch, "bad", commitUrl), repo))
        assertNull(PublicRepositoryClient.decodeBranch(
            branch(repo.defaultBranch, sha, commitUrl.replace("Owner/Repo", "Other/Repo")), repo,
        ))
        assertNull(PublicRepositoryClient.decodeBranch(
            branch(repo.defaultBranch, sha, commitUrl.replace("api.github.com", "example.com")), repo,
        ))
    }

    private val repo = PublicRepositoryMetadata("Owner/Repo", "release/android", false, "https://github.com/Owner/Repo")
    private val sha = "0123456789abcdef0123456789abcdef01234567"
}
