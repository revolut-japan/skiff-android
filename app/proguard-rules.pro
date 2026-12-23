# JSch instantiates its algorithms reflectively by class name
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.bouncycastle.**
-dontwarn org.apache.logging.log4j.**
-dontwarn org.slf4j.**
-dontwarn org.ietf.jgss.**
-dontwarn com.sun.jna.**
-dontwarn org.newsclub.net.unix.**
# Open-source app: readable stack traces matter more than obfuscation,
# and the end-to-end test drives these classes in the shrunk release build.
-dontobfuscate
-keep class dev.skiff.ssh.** { *; }
-keep class kotlin.** { *; }
-keep class androidx.tracing.** { *; }
-keep class androidx.concurrent.futures.** { *; }
-dontwarn androidx.concurrent.futures.**
