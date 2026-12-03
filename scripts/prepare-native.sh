#!/usr/bin/env bash
set -euo pipefail
mkdir -p third_party
if [ ! -d third_party/demucs-android/.git ]; then
  git clone --recursive https://github.com/jPaauwe/demucs-android.git third_party/demucs-android
else
  git -C third_party/demucs-android submodule update --init --recursive
fi
