# app_process invokes this static entry point outside the app's call graph.
# Its implementation and dependencies can still be optimized.
-keep,allowoptimization class ds.cooltool.shelllink.ShellLinkHelper {
    public static void main(java.lang.String[]);
}

# Conscrypt includes adapters for pre-API-21 platform TLS implementations.
# Our minSdk is 26; these absent hidden platform types are never used.
-dontwarn com.android.org.conscrypt.SSLParametersImpl
-dontwarn org.apache.harmony.xnet.provider.jsse.SSLParametersImpl
