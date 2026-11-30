# Add project specific ProGuard rules here.
# Preserve Firestore model classes and @Keep annotated types for release builds.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class androidx.annotation.Keep
-keep @androidx.annotation.Keep class * { *; }
-keep class com.example.data.model.** { *; }

# WebRTC JNI and signaling classes
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
