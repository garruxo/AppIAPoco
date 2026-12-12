# AppIAPoco — GÉNESIS AI Developer 1.0 alfa

Aplicación Android ARM64, independiente de FabricaIAStudio. Motor llama.cpp dentro del APK y agente Aider en Kali, conectado exclusivamente mediante ADB USB.

## Instalar
1. GitHub Actions → APK Android ARM64 → ejecución correcta → Artifacts → AppIAPoco-APK. Extrae e instala AppIAPoco-arm64.apk (debug firmado para pruebas).
2. Abre la app, descarga Qwen3.5 9B Q4_K_M (~5,7 GB) o importa otro GGUF. Empieza con contexto 4096 e hilos 4. Inicia el motor y comprueba que está listo.
3. Activa depuración USB solo para tu PC de confianza y conecta un cable de datos. En Kali: `bash kali/instalar.sh`. Después `~/.local/bin/genesis-developer /ruta/al/proyecto`. Introduce la clave que muestra la app.
4. Aider abre una copia Git en una rama nueva; selecciona archivos con /add, pide cambios y revisa el diff. Usa /run solo para pruebas que reconozcas y autorices. El original permanece sin editar; no se publica automáticamente. El worktree no es un aislamiento de seguridad, evita proyectos con secretos y comandos no confiables.
Chat: pantalla de conversación con historial, respuestas en streaming, bloques de código copiables y botón + para adjuntar cualquier archivo (también desde «Compartir» de otras apps). Texto y código se leen directamente (hasta 16 KB). Imágenes, vídeo (4 fotogramas, sin audio) y PDF (3 primeras páginas) requieren el módulo de visión mmproj, descargable en Ajustes; se recomienda contexto 8192. Otros binarios solo se describen por nombre, tipo y tamaño. Todo se procesa en el móvil.

Skills: instrucciones reutilizables guardadas en el móvil (botón Skills). Se pueden crear a mano, importar un .md o pedir a la IA que cree una desde el chat (se revisa antes de guardar). Las marcadas se usan siempre; el resto se activa sola si el mensaje contiene sus palabras clave.

Actualizar sin desinstalar: añade en GitHub → Settings → Secrets and variables → Actions los secretos KEYSTORE_B64 y KEYSTORE_PASS. Con ellos cada APK lleva la misma firma y un número de versión mayor.

5. Detén el motor y desactiva depuración USB al acabar.

La descarga inicial y la instalación requieren Internet; la inferencia posterior y el enlace USB son locales. No se incluyen pesos en el APK. El servidor escucha en localhost y requiere clave. El modelo puede necesitar menos contexto o una variante más pequeña si Android lo termina por memoria. CPU exclusivamente; no se garantiza aceleración Adreno ni funcionamiento en todos los dispositivos. La consola móvil genera código; la edición del proyecto se realiza desde Kali con Aider.

## Compilación
JDK 17, Gradle 8.10.2, SDK 35 y NDK 27.2.12479018. Ejecutar `ANDROID_NDK_HOME=/ruta/ndk bash scripts/build-native.sh`, luego `gradle :app:assembleDebug`. El script registra el commit de llama.cpp compilado. Opcionalmente fijar LLAMA_REF a un tag o commit. Licencia MIT del motor incluida en assets. El APK debug puede tener firmas diferentes entre builds.

Pendiente de verificar en el dispositivo: carga del modelo, latencia, memoria, temperatura, enlace USB, edición y pruebas reales. No es una versión final.

Referencias: https://github.com/ggml-org/llama.cpp · https://aider.chat · https://huggingface.co/unsloth/Qwen3.5-9B-GGUF
