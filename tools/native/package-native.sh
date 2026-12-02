#!/bin/sh
# Builds the RAW libraries (app/src/main/cpp: LibRaw's libraw.so and Lumen's liblumen_raw.so) for
# the ABIs Lumen ships, and packs them for machines without an NDK, such as the Linux ARM build
# server (see lumen.nativeLibs in app/build.gradle.kts).
#
#   tools/native/package-native.sh [output folder]     default: build/native-prebuilt
#
# Needs the NDK and CMake from the Android SDK (no Gradle). Run it again whenever app/src/main/cpp
# changes: builds that use the output check its SOURCE_HASH against the sources.
set -eu
cd "$(dirname "$0")/../.."
out="${1:-build/native-prebuilt}"
sdk="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
ndk="$sdk/ndk/30.0.16248370"
cmake="$sdk/cmake/4.1.2/bin/cmake"
[ -x "$cmake" ] || cmake=$(command -v cmake)
ninja="$sdk/cmake/4.1.2/bin/ninja"
[ -x "$ninja" ] || ninja=$(command -v ninja)
strip=$(ls "$ndk"/toolchains/llvm/prebuilt/*/bin/llvm-strip | head -1)
work=build/native-work

rm -rf "$out"
for abi in arm64-v8a x86_64; do
    "$cmake" -S app/src/main/cpp -B "$work/$abi" -G Ninja -DCMAKE_MAKE_PROGRAM="$ninja" \
        -DCMAKE_TOOLCHAIN_FILE="$ndk/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$abi" -DANDROID_PLATFORM=android-30 -DANDROID_STL=c++_static \
        -DCMAKE_BUILD_TYPE=Release -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" > /dev/null
    "$cmake" --build "$work/$abi" > /dev/null
    mkdir -p "$out/$abi"
    for lib in libraw.so liblumen_raw.so; do
        cp "$work/$abi/$lib" "$out/$abi/"
        "$strip" --strip-unneeded "$out/$abi/$lib"
    done
done
# The hash app/build.gradle.kts computes: of each source file's hash line, in sorted order.
(cd app/src/main/cpp && find . -type f | LC_ALL=C sort | xargs shasum -a 256 | shasum -a 256 | cut -d" " -f1) > "$out/SOURCE_HASH"
echo "Packed into $out (sources $(cut -c1-12 "$out/SOURCE_HASH")):"
ls -l "$out"/*/
