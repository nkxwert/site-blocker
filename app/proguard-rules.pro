# Debug and verbose logs name the sites being looked up; leave them out of the
# release build, for privacy and a little speed. Warnings and errors stay.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
