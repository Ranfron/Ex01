# Explorer Pro - ProGuard / R8 rules
#
# The app uses no reflection and no serialization. AndroidX / Material ship their own consumer rules,
# so no keep rules are required.

# Readable crash reports: keep line numbers, hide the original file name.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
