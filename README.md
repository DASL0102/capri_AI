# Aura AI — Asistente Multitarea con Avatar Parlante para Android

Aplicación Android nativa (Kotlin + Jetpack Compose) conectada a **Gemini API** (con Function Calling multitarea y búsqueda web en tiempo real) y voz IA mediante **Fish Audio** (con respaldo automático de voz nativa Android).

## Funcionalidades incluidas
- **Avatar animado que habla**: 3 estilos (`Aura`, `Lumi`, `Nova`) con parpadeo natural, ondas de voz, estado visual en tiempo real (`Escuchando`, `Pensando`, `Ejecutando herramienta`, `Hablando`) y animación de boca (lip-sync).
- **Voz con Fish Audio + Voz nativa Android**: integración directa con `POST https://api.fish.audio/v1/tts` usando tu API Key, `reference_id` (cualquier voz pública o clonada) y modelo (`s3-pro`, `s3-pro-free`, `s2.1-pro`). Si no hay clave o saldo, cambia automáticamente a la voz nativa de Android.
- **Reconocimiento de voz (STT)** y modo opcional manos libres continuo.
- **Agente multitarea (hasta 6 acciones encadenadas por orden)**:
  - Buscar contactos (`search_contacts`)
  - Realizar llamadas (`make_phone_call`)
  - Enviar SMS (`send_sms`) y mensajes de WhatsApp (`send_whatsapp`)
  - Buscar en internet con Google Search Grounding y fuentes clicables (`search_web`)
  - Abrir enlaces (`open_url`) y abrir apps instaladas (`open_app`)
  - Crear alarmas (`set_alarm`), temporizadores (`set_timer`) y eventos de calendario (`create_calendar_event`)
  - Notas y tareas sincronizadas (`create_note`, `list_notes`, `toggle_note_done`)
  - Control de linterna (`toggle_flashlight`), volumen (`adjust_volume`) y estado del dispositivo (`get_device_status`)
- **Centro Multitarea**: rutinas encadenadas de un toque + creador de rutinas personalizadas.

## Instalar en tu teléfono Android
1. El APK compilado está en: `app/build/outputs/apk/debug/app-debug.apk`.
2. Puedes instalarlo de dos formas:
   - **Por cable USB (ADB)**:
     ```bash
     adb install -r app/build/outputs/apk/debug/app-debug.apk
     ```
   - **Directo en el teléfono**: copia `app-debug.apk` a tu teléfono y ábrelo para instalar (habilita "Instalar apps de orígenes desconocidos" si Android lo solicita).

## Configuración dentro de la app (pestaña Ajustes)
1. **Gemini API Key**: abre [Google AI Studio](https://aistudio.google.com/apikey) con tu cuenta de Google, genera una API Key (tiene capa gratuita) y pégala en Ajustes.
   - *Nota técnica*: Google no permite conectar apps personalizadas directamente a la suscripción de consumo Google AI Pro mediante OAuth; la API de Google AI Studio es el método oficial.
2. **Fish Audio (Voz IA)**: entra a [fish.audio](https://fish.audio/), crea una API Key y (opcionalmente) copia el `reference_id` de tu voz favorita. Pégalos en la sección **Voz del Avatar** y pulsa **Probar voz ahora**.
3. **Permisos**: pulsa **Conceder permisos del teléfono** para activar Micrófono, Contactos, Llamadas y SMS.
# capri_AI
