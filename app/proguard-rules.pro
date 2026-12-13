-keepattributes Signature,InnerClasses,EnclosingMethod

# MlKitInitProvider discovers these registrars by class name and calls a no-arg constructor.
-keep class com.google.mlkit.** implements com.google.firebase.components.ComponentRegistrar {
    public <init>();
}
