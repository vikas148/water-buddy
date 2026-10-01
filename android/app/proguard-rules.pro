# Keep Rive and kotlinx.serialization models as needed.

# Credential Manager (Sign in with Google) finds its Play services provider by reflection.
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
