# Native engine dependency

The Android build uses the MIT-licensed Demucs Android engine:
https://github.com/jPaauwe/demucs-android

Run `bash scripts/prepare-native.sh` before building locally. The GitHub Actions workflow does this automatically. The upstream repository and its Eigen submodule are fetched at build time rather than copied into this repository.
