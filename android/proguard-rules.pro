# O kotlinx.serialization já traz as próprias regras

# O JNA encontra classes, campos e métodos pelo nome, a partir do código nativo
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep interface * extends com.sun.jna.** { *; }
-dontwarn java.awt.**
