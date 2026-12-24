# Speech engine and model notices

IdeaMap bundles sherpa-onnx 2.0.0 (Apache-2.0), ONNX Runtime through its Android
runtime (MIT), and downloads converted/quantized OpenAI Whisper base model weights (MIT) on the phone.
Upstream license texts are distributed in APK assets/licenses and in this source tree.

- Runtime: https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.0
- ONNX Runtime: https://github.com/microsoft/onnxruntime
- Whisper: https://github.com/openai/whisper
- Converted model: https://huggingface.co/csukuangfj/sherpa-onnx-whisper-base/tree/bb53ee204431c90d314c1cc08d28d23e5b7927cc

Exact download URLs and SHA-256 hashes are in tools/stt-dependencies.json.
Run tools/fetch_stt.py to reproduce ignored build inputs. Recordings and transcripts
are never uploaded by this script. See upstream projects for additional dependencies.

## HTTP client (0.3.0)

Retrofit 2.11.0, OkHttp 4.12.0 and Okio are Apache-2.0 software from Square and
their contributors. The Apache-2.0 license text is included in assets/licenses/sherpa-onnx-LICENSE.txt.
Upstream sources: https://github.com/square/retrofit and https://github.com/square/okhttp
and https://github.com/square/okio. Build dependencies use Maven Central artifacts.
org.json:json:20240303 and MockWebServer are host-test-only dependencies, not bundled in the application APK.

## Offline map renderer (0.4.0)

- markmap-lib and markmap-view 0.18.12: MIT, https://github.com/markmap/markmap
- D3 7.9.0: ISC, https://github.com/d3/d3

Exact upstream licenses are bundled alongside the scripts in assets/mindmap/vendor.
tools/markmap-vendor.json records package integrity and bundle SHA-256 hashes.
markmap-lib also includes bundled dependencies; see its package/source for credits.

## Local cleanup and downloaded weights (0.5.0)

LiteRT-LM 0.18.1 (https://github.com/google-ai-edge/LiteRT-LM/tree/v0.18.1)
is Apache-2.0. The Apache-2.0 text is included in assets/licenses/sherpa-onnx-LICENSE.txt.
Qwen3 1.7B and 4B weights are Apache-2.0, downloaded separately from LiteRT Community's
converted artifacts; upstream model notices are retained in assets/licenses/Qwen3-LICENSE.txt.
Sources: https://huggingface.co/Qwen/Qwen3-1.7B and https://huggingface.co/Qwen/Qwen3-4B.
Exact artifact revisions, filenames, sizes and SHA-256 checksums are in ModelCatalog.kt.
No cleanup weights are downloaded on the build laptop or committed to Git.

## Local GGUF inference (0.12.0)

The native runtime uses llama.cpp (MIT) and Khronos OpenCL headers (Apache-2.0).
Sources and archive hashes are pinned in tools/fetch_gguf_deps.py. The APK includes
their license texts under assets/licenses. The device supplies the OpenCL driver.
The separately downloaded [Qwen3 4B GGUF](https://huggingface.co/Qwen/Qwen3-4B-GGUF)
is covered by the Qwen3 Apache-2.0 license included in assets/licenses.
