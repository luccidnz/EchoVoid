#!/usr/bin/env bash
# Reproduce the standalone side-by-side engineering tester using the owner's V4 APK.
set -euo pipefail
if [ "$#" -ne 2 ]; then echo "Usage: build_recovered_tester.sh OLD_V4_APK OUTPUT_APK" >&2; exit 2; fi
: "${ANDROID_HOME:?Set ANDROID_HOME to Android SDK}"
: "${JAVA_HOME:?Set JAVA_HOME to JDK 17+}"
: "${ECH0_TESTER_KEYSTORE:?Set ECH0_TESTER_KEYSTORE to a locally controlled signing keystore}"
: "${ECH0_TESTER_KS_PASS:?Set ECH0_TESTER_KS_PASS}"
: "${ECH0_TESTER_ALIAS:?Set ECH0_TESTER_ALIAS}"
export PATH="$JAVA_HOME/bin:$PATH"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OLD="$(realpath "$1")"; OUT="$(realpath -m "$2")"; mkdir -p "$(dirname "$OUT")"
BT="${ECH0_BUILD_TOOLS:-$ANDROID_HOME/build-tools/36.0.0}"
JAR="${ECH0_ANDROID_JAR:-$ANDROID_HOME/platforms/android-36/android.jar}"
BUILD="$(mktemp -d)"; trap 'rm -rf "$BUILD"' EXIT
mkdir -p "$BUILD/res/raw" "$BUILD/res/drawable" "$BUILD/gen" "$BUILD/classes" "$BUILD/dex"
python3 - "$OLD" "$BUILD" "$ROOT" <<'PY'
import zipfile,json,hashlib,wave,io,pathlib,sys
old,build,root=map(pathlib.Path,sys.argv[1:])
dest=build/'res/raw'
with zipfile.ZipFile(old) as z:
    entries=json.loads(z.read('res/raw/bank_manifest.json'))
    expected={'bank_middle_female_a','bank_female_b','bank_female_c','bank_male_a','bank_male_b','bank_older_male_a','bank_voice_a','bank_mixed'}
    assert {e['resource'] for e in entries}==expected and len(entries)==8
    hashes=set()
    for e in entries:
        name=e['resource']+'.wav';data=z.read('res/raw/'+name)
        assert hashlib.sha256(data).hexdigest()==e['wav_sha256'],name
        with wave.open(io.BytesIO(data)) as w:
            assert (w.getframerate(),w.getsampwidth(),w.getnchannels())==(16000,2,1)
            assert w.getnframes()/w.getframerate()==180
            h=hashlib.sha256(w.readframes(w.getnframes())).hexdigest()
        assert h not in hashes
        hashes.add(h);e['pcm_sha256']=h
        e['source_recovery']='Exact V4 tester WAV; original sequence hash retained. Per-chunk sequence not included in V4 manifest.'
        (dest/name).write_bytes(data)
    (dest/'bank_manifest.json').write_text(json.dumps(entries,indent=2))
s=(root/'app/src/main/AndroidManifest.xml').read_text()
s=s.replace('<manifest ', '<manifest package="app.echovoid.nativev3.genvtester" ')
s=s.replace('${applicationId}','app.echovoid.nativev3.genvtester')
s=s.replace('android:name=".MainActivity"','android:name="app.echovoid.nativev3.MainActivity"').replace('android:name=".EvidenceProvider"','android:name="app.echovoid.nativev3.EvidenceProvider"')
s=s.replace('android:label="Ech0Void"','android:label="Ech0Void Gen V"')
(build/'AndroidManifest.xml').write_text(s)
PY
cp "$ROOT/app/src/main/res/drawable/ic_void.xml" "$BUILD/res/drawable/"
"$BT/aapt2" compile --dir "$BUILD/res" -o "$BUILD/resources.zip"
"$BT/aapt2" link --manifest "$BUILD/AndroidManifest.xml" -I "$JAR" --min-sdk-version 24 --target-sdk-version 35 --version-code 500 --version-name 5.0.0-generation-v-alpha.1 --custom-package app.echovoid.nativev3 --java "$BUILD/gen" -o "$BUILD/base.apk" "$BUILD/resources.zip"
javac --release 17 -cp "$JAR" -d "$BUILD/classes" "$BUILD/gen/app/echovoid/nativev3/R.java" "$ROOT"/app/src/main/java/app/echovoid/nativev3/*.java
mapfile -t classes < <(find "$BUILD/classes" -type f -name '*.class')
"$BT/d8" --lib "$JAR" --min-api 24 --output "$BUILD/dex" "${classes[@]}"
cp "$BUILD/base.apk" "$BUILD/unsigned.apk"
(cd "$BUILD/dex" && zip -q -0 "$BUILD/unsigned.apk" classes.dex)
"$BT/zipalign" -f -p 4 "$BUILD/unsigned.apk" "$BUILD/aligned.apk"
"$BT/apksigner" sign --ks "$ECH0_TESTER_KEYSTORE" --ks-pass env:ECH0_TESTER_KS_PASS --ks-key-alias "$ECH0_TESTER_ALIAS" --out "$OUT" "$BUILD/aligned.apk"
"$BT/apksigner" verify --verbose "$OUT"
