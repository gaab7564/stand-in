# The Xposed framework creates the entry class by the name written in java_init.list.
-keep class io.github.gaab7564.standin.hook.StandInModule { <init>(); }

# Readable stack traces; the source is public anyway.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable
