package com.hinz.ideamap.models

data class ModelFile(val name: String, val url: String, val bytes: Long, val sha256: String)
data class LocalModel(val id: String, val label: String, val files: List<ModelFile>, val minimumRam: Long = 0) {
    val bytes get() = files.sumOf { it.bytes }
}
object ModelCatalog {
    private const val WHISPER = "https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/resolve/bb53ee204431c90d314c1cc08d28d23e5b7927cc/"
    val speech = LocalModel("whisper-base-bb53ee2", "Whisper base · speech", listOf(
        ModelFile("base-encoder.int8.onnx", WHISPER+"base-encoder.int8.onnx", 29120534, "0b8fb1304b6109976038efff5ace81720e00386f3ff6b54ee8c75291ca0a1e11"),
        ModelFile("base-decoder.int8.onnx", WHISPER+"base-decoder.int8.onnx", 130672026, "9759d217388a01b3a4c7c15533201067b48ae819c4daafc8624e64b9409dc02d"),
        ModelFile("base-tokens.txt", WHISPER+"base-tokens.txt", 816730, "b34b360dbb493e781e479794586d661700670d65564001f23024971d1f2fa126")))
    val small = LocalModel("qwen3-1.7b-int4-79bf066", "Qwen3 1.7B · 4-bit cleanup", listOf(ModelFile("model.litertlm",
        "https://huggingface.co/litert-community/Qwen3-1.7B/resolve/79bf0667b32ae025b972e5fe555fe72ca6e8816c/Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm",
        977184032, "2a72330b504a6596d53a2c00923c57173b10f1b83e6a541213ffec08d1fc5de8")), 2500L*1024*1024)
    val large = LocalModel("qwen3-4b-int4-fb1bd43", "Qwen3 4B · mixed 4-bit cleanup", listOf(ModelFile("model.litertlm",
        "https://huggingface.co/litert-community/Qwen3-4B/resolve/fb1bd43234c708e63025405eaca3997a7e4cad28/qwen3_4b_mixed_int4.litertlm",
        2659053760, "569fe029f51e55b6377f98ebd7f6d26431bc73e1d632034f5389f2fd720da701")), 5500L*1024*1024)
    // Kept only so owners can remove a previously downloaded trial.
    val retiredTrial = LocalModel("qwen3.5-2b-int8-f24013b", "Qwen3.5 2B · retired", emptyList())
    val cleanup = listOf(small, large)
    val ggufPrivacy = LocalModel("qwen3-4b-gguf-q4km", "Qwen3 4B GGUF", emptyList(), 3584L*1024*1024)
    val privacy = if (com.hinz.ideamap.BuildConfig.GGUF_PROBE && com.hinz.ideamap.BuildConfig.DEBUG)
        listOf(large, small, ggufPrivacy) else listOf(large, small)
    const val privacyPreference = "privacy-scan"
    fun privacyModel(id: String?) = privacy.firstOrNull { it.id == id } ?: large
    val all = listOf(speech) + cleanup
    fun get(id: String) = all.single { it.id == id }
}
