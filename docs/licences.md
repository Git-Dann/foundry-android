# What the note taker is built from

Fonts are in [`font-licences/`](font-licences/). Everything else the app bundles from Google and Square
(AndroidX, Media3, Material, OkHttp, Coil) is Apache-2.0.

| What | Licence | Where from |
|---|---|---|
| sherpa-onnx 2.0.2 (runs the models; in the app) | Apache-2.0 | [k2-fsa/sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) |
| ONNX Runtime (inside sherpa-onnx) | MIT | [microsoft/onnxruntime](https://github.com/microsoft/onnxruntime) |

The models are not in the app. The phone downloads them once, when someone asks for transcripts.

| Model | What it does | Licence | Where from |
|---|---|---|---|
| Parakeet TDT 0.6b v2, by NVIDIA | Speech to text, English | CC-BY-4.0 | [nvidia/parakeet-tdt-0.6b-v2](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2), as sherpa-onnx's int8 export |
| TitaNet small, by NVIDIA | Tells voices apart | CC-BY-4.0 | NVIDIA NeMo, from sherpa-onnx's releases |
| Silero VAD | Finds the speech | MIT | [snakers4/silero-vad](https://github.com/snakers4/silero-vad) |
| pyannote segmentation 3.0 | Finds where the speaker changes | MIT | [pyannote/segmentation-3.0](https://huggingface.co/pyannote/segmentation-3.0) |

CC-BY-4.0 asks for the maker to be named: this table does it, and so does Account, Recordings in the app.
The only change to the NVIDIA models is their conversion to int8 ONNX, made by sherpa-onnx.
