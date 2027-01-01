# SM8975 NPU debug build

Lumen AI uses the Android SoC model to select per-chip, ahead-of-time compiled models. Upstream builds the models in [Lumen's model compiler repository](https://github.com/subhashhhhhh/lumen-npu-build) and the app normally downloads them from a pinned [Hugging Face snapshot](https://huggingface.co/subhashhhhhh/lumen-npu/tree/be08e8866f5f1a265ddec7163f5ff244939f237a). Its downloader verifies SHA-256 and the app checks NPU inference against CPU results before indexing. The pinned snapshot has no SM8975 directory.

This debug build packages the three SM8975 models and two CPU reference outputs in the APK. The model pack downloader checks the APK assets first. Accurate search uses SigLIP 2, OCR uses the NPU for detection, and Accurate faces uses AdaFace. The regular Gradle build uses its normal model distribution.

## Compile the models

Use Linux x86-64, Python 3.12, LiteRT 2.5.0 and Qualcomm SDK package 2.5.0 with QAIRT 2.53.0.261127. The QAIRT host libraries are in the SDK's `lib/x86_64-linux-clang` directory. QNN SoC ID `103` targets SM8975 / Hexagon v85. The 2.5.0 compiler accepts the ID even though it does not resolve the SM8975 name. The mapping is in [LiteRT's Qualcomm table](https://github.com/google-ai-edge/LiteRT/blob/d6a9d8485b56e9b774015d4e0a4cbc204d37ea52/litert/vendors/qualcomm/supported_soc.csv).

Get the three TFLite inputs from the upstream [inputs release](https://github.com/subhashhhhhh/lumen-npu-build/releases/tag/inputs). Run the following from the Lumen checkout. Supply the actual input and QAIRT directories.

```sh
python3 -m pip install ai-edge-litert==2.5.0 ai-edge-litert-sdk-qualcomm==2.5.0
git clone https://github.com/subhashhhhhh/lumen-npu-build.git build/lumen-npu-build
git -C build/lumen-npu-build checkout --detach 26d6a010d30b9ce1c67af7dc3fa3ed92ee1edf24
bash tools/npu/sm8975/compile.sh build/lumen-npu-build/compile.py /path/to/qairt/lib/x86_64-linux-clang /path/to/inputs build/sm8975/rebuilt-assets
```

The script checks `inputs.sha256` and verifies the downloaded CPU reference outputs. Compiler runs can produce different model bytes from the same inputs. `assets.sha256` and `lumen-ai.patch` pin the previously tested bundle. When adopting a new compilation, run `python3 tools/npu/sm8975/pin_assets.py build/sm8975/rebuilt-assets` to record its sizes and hashes. Place the chosen bundle in `build/sm8975/assets/lumen-npu` on the Android build host, apply the matching catalog patch to the pinned checkout, and repeat the hardware tests. Gradle verifies the selected assets before packaging.

## Build and test the APK

Prepare the pinned Lumen AI checkout once, from the Lumen checkout root. If you already have a sibling `../lumen-ai` checkout, use an isolated Lumen checkout for this build to avoid competing Gradle substitutions.

```sh
git clone https://github.com/subhashhhhhh/lumen-ai.git build/lumen-ai-sm8975
git -C build/lumen-ai-sm8975 checkout --detach b53829ca639b738fbaf9538d83d4defdad258f5d
git -C build/lumen-ai-sm8975 apply ../../tools/npu/sm8975/lumen-ai.patch
./gradlew -I tools/npu/sm8975/assemble.init.gradle :app:assembleDebug :app:assembleDebugAndroidTest
```

The init script uses LiteRT 2.5.0 and QAIRT 2.53 only for the app debug variant. It checks the five bundle files against the manifest and rejects unlisted assets. On Windows, use `./gradlew.bat` for the Gradle command. The app APK is at `app/build/outputs/apk/debug/app-debug.apk`. Install both APKs on an SM8975 phone and install Lumen's text recognition pack for the OCR CPU reference. Then run the three NPU comparisons. This suite is part of the opt-in debug build and skips other chips.

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class com.subhashh.lumen.Sm8975DeviceTest com.subhashh.lumen.debug.test/androidx.test.runner.AndroidJUnitRunner
```

## Distribution

The debug APK already carries its SM8975 models. For on-demand distribution in a public release, verify the redistribution terms of the original weights, then publish the three `SM8975/*.tflite` files to a model repository you control or coordinate an upstream addition. Route just that chipset to the published snapshot in the Lumen AI catalog, with the corresponding file sizes and hashes. On-demand downloads keep the extra 387 MB out of the APK. Git tracks the build scripts and checksums, while APKs, weights, and test logs live under ignored build directories.
