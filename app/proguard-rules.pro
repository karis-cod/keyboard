# NimbusKey ProGuard/R8 rules.
#
# Populated incrementally as modules are added (SRS §13.7 requires tight,
# non-broad keep-rules — obfuscation coverage should be maximized, not
# broadly exempted).

# Phase 3B: ONNX Runtime Mobile (com.microsoft.onnxruntime) uses JNI to
# call into its native inference engine; its public API classes must keep
# their method signatures so the native side can still resolve them.
-keep class ai.onnxruntime.** { *; }

# Phase 3B: kotlinx.serialization generates a companion `$serializer`
# object per @Serializable class via reflection-free codegen, but R8 can
# still strip the generated (de)serializer if it doesn't see it referenced
# directly — keeping this project's own @Serializable DTOs/models (not a
# blanket third-party rule) is the tight, scoped exception SRS §13.7 calls
# for rather than exempting kotlinx.serialization broadly.
-keepclassmembers class com.nimbuskey.ime.language.pack.data.remote.** {
    *** Companion;
}
-keepclasseswithmembers class com.nimbuskey.ime.language.pack.data.remote.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.nimbuskey.ime.translation.offline.TokenizerVocabFile {
    *** Companion;
}
-keepclasseswithmembers class com.nimbuskey.ime.translation.offline.TokenizerVocabFile {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class com.nimbuskey.ime.language.pack.storage.LanguagePackManifest {
    *** Companion;
}
-keepclasseswithmembers class com.nimbuskey.ime.language.pack.storage.LanguagePackManifest {
    kotlinx.serialization.KSerializer serializer(...);
}
