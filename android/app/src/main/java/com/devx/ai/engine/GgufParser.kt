package com.devx.ai.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class GgufHeaderResult(
    val valid: Boolean,
    val version: Int = 0,
    val tensorCount: Long = 0L,
    val metadataKvCount: Long = 0L,
    val fileSizeMb: Int = 0,
    val estimatedRamMb: Int = 0,
    val compatibilityNote: String = "",
    val error: String? = null
)

data class GgufCatalogItem(
    val id: String,
    val name: String,
    val quantization: String,
    val sizeMb: Int,
    val estimatedRamMb: Int,
    val ramTier6Gb: String,
    val license: String,
    val languages: String,
    val downloadUrl: String,
    val fileName: String,
    val description: String
)

object GgufParser {
    val CATALOG: List<GgufCatalogItem> = listOf(
        GgufCatalogItem(
            id = "qwen25-coder-0.5b-q4km",
            name = "Qwen2.5-Coder-0.5B-Instruct",
            quantization = "Q4_K_M",
            sizeMb = 398,
            estimatedRamMb = 780,
            ramTier6Gb = "Optimal",
            license = "Apache-2.0",
            languages = "English, Code, Tamil",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-Coder-0.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-coder-0.5b-instruct-q4_k_m.gguf",
            description = "Ultra-fast coding & assistant model ideal for 6GB RAM Android devices."
        ),
        GgufCatalogItem(
            id = "llama-3.2-1b-q4km",
            name = "Llama-3.2-1B-Instruct",
            quantization = "Q4_K_M",
            sizeMb = 808,
            estimatedRamMb = 1350,
            ramTier6Gb = "Recommended",
            license = "Llama 3.2",
            languages = "English, Multilingual",
            downloadUrl = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            description = "Compact general conversational assistant tuned for low-memory smartphones."
        ),
        GgufCatalogItem(
            id = "qwen25-coder-1.5b-q4km",
            name = "Qwen2.5-Coder-1.5B-Instruct",
            quantization = "Q4_K_M",
            sizeMb = 1120,
            estimatedRamMb = 1850,
            ramTier6Gb = "Recommended",
            license = "Apache-2.0",
            languages = "English, Code, Tamil",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-Coder-1.5B-Instruct-GGUF/resolve/main/qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-coder-1.5b-instruct-q4_k_m.gguf",
            description = "Best coding accuracy-to-RAM balance for 6GB Android smartphones."
        ),
        GgufCatalogItem(
            id = "qwen25-coder-3b-q4km",
            name = "Qwen2.5-Coder-3B-Instruct",
            quantization = "Q4_K_M",
            sizeMb = 2100,
            estimatedRamMb = 3150,
            ramTier6Gb = "Tight on 6GB",
            license = "Apache-2.0",
            languages = "English, Code, Tamil",
            downloadUrl = "https://huggingface.co/Qwen/Qwen2.5-Coder-3B-Instruct-GGUF/resolve/main/qwen2.5-coder-3b-instruct-q4_k_m.gguf",
            fileName = "qwen2.5-coder-3b-instruct-q4_k_m.gguf",
            description = "High-capability coding model; keep context length <= 2048 on 6GB phones."
        )
    )

    fun parseHeader(headerBytes: ByteArray, fileSizeBytes: Long, contextLength: Int = 2048): GgufHeaderResult {
        if (headerBytes.size < 24) {
            return GgufHeaderResult(valid = false, error = "File too small to contain a valid GGUF header.")
        }
        val magic = String(headerBytes, 0, 4, Charsets.US_ASCII)
        if (magic != "GGUF") {
            return GgufHeaderResult(valid = false, error = "Invalid magic bytes '$magic' (expected 'GGUF').")
        }
        val buf = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.int
        if (version !in 1..3) {
            return GgufHeaderResult(valid = false, error = "Unsupported GGUF format version: $version.")
        }
        val tensorCount = buf.long
        val metadataKvCount = buf.long
        val sizeMb = ((fileSizeBytes / (1024.0 * 1024.0)).toInt()).coerceAtLeast(1)
        val kvCacheMb = ((contextLength / 2048.0) * 190).toInt()
        val estRamMb = (sizeMb * 1.32).toInt() + kvCacheMb + 180
        val note = when {
            estRamMb <= 2400 -> "Safe for 6GB RAM Android devices (est. $estRamMb MB total)."
            estRamMb <= 3400 -> "Tight on 6GB RAM — close background apps and keep n_ctx <= 2048."
            else -> "Exceeds 6GB RAM safe threshold (est. $estRamMb MB); may trigger Android OOM."
        }
        return GgufHeaderResult(
            valid = true,
            version = version,
            tensorCount = tensorCount,
            metadataKvCount = metadataKvCount,
            fileSizeMb = sizeMb,
            estimatedRamMb = estRamMb,
            compatibilityNote = note
        )
    }
}
