# Experimental GGUF benchmark

This optional debug build adds a local benchmark under Local models. It includes a llama.cpp smoke test and a synthetic transcript workload comparison with LiteRT. Running the benchmark leaves both model selections unchanged. Build 59 also offers a separate opt-in GGUF privacy scanner under Local models. Choose Use GGUF for privacy scans and select Qwen3-4B-Q4_K_M.gguf in Downloads/Models. Cleanup still uses LiteRT.

## Build

Install the Android SDK, NDK 27.2.12479018, CMake 3.22.1, JDK 21 and Python 3. From the project root run

```powershell
python tools/fetch_gguf_deps.py
.\gradlew.bat :app:assembleDebug -PideamapGgufProbe=true
```

The fetch script downloads pinned llama.cpp and Khronos OpenCL header archives and checks their SHA-256 hashes. Extracted sources are ignored by Git. Set `IDEAMAP_GGUF_DEPS` to an existing directory with the same `llama` and `opencl` subdirectories to reuse an extracted copy.

Starting in v0.12.0, all builds include the native runtime. Only debug builds with the probe flag expose the benchmark screen. The OpenCL library built during linking is excluded from the APK so Android can use the device library. GPU availability depends on the phone and its OpenCL support.

## Run

Open Local models, then Experimental GGUF benchmark. Choose a local, seekable GGUF file in the document picker. Leave GPU checked for the OpenCL run. Copy the report when it finishes. Uncheck GPU for a CPU comparison if desired.

Use a single-file GGUF. IdeaMap duplicates the document provider's open file descriptor, checks that it can read and rewind the GGUF header, then passes a stream to llama.cpp. The stream stays open until the model is released. This avoids reopening a provider-granted file by path and does not create a second copy of the model.

If the document cannot seek, choose a local copy in Downloads. A missing GGUF signature indicates that the selected file did not start with the expected four bytes. For a loader error, compare the file checksum with a known working copy and record the error with the requested backend. Check the reported device and offloaded layer count before concluding that GPU inference worked.

The smoke test uses a 512-token context and at most 16 generated tokens. GPU allocations may be only partly reflected in app PSS, so compare available RAM as well.


## Transcript workloads

Run `python production_cases.py` in the benchmark workspace to generate `suite.json`. The suite contains three fictional transcripts with four tasks each. The tasks cover direct cleanup, direct redaction, the production cleanup prompt and the first production name-scan request. Name-scan inputs use numbered phone and email placeholders. This test scores raw model responses. Production validation, repair retries and final placeholder application are outside its scope.

Use a debuggable APK with GGUF enabled. If ADB lists multiple targets, add `-s SERIAL` to each command. From the benchmark workspace, write the suite into the app's private files directory.

```powershell
adb shell run-as com.hinz.ideamap mkdir -p files
Get-Content -LiteralPath .\suite.json -Raw -Encoding UTF8 |
    adb shell -T 'run-as com.hinz.ideamap sh -c "cat > files/benchmark-input.json"'
```

Open Experimental GGUF benchmark and select the Qwen model from Downloads/models. Use **Test GGUF tasks** for OpenCL and **Test LiteRT tasks** for the installed 4B LiteRT model. **Test LiteRT small** runs the installed smaller model. The GPU checkbox applies only to the 16-token smoke test. Verify the GGUF device and offloaded layers or the LiteRT backend in each report.

Both 4B workload runs default to a 2,048-token context. The small LiteRT run defaults to 4,096. To run the 4B comparison at 4,096, set the context override before either run. Remove the override afterward to restore the defaults.

```powershell
adb shell 'run-as com.hinz.ideamap sh -c "echo 4096 > files/benchmark-context.txt"'
```

After running and collecting both 4,096-token reports, remove the override.

```powershell
adb shell run-as com.hinz.ideamap rm -f files/benchmark-context.txt
```

To compare LiteRT 4B on CPU, set the private backend override, run **Test LiteRT tasks**, collect the report and then restore **AUTO**. AUTO prefers GPU and allows CPU fallback. This override applies to the debug workload only.

```powershell
adb shell 'run-as com.hinz.ideamap sh -c "echo CPU > files/benchmark-backend.txt"'
```

After collecting the CPU report, restore the backend.

```powershell
adb shell 'run-as com.hinz.ideamap sh -c "echo AUTO > files/benchmark-backend.txt"'
```

Collect each JSON report after the run completes. Archive the reports from each context and backend separately before running again. The smaller LiteRT model writes `litert-small-results.json`.

```powershell
adb exec-out run-as com.hinz.ideamap cat files/gguf-results.json |
    Set-Content -LiteralPath .\gguf-results.json -Encoding UTF8
adb exec-out run-as com.hinz.ideamap cat files/litert-results.json |
    Set-Content -LiteralPath .\litert-results.json -Encoding UTF8
```

## Earlier Samsung SM-S948B comparison before structured decoding

Both GPU backends completed the same 12 synthetic cases at each context size. GGUF offloaded all 37 layers to the Adreno 840. Results are from one run per configuration. The runtimes use different model exports, and starting available RAM varied across the runs.

| Model and context | Load (s) | Full run (s) | Median production cleanup (s) | Median production name scan (s) | Peak app PSS (KiB) | Available RAM before / minimum (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| GGUF 4B / 2,048 | 8.04 | 85.39 | 7.84 | 6.06 | 4,055,297 | 6,299 / 2,563 |
| LiteRT 4B / 2,048 | 14.90 | 78.44 | 6.62 | 3.19 | 5,360,435 | 6,038 / 1,936 |
| GGUF 4B / 4,096 | 8.10 | 84.39 | 7.14 | 6.01 | 4,163,270 | 6,483 / 2,510 |
| LiteRT 4B / 4,096 | 15.66 | 77.28 | 6.16 | 2.99 | 5,337,455 | 5,741 / 2,618 |

At 2,048 tokens, all production cleanup responses included the required end marker and matched all tracked fact phrases. GGUF applied 10 of 10 expected placeholders in direct redaction, and LiteRT applied 7 of 10. Across the three first-pass production name scans, GGUF returned strict JSON in 1 of 3 cases and found 0 of 7 exact spans. LiteRT returned strict JSON in all three and found 7 of 7 exact spans, with 4 of 7 correctly typed. Direct redaction and the app's production name scan ask the model to perform different tasks.

Peak app PSS is a sampled process measure that can miss GPU allocations and short spikes. Available RAM is a system measure affected by caching and other processes. At 2,048 tokens, Android did not signal low memory during either run. The minimum observed headroom over Android's reported low-memory threshold was 2,347 MiB for GGUF and 1,720 MiB for LiteRT.

Production LiteRT cleanup and name scanning check for 3,584 MiB of available RAM before loading the 4B model on SM-S948B devices with at least 10 GiB of total RAM. Android reporting low memory still blocks startup. The threshold is an admission estimate. Measured peak app PSS and system RAM during inference are separate quantities.

## Build 59 structured privacy results

The revised GGUF scanner constrains JSON generation and validates matches against the source. Both engines found all 25 expected entities. GGUF used 24.7% less sampled peak app memory. See the [build 59 comparison](GGUF_PRIVACY_59.md) for test conditions and limitations.
