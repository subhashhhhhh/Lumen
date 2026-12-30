#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -ne 4 ]; then
    echo "Usage: bash $0 COMPILER_PY QAIRT_LIB_DIR INPUT_DIR ASSET_DIR" >&2
    exit 2
fi

tool_dir=$(cd -- "$(dirname -- "$0")" && pwd)
compiler=$1
qairt_lib_dir=$2
input_dir=$3
asset_dir=$4
test -f "$compiler"
test -f "$qairt_lib_dir/libQnnHtp.so"
(cd -- "$input_dir" && sha256sum -c "$tool_dir/inputs.sha256")

work_dir=$(mktemp -d)
trap 'rm -rf -- "$work_dir"' EXIT
mkdir -p -- "$work_dir/lumen-npu/SM8975" "$work_dir/lumen-npu/reference"
export LD_LIBRARY_PATH="$qairt_lib_dir${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
for model in adaface_ir101 ocr_det siglip_visual; do
    python3 "$compiler" "$input_dir/$model.tflite" 103 "$work_dir/compiler-output"
    mv -- "$work_dir/compiler-output/${model}_Qualcomm_103_apply_plugin.tflite" "$work_dir/lumen-npu/SM8975/$model.tflite"
done

reference_url=https://huggingface.co/subhashhhhhh/lumen-npu/resolve/be08e8866f5f1a265ddec7163f5ff244939f237a/reference
for model in adaface_ir101 siglip_visual; do
    curl --fail --location --silent --show-error "$reference_url/$model.bin" -o "$work_dir/lumen-npu/reference/$model.bin"
done

(cd -- "$work_dir" && grep -F '  lumen-npu/reference/' "$tool_dir/assets.sha256" | sha256sum -c -)
mkdir -p -- "$asset_dir/lumen-npu/SM8975" "$asset_dir/lumen-npu/reference"
while IFS=' ' read -r _ path; do
    cp -- "$work_dir/$path" "$asset_dir/$path"
done < "$tool_dir/assets.sha256"
