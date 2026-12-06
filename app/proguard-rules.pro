-keepattributes Signature
-keep class app.New.ai.SentencePieceTokenizer { *; }

# ONNX Runtime JNI resolves Java tensor/value classes and constructors by name.
-keep class ai.onnxruntime.** { *; }
