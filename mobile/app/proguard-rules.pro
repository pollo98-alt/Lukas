# Reglas de R8 para el build release.

# Gson lee y escribe los campos por reflexión: si R8 les cambia el nombre, el JSON deja de coincidir.
# Modelos de la API (Api.kt), del asistente (ChatCliente) y la cola local de capturas.
-keep class cl.gastos.app.data.** { <fields>; <init>(...); }
-keep class cl.gastos.app.notificaciones.Captura { <fields>; <init>(...); }
# Respuesta de n8n para el aviso "Compra registrada" (EnvioWorker): sin esto el aviso del release saldría sin monto ni comercio
-keep class cl.gastos.app.notificaciones.Avisos$Movimiento { <fields>; <init>(...); }

# TypeToken con genéricos (AlmacenCapturas)
-keep,allowobfuscation,allowshrinking class com.google.gson.reflect.TypeToken
-keep,allowobfuscation,allowshrinking class * extends com.google.gson.reflect.TypeToken
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

# Trazas del release: nombres ofuscados, pero con números de línea para descifrarlas con
# app/build/outputs/mapping/release/mapping.txt (retrace); el nombre real del archivo no se incluye.
-keepattributes LineNumberTable, SourceFile
-renamesourcefileattribute SourceFile

# ML Kit (leer comprobantes) crea sus registradores por nombre: sin el constructor, el lector no arranca en release
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }

# Continuar con Google: Credential Manager busca su implementación por nombre
-if class androidx.credentials.CredentialManager
-keep class androidx.credentials.playservices.** { *; }
