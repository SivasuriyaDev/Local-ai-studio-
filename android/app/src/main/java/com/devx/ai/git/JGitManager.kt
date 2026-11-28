package com.devx.ai.git

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class GitCommitItem(
    val shortHash: String,
    val message: String,
    val author: String,
    val date: String
)

data class GitRepoOverview(
    val isRepo: Boolean,
    val branch: String,
    val branches: List<String>,
    val modifiedFiles: List<String>,
    val untrackedFiles: List<String>,
    val commits: List<GitCommitItem>,
    val diffText: String
)

/**
 * Real on-device Git engine powered by Eclipse JGit.
 * Supports init, clone, status, branch, checkout, diff, commit, pull, and push.
 */
class JGitManager {
    suspend fun ensureGitRepo(repoDir: File): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!File(repoDir, ".git").exists()) {
                Git.init().setDirectory(repoDir).setInitialBranch("main").call().use { git ->
                    git.add().addFilepattern(".").call()
                    git.commit()
                        .setMessage("chore: initialize DEVX AI project")
                        .setAuthor("DEVX Developer", "dev@devx.local")
                        .call()
                }
            }
        }
    }

    suspend fun initRepository(repoDir: File): Result<Unit> = ensureGitRepo(repoDir)

    suspend fun getOverview(repoDir: File): GitRepoOverview = withContext(Dispatchers.IO) {
        if (!File(repoDir, ".git").exists()) {
            return@withContext GitRepoOverview(false, "main", emptyList(), emptyList(), emptyList(), emptyList(), "")
        }
        runCatching {
            Git.open(repoDir).use { git ->
                val branch = git.repository.branch ?: "main"
                val branches = git.branchList().call().map { it.name.removePrefix("refs/heads/") }
                val s = git.status().call()
                val modified = (s.modified + s.changed + s.added + s.removed + s.missing).sorted()
                val untracked = s.untracked.sorted()
                val fmt = SimpleDateFormat("MMM dd, HH:mm", Locale.US)
                val commits = runCatching {
                    git.log().setMaxCount(12).call().map { rev ->
                        GitCommitItem(
                            shortHash = rev.abbreviate(7).name(),
                            message = rev.shortMessage,
                            author = rev.authorIdent?.name ?: "DEVX",
                            date = fmt.format(Date(rev.commitTime.toLong() * 1000L))
                        )
                    }
                }.getOrDefault(emptyList())
                val diffOut = ByteArrayOutputStream()
                runCatching {
                    git.diff().setOutputStream(diffOut).call()
                }
                GitRepoOverview(
                    isRepo = true,
                    branch = branch,
                    branches = branches,
                    modifiedFiles = modified,
                    untrackedFiles = untracked,
                    commits = commits,
                    diffText = diffOut.toString("UTF-8").take(8000)
                )
            }
        }.getOrElse {
            GitRepoOverview(false, "main", emptyList(), emptyList(), emptyList(), emptyList(), it.message.orEmpty())
        }
    }

    suspend fun cloneRepository(
        httpsUrl: String,
        targetDir: File,
        accessToken: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val clean = httpsUrl.trim()
            require(clean.startsWith("https://github.com/")) {
                "Only official https://github.com/ repository URLs are allowed."
            }
            if (targetDir.exists()) targetDir.deleteRecursively()
            val cmd = Git.cloneRepository()
                .setURI(clean)
                .setDirectory(targetDir)
            if (!accessToken.isNullOrBlank()) {
                cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", accessToken))
            }
            cmd.call().use { git ->
                "Cloned into ${targetDir.name} (branch ${git.repository.branch})"
            }
        }
    }

    suspend fun createBranch(repoDir: File, branchName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val safe = branchName.trim()
            require(Regex("^[a-zA-Z0-9._/-]+$").matches(safe) && !safe.startsWith("-")) {
                "Invalid branch name"
            }
            Git.open(repoDir).use { git ->
                git.checkout().setCreateBranch(true).setName(safe).call()
                "Created and switched to branch $safe"
            }
        }
    }

    suspend fun checkoutBranch(repoDir: File, branchName: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.checkout().setName(branchName).call()
                "Checked out branch $branchName"
            }
        }
    }

    suspend fun commitAll(
        repoDir: File,
        message: String,
        authorName: String = "DEVX Developer",
        authorEmail: String = "dev@devx.local"
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                git.add().addFilepattern(".").call()
                git.add().setUpdate(true).addFilepattern(".").call()
                val rev = git.commit()
                    .setMessage(message.trim())
                    .setAuthor(authorName, authorEmail)
                    .call()
                "Committed ${rev.abbreviate(7).name()}: ${message.trim()}"
            }
        }
    }

    suspend fun pull(repoDir: File, accessToken: String?): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val cmd = git.pull()
                if (!accessToken.isNullOrBlank()) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", accessToken))
                }
                val res = cmd.call()
                if (res.isSuccessful) "Pull completed cleanly." else "Pull finished with conflicts."
            }
        }
    }

    suspend fun push(repoDir: File, accessToken: String?): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            Git.open(repoDir).use { git ->
                val cmd = git.push()
                if (!accessToken.isNullOrBlank()) {
                    cmd.setCredentialsProvider(UsernamePasswordCredentialsProvider("x-access-token", accessToken))
                }
                cmd.call()
                "Pushed branch ${git.repository.branch} to remote origin."
            }
        }
    }
}
