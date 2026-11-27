package com.devx.ai.terminal

import com.devx.ai.git.JGitManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class TerminalOutput(
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val durationMs: Long
)

class LocalShellRunner(private val gitManager: JGitManager) {
    private val allowedSystemBins = setOf("ls", "pwd", "cat", "head", "tail", "wc", "find", "uname", "id", "df")
    private val blockedShellChars = listOf(";", "&&", "||", "|", "`", "\$(", ">", "<")

    fun isDestructive(command: String): Boolean {
        val lower = command.lowercase()
        return lower.contains("rm ") || lower.contains("reset --hard") || lower.contains("clean -f")
    }

    suspend fun run(projectDir: File, rawCommand: String): TerminalOutput = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val trimmed = rawCommand.trim()
        if (trimmed.isEmpty()) {
            return@withContext TerminalOutput(trimmed, 1, "", "Empty command", 0)
        }
        if (blockedShellChars.any { trimmed.contains(it) }) {
            return@withContext TerminalOutput(trimmed, 1, "", "Blocked shell metacharacters for sandbox safety.", 0)
        }
        val tokens = trimmed.split(Regex("\\s+"))
        val bin = tokens.first()

        // Route git commands directly to built-in Eclipse JGit so Git works on every Android phone!
        if (bin == "git") {
            val sub = tokens.getOrNull(1).orEmpty()
            val ov = gitManager.getOverview(projectDir)
            val text = when (sub) {
                "status" -> if (!ov.isRepo) "Not a git repository" else buildString {
                    appendLine("On branch ${ov.branch}")
                    if (ov.modifiedFiles.isEmpty() && ov.untrackedFiles.isEmpty()) {
                        appendLine("nothing to commit, working tree clean")
                    } else {
                        ov.modifiedFiles.forEach { appendLine("  modified: $it") }
                        ov.untrackedFiles.forEach { appendLine("  untracked: $it") }
                    }
                }
                "branch" -> ov.branches.joinToString("\n") { if (it == ov.branch) "* $it" else "  $it" }
                "log" -> ov.commits.joinToString("\n") { "${it.shortHash} ${it.message} (${it.date})" }.ifBlank { "No commits yet." }
                "diff" -> ov.diffText.ifBlank { "(No unstaged diff)" }
                else -> "Supported built-in JGit commands: git status, git branch, git log, git diff"
            }
            return@withContext TerminalOutput(trimmed, 0, text, "", System.currentTimeMillis() - start)
        }

        if (bin !in allowedSystemBins) {
            return@withContext TerminalOutput(
                trimmed,
                1,
                "",
                "Command '$bin' not in Android sandbox allowlist (${allowedSystemBins.joinToString(", ")}, git).",
                System.currentTimeMillis() - start
            )
        }

        return@withContext runCatching {
            val pb = ProcessBuilder(tokens).directory(projectDir)
            val proc = pb.start()
            val out = proc.inputStream.bufferedReader().readText().take(8000)
            val err = proc.errorStream.bufferedReader().readText().take(4000)
            val code = proc.waitFor()
            TerminalOutput(trimmed, code, out, err, System.currentTimeMillis() - start)
        }.getOrElse { ex ->
            TerminalOutput(trimmed, 1, "", ex.message ?: "Execution failed", System.currentTimeMillis() - start)
        }
    }
}
