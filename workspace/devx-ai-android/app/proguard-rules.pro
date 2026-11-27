# Keep DEVX AI JNI native bridge methods
-keep class com.devx.ai.engine.LlamaBridge { *; }
-keep class com.devx.ai.data.** { *; }
-dontwarn org.eclipse.jgit.**
-dontwarn java.lang.management.**
