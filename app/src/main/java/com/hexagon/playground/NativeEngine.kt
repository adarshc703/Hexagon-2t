package com.hexagon.playground

class NativeEngine {
    companion object { init { System.loadLibrary("hexagon_jni") } }
    external fun diagnostics(): String
    external fun load(modelPath: String, backend: String): String
    external fun generate(prompt: String): String
    external fun isLoaded(): Boolean
}
