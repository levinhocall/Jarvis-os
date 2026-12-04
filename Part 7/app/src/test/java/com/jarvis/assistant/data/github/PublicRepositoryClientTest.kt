package com.jarvis.assistant.data.github

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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
}
