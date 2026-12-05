# Obsidian's own classes stay as written: they're the part most likely to be reached by name
# (manifest services, kotlinx.serialization, the accessibility and notification services).
-keep class tv.obsidian.home.** { *; }

# Small libraries kept whole so nothing they look up by reflection disappears.
-keep class dadb.** { *; }
-keep class fi.iki.elonen.** { *; }
-keep class com.google.zxing.** { *; }
-dontwarn dadb.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**

# Readable crash reports (names stay the same); the speed comes from optimizing, not renaming.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
