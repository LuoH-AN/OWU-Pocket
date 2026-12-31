#!/usr/bin/env bash
set -euo pipefail

# The Android JNI sources and pinned submodules exactly match the official release.
# Reuse those ARM64 binaries; keep the complete matching source in this repository.
git fetch --no-tags --depth=1 https://github.com/newo-ether/Agora.git refs/tags/v2.4.1:refs/tags/v2.4.1
git diff --exit-code v2.4.1 HEAD -- app/src/main/cpp .gitmodules
test "$(git rev-parse v2.4.1:thirdparty/llama.cpp)" = "$(git rev-parse HEAD:thirdparty/llama.cpp)"
test "$(git rev-parse v2.4.1:thirdparty/proot)" = "$(git rev-parse HEAD:thirdparty/proot)"
mkdir -p .build-owu-runtime app/src/main/jniLibs/arm64-v8a app/src/main/jniLibs/x86_64
curl -fL --retry 5 --retry-all-errors -o .build-owu-runtime/agora-v2.4.1.apk \
  https://github.com/newo-ether/Agora/releases/download/v2.4.1/app-release.apk
echo 'a324b89ccb51aa77a4f6d6da9b32bbe33a2d4b860c729edf6b83d5a99ebfe5d1  .build-owu-runtime/agora-v2.4.1.apk' | sha256sum -c -
python - <<'PY'
from pathlib import Path
from zipfile import ZipFile
with ZipFile('.build-owu-runtime/agora-v2.4.1.apk') as apk:
    for name in apk.namelist():
        if not name.startswith('lib/arm64-v8a/') or not name.endswith('.so'):
            continue
        filename = Path(name).name
        if 'sherpa' in filename or 'onnxruntime' in filename:
            continue
        Path('app/src/main/jniLibs/arm64-v8a', filename).write_bytes(apk.read(name))
for name in ['libagora_llama.so', 'libagora_proot.so', 'libproot_exec.so']:
    assert Path('app/src/main/jniLibs/arm64-v8a', name).is_file(), name
PY

# Phone APK builds use the matching ARM64 release runtime only.
if [[ "${1:-}" == "--release-only" ]]; then
  exit 0
fi

# The unchanged original UI is tested on an x86_64 Android emulator.
if [[ ! -f app/src/main/jniLibs/x86_64/libagora_llama.so || ! -f app/src/main/jniLibs/x86_64/libagora_proot.so || ! -f .build-owu-runtime/x86_64/bin/libllama-common.so ]]; then
cmake -S app/src/main/cpp -B .build-owu-runtime/x86_64 -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_HOME/ndk/28.2.13676358/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=x86_64 -DANDROID_PLATFORM=android-26 -DANDROID_STL=c++_shared \
  -DCMAKE_BUILD_TYPE=Release \
  -DCMAKE_LIBRARY_OUTPUT_DIRECTORY="$PWD/app/src/main/jniLibs/x86_64"
cmake --build .build-owu-runtime/x86_64 --target agora_llama agora_proot --parallel 2
fi
cp .build-owu-runtime/x86_64/bin/*.so app/src/main/jniLibs/x86_64/
cp "$ANDROID_HOME/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/x86_64-linux-android/libc++_shared.so" \
  app/src/main/jniLibs/x86_64/
python - <<'PY'
import os
import re
import subprocess
from pathlib import Path
toolchain = Path(os.environ['ANDROID_HOME']) / 'ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64'
reader = toolchain / 'bin/llvm-readelf'
for abi, triple in [('arm64-v8a', 'aarch64-linux-android'), ('x86_64', 'x86_64-linux-android')]:
    system = {library.name for library in (toolchain / 'sysroot/usr/lib' / triple / '26').glob('*.so')}
    directory = Path('app/src/main/jniLibs') / abi
    packaged = {library.name for library in directory.glob('*.so')}
    for library in directory.glob('*.so'):
        dynamic = subprocess.check_output([str(reader), '-d', str(library)], text=True)
        needed = set(re.findall(r'\(NEEDED\).*?\[(.*?)\]', dynamic))
        missing = needed - system - packaged
        assert not missing, f'{abi}/{library.name}: missing dependencies {sorted(missing)}'
    print(f'Verified {len(packaged)} original native libraries for {abi}')
PY
