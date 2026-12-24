package uk.co.gitwork.foundry.core.recorder

/** One file of a speech pack, pinned to an exact version by its SHA-256. */
data class PackFile(val path: String, val url: String, val bytes: Long, val sha256: String)

/**
 * The speech models the phone can hold. Nothing is bundled or fetched by itself: a pack is
 * downloaded when someone taps Download, and every file must match the hash here or it is
 * thrown away. Sources and licences: docs/licences.md.
 */
enum class SpeechPack(val dir: String, val files: List<PackFile>) {
    /** Speech to text (Parakeet, English), pause detection, and telling speakers apart. */
    TRANSCRIPTION("transcription", listOf(
        parakeet("encoder.int8.onnx", 652_282_309, "92a10bd9c23936ea0566c29f963bc57c2a5df4261b6a8921c39abea66557ca8b"),
        parakeet("decoder.int8.onnx", 7_257_753, "4d097bae3bac5c96018d5293ba39f1b657296102b142affda40378f38b020f41"),
        parakeet("joiner.int8.onnx", 1_739_080, "77a29f3e5ac7d37074e0af465391b80f314015d5b97f0f90c6c7767f1d56f428"),
        parakeet("tokens.txt", 9_384, "ec182b70dd42113aff6c5372c75cac58c952443eb22322f57bbd7f53977d497d"),
        PackFile("silero_vad.onnx", "$RELEASES/asr-models/silero_vad.onnx", 643_854, "9e2449e1087496d8d4caba907f23e0bd3f78d91fa552479bb9c23ac09cbb1fd6"),
        PackFile("segmentation.onnx", "$HF/sherpa-onnx-pyannote-segmentation-3-0/resolve/9403a6902bb58e3d5ae8c7e77c3422de279db2e0/model.int8.onnx",
            1_540_506, "d582f4b4c6b48205de7e0643c57df0df5615a3c176189be3fc461e9d18827b5d"),
        // The folder name is misspelt upstream.
        PackFile("speaker.onnx", "$RELEASES/speaker-recongition-models/nemo_en_titanet_small.onnx", 40_257_283, "ad4a1802485d8b34c722d2a9d04249662f2ece5d28a7a039063ca22f515a789e"),
    ));

    val bytes: Long get() = files.sumOf { it.bytes }
}

private const val HF = "https://huggingface.co/csukuangfj"
private const val RELEASES = "https://github.com/k2-fsa/sherpa-onnx/releases/download"

private fun parakeet(path: String, bytes: Long, sha: String) =
    PackFile(path, "$HF/sherpa-onnx-nemo-parakeet-tdt-0.6b-v2-int8/resolve/84b478d541cdbf0c296a7ab5f1e20a6f8f998114/$path", bytes, sha)
