#!/usr/bin/env bash
set -euo pipefail

apk=$1
analyzer="${ANDROID_HOME:?}/cmdline-tools/latest/bin/apkanalyzer"

# Check final DEX names without an R8 mapping. JNI resolves these exact
# signatures even when Kotlin code never calls them directly.
check_method() {
    local class=$1 method=$2 output
    output=$("$analyzer" dex code --class "com.google.ai.edge.litertlm.$class" --method "$method" "$apk")
    if ! grep -F -- "$method" <<< "$output" >/dev/null; then
        echo "Missing LiteRT JNI method in $apk: $class.$method" >&2
        exit 1
    fi
}

check_method 'InputData$Text' 'getText()Ljava/lang/String;'
check_method 'InputData$Image' 'getBytes()[B'
check_method 'InputData$Audio' 'getBytes()[B'
check_method EmbeddingResponse '<init>([F)V'
check_method ConversationConfig 'getSamplerConfig()Lcom/google/ai/edge/litertlm/SamplerConfig;'
check_method ResponseCallback 'onNext(Ljava/lang/String;)V'
check_method ResponseCallback 'onDone()V'
check_method ResponseCallback 'onError(Ljava/lang/Throwable;)V'
