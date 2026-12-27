# Explorer Pro - ProGuard / R8 rules
#
# The app uses no reflection and no serialization. AndroidX / Material ship their own consumer rules,
# so no keep rules are required.

# Readable crash reports: keep line numbers, hide the original file name.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Shizuku: its newProcess method is called by name, so it must keep its name.
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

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

# ----------------------------------------------------------------------------------------------------
# R8 "Missing classes detected" (this stopped the release build at :app:minifyReleaseWithR8).
#
# The two keep rules above keep every SSH and SMB class, so R8 also follows what those classes mention:
#  - SMB (smbj) sends events over "mbassador" (net.engio.mbassy). Its optional expression-language
#    filter mentions javax.el.*, which Android does not have and which is never used here.
#  - SSH (sshj) uses the "eddsa" library (net.i2p.crypto.eddsa) for ed25519 keys. One of its classes mentions
#    sun.security.x509.X509Key, a JDK-internal class that Android does not have. That code is never reached.
# Telling R8 not to warn is the standard answer for classes that are mentioned but never run.
-dontwarn javax.el.**
-dontwarn sun.security.x509.**
-dontwarn net.engio.mbassy.**
-dontwarn net.i2p.crypto.eddsa.**

# Other optional things the same libraries (and Apache Commons Compress, OkHttp) can mention. Harmless to list:
# if a class is not there, nothing happens; if one day it is, the build still does not stop.
-dontwarn com.jcraft.jzlib.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.brotli.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# These two libraries find their own classes by NAME while the app runs (mbassador reads its @Handler
# annotations, the eddsa security provider lists its classes as text), so R8 must not rename or remove them.
-keep class net.engio.mbassy.** { *; }
-keep class net.i2p.crypto.eddsa.** { *; }
# PDFBox reads fonts and images with parts that Android does not have (java.awt) or that this app does not include (JPEG 2000).
-dontwarn com.gemalto.jp2.**
-dontwarn com.tom_roush.pdfbox.**
-dontwarn org.apache.pdfbox.**
-dontwarn java.awt.**
-dontwarn javax.imageio.**
# zstd-jni is called from native code, which looks up its classes and fields by name.
-keep class com.github.luben.zstd.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,Exceptions
# The terminal's callback interfaces are answered by method name (see PtyActivity).
-keep class com.termux.** { *; }
# Apache MINA SSHD (SFTP server) loads parts of itself by name.
-keep class org.apache.sshd.** { *; }
-dontwarn org.apache.sshd.**
-dontwarn org.slf4j.**
# LuaJ looks up its libraries by name; parts for desktop Java are not in the app.
-keep class org.luaj.** { *; }
-dontwarn org.luaj.**
-dontwarn javax.script.**
-dontwarn org.apache.bcel.**

# Shizuku's service: Shizuku starts it by class name and calls it through AIDL stubs.
-keep class com.example.explorerpro.shizuku.** { *; }
-keep class * extends android.os.IInterface { *; }

# jaudiotagger finds its readers and writers by name
-keep class org.jaudiotagger.** { *; }
-dontwarn org.jaudiotagger.**

# apksig loads its parsers by name
-keep class com.android.apksig.** { *; }
-dontwarn com.android.apksig.**
