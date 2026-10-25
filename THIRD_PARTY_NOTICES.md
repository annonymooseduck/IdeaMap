# Speech engine and model notices

IdeaMap bundles sherpa-onnx 2.0.0 (Apache-2.0), ONNX Runtime through its Android
runtime (MIT), and converted/quantized OpenAI Whisper base model weights (MIT).
Upstream license texts are distributed in APK assets/licenses and in this source tree.

- Runtime: https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.0
- ONNX Runtime: https://github.com/microsoft/onnxruntime
- Whisper: https://github.com/openai/whisper
- Converted model: https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/tree/bb53ee204431c90d314c1cc08d28d23e5b7927cc

Exact download URLs and SHA-256 hashes are in tools/stt-dependencies.json.
Run tools/fetch_stt.py to reproduce ignored build inputs. Recordings and transcripts
are never uploaded by this script. See upstream projects for additional dependencies.
