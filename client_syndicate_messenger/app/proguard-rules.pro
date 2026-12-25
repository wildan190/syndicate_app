# ProGuard rules for Syndic Messenger
-keep class com.jetamp.syndicate_app.** { *; }
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**
-keep class okhttp3.** { *; }
-dontwarn okhttp3.**
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
