# ML Kit makes these by name, from the manifest. Its own rule keeps the classes but not their constructors, so without
# this R8 removes the constructors and reading text or barcodes fails, in release builds only.
-keepclassmembers class * implements com.google.firebase.components.ComponentRegistrar {
    <init>();
}
