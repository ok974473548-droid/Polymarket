# Nebula: R8 rules for the release build (3.6).

# The copy wizard keeps its draft in the saved state as a Serializable.
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# Crash reports stay readable: keep file names and line numbers.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 3.21: TradingView Lightweight Charts turns its option and data classes into JSON for the chart page with Gson,
# by field names, and ships no rules of its own: its classes keep their names and members.
-keep class com.tradingview.lightweightcharts.** { *; }
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
