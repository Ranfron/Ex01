# Explorer Pro - ProGuard / R8 rules
#
# The app uses no reflection and no serialization. AndroidX / Material ship their own consumer rules,
# so no keep rules are required.

# Readable crash reports: keep line numbers, hide the original file name.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Network locations: SSH and SMB libraries find their algorithms and classes by name,
# and BouncyCastle is used as a security provider. Keep them whole in release builds.
-keep class net.schmizz.sshj.** { *; }
-keep class com.hierynomus.** { *; }
-keep class org.bouncycastle.** { *; }
-dontwarn net.schmizz.sshj.**
-dontwarn com.hierynomus.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**
-dontwarn java.lang.management.**
