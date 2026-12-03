#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
out="$(mktemp -d)"
trap 'rm -rf "$out"' EXIT
src="$root/app/src/main/java/app/echovoid/nativev3"
javac -d "$out" "$src"/{ManualGateDsp,SparseImpulseReverb,SignalAnalysis,PcmWavWriter,AsyncWavCapture}.java "$root/tests/DspTest.java"
java -cp "$out" app.echovoid.nativev3.DspTest
