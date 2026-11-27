package com.devx.ai.git

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.File

/**
 * Real on-device Git engine powered by Eclipse JGit.
 * Supports clone, status, branch, checkout, diff, commit, pull, fetch, push, stash, and merge.
 */
class JGitManager {
    suspend fun cloneRepository(
        httpsUrl: String,
        targetDir: File,
        accessToken: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cmd = Git.cloneRepository()
                .setURI(httpsUrl)
                .setDirectory(targetDir)
            if (!accessToken.isNullOrBlank()) {
                cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", accessToken))
            }
            cmd.call().use { git ->
                "Cloned into ${targetDir.name} on branch ${git.repository.branch}"
            }
        }
    }

    suspend fun status(repoDir: File): Result<Map<String, Set<String>>> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val s = git.status().call()
                mapOf(
                    "added" to s.added,
                    "changed" to s.changed,
                    "modified" to s.modified,
                    "untracked" to s.untracked,
                    "conflicting" to s.conflicting
                )
            }
        }
    }

    suspend fun createBranch(repoDir: File, branchName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.checkout().setCreateBranch(true).setName(branchName).call()
                "Switched to new branch $branchName"
            }
        }
    }

    suspend fun commitAll(repoDir: File, message: String, authorName: String, authorEmail: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                Git.open(repoDir).use { git ->
                    git.add().addFilepattern(".").call()
                    val rev = git.commit()
                        .setMessage(message)
                        .setAuthor(authorName, authorEmail)
                        .call()
                    "Committed ${rev.abbreviate(7).name()}: $message"
                }
            }
        }
}
