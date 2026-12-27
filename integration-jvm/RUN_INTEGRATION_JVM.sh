#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
OUT=build/integration-test-classes
mkdir -p "$OUT"
ROOT=app/src/main/java/org/vault/exporter
javac -d "$OUT" \
  integration-jvm/fakes/org/json/*.java \
  integration-jvm/fakes/android/content/Context.java \
  integration-jvm/fakes/org/vault/exporter/*.java \
  "$ROOT"/{OfflineArchiveFixture,ExportEngine,HistoryCursor,StagingCipher,ChunkedVault,ResumeStore,ArchiveWriter,ArchiveVerifier,TelegramRateLimit,ExportFailureMessages}.java \
  integration-jvm/TestHardenedExportEngine.java integration-jvm/TestEngineBoundedMemory.java \
  integration-jvm/TestOfflineArchiveFixture.java integration-jvm/TestLargeHistory.java integration-jvm/TestManySenders.java integration-jvm/TestExportFailureMessages.java integration-jvm/TestPinnedTdlibSchema.java
java -Xmx128m -cp "$OUT" org.vault.exporter.TestExportFailureMessages
java -Xmx128m -cp "$OUT" TestPinnedTdlibSchema
java -Xmx128m -cp "$OUT" TestHardenedExportEngine
java -Xmx32m -cp "$OUT" TestEngineBoundedMemory
java -Xmx64m -cp "$OUT" TestOfflineArchiveFixture

if [[ "${VAULT_RUN_LARGE_HISTORY:-0}" == 1 ]]; then
  java -Xmx128m -cp "$OUT" TestLargeHistory
fi

if [[ "${VAULT_RUN_MANY_SENDERS:-0}" == 1 ]]; then
  java -Xmx128m -cp "$OUT" TestManySenders
fi
