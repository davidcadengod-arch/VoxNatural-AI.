# Pilotos de síntesis y compatibilidad

Se probaron cuatro fragmentos idénticos en runners Linux x86‑64. Los pesos y las referencias se descargaron antes de iniciar la síntesis local. Los scripts fijan las revisiones, comprueban los tamaños y huellas por archivo y registran tiempos, memoria y duración por fragmento. Se descargaron los WAV y se contrastó su SHA-256 y su duración con los JSON originales. [Corpus](../scripts/fixtures/narracion-es.txt) · [Script](../scripts/neural-pilot.py) · [Piloto inicial](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46319537836) · [Repetición](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46320217078) · [Pruebas adicionales](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46404143000)

| Configuración | Archivos verificados | WAV | RTF | RSS máximo |
| --- | ---: | ---: | ---: | ---: |
| Qwen3-TTS 0.6B CustomVoice BF16 | 2.498.386.873 B | 52,54 s | 3,643 | 3.753,5 MiB |
| Qwen3-TTS 1.7B CustomVoice BF16 | 4.520.217.432 B | 69,10 s | 5,105 | 5.747,4 MiB |
| Chatterbox Multilingual V2, español | 3.208.951.748 B | 31,62 s | 8,359 | 6.872,4 MiB |
| Chatterbox Multilingual V3, español latinoamericano | 3.208.690.126 B | 30,54 s | 5,464 | 6.877,3 MiB |
| MOSS-TTS-Nano ONNX, texto libre | 763.202.682 B | 39,58 s | 1,263 | 3.136,0 MiB |
| ZONOS3-Mini PTQ con decodificador ZAC keep2 | 1.115.476.064 B | 48,54 s | 0,664 | 1.437,0 MiB |
| ZONOS3-Mini PTQ con decodificador ZAC completo | 2.863.053.888 B | 48,74 s | 1,804 | 5.056,2 MiB |
| VoxCPM2, pesos publicados | 4.960.730.311 B | 40,38 s | 9,590 | 11.137,4 MiB |
| KittenTTS 2, checkpoint ternario en contenedor BF16 | 4.570.386.717 B | 49,02 s | 7,218 | 6.036,9 MiB |
| KittenTTS 2, checkpoint ternario empaquetado | 2.055.733.793 B | 50,30 s | 11,182 | 6.256,5 MiB |

El RTF divide el tiempo de síntesis por la duración generada. En ZONOS se lanzó el CLI por fragmento y el tiempo incluye la carga en cada proceso. Las ejecuciones usaron runners separados. Los valores sirven para identificar rutas prometedoras y límites de las configuraciones probadas. Las duraciones, el RTF y el RSS corresponden a x86‑64. Los bytes de entrada corresponden a los archivos verificados y no a una instalación Android medida.

El ZONOS con decodificador completo comparte el mismo backbone PTQ que keep2. La comparación mide el cambio de decodificador. La comparación de cuantización del backbone requiere un export de referencia equivalente. Con una sola copia y el punto de partida de 1.498.650.505 B, los archivos verificados dejarían el total en 2.614.126.569 B o 4.361.704.393 B respectivamente, antes de sumar el adaptador, las voces opcionales y el espacio temporal. Se prioriza probar ambos decodificadores antes de decidir por naturalidad. MOSS también merece una ruta nativa gracias a su export ONNX. Qwen 1.7B y VoxCPM2 superan el presupuesto en la configuración sin cuantizar medida.

El manifiesto español de Qwen 0.6B de Arm referencia 32 archivos que suman 2.956.984.051 B contando todos sus decodificadores y la referencia de voz. Con la base de prueba quedan 44.365.444 B hasta el límite, antes de contar runtimes adicionales. El port 1.7B de luweigen publica un vocoder ONNX FP32 para CPU que ocupa 1.747.020.722 B junto a los dos GGUF Q4_0 y las tablas. La ruta CPU sigue requiriendo el runtime del port y una referencia preparada. La variante HTP usa QNN para Snapdragon. [Manifiesto español](https://huggingface.co/Arm/qwen3-tts-0-6b-base-mix-precision/blob/bb0f32639c3d262a1018ec41a07a7a8bb047c81c/qwen3_tts_base_es_manifest.json) · [Port 1.7B](https://huggingface.co/luweigen/qwen3-tts-1.7b-android/tree/74775a046c228f58485bdb6f17ed8eed22552046)

El piloto Qwen 0.6B produjo WAV válidos en dos de tres pasadas. El último intento dio RTF 3,519 y RSS máximo 3.826,1 MiB. La pasada restante agotó el límite de 900 segundos. Chatterbox LatAm V3 necesitó restaurar los dos buffers deterministas del frontend mel, manteniendo la carga estricta de pesos. Con una sola copia, sus archivos y la instalación medida de partida sumarían 4.707.340.631 B.

Kitten Ternary necesitó el códec S3Gen MeanFlow, el perfil español 157 y Transformers 4.57.1, la versión declarada por el checkpoint. Con Transformers 5.24.1 ambos formatos devolvieron solo 0,16 s al primer segmento. Con 4.57.1 ambos sintetizaron los cuatro fragmentos con semilla 724. Los WAV resultaron distintos. Los formatos contienen el checkpoint ternario en presentaciones diferentes y el ensayo usó runners separados, por lo que no se atribuye la diferencia exclusivamente al empaquetado. Con el formato empaquetado y una sola copia, el cálculo de base más insumos es 3.554.384.298 B antes de añadir el runtime. [Mediciones y muestras](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46407749237)

Los controles nativos de ZONOS3 se ensayaron con el mismo texto, semilla y decodificador keep2. La dirección `emotions.happy=2` dio 44,21 s, `emotions.sad=2` dio 51,01 s y el control sin dirección adicional dio 48,74 s. Las tres huellas difieren. El archivo `steer.gguf` ocupa 204.960 B. Se verificó la generación y el cambio de señal. La emoción percibida, la estabilidad de voz y la fidelidad de las palabras quedan por evaluar. [Controles en Linux](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46408247157)

En Linux ARM64, dos runners Neoverse-N2 de cuatro VCPU generaron WAV de 46,74 s con ambos decodificadores. Keep2 registró RTF 0,777 y RSS máximo 1.435,4 MiB. ZAC completo registró RTF 2,774 y RSS máximo 5.052,0 MiB. La diferencia justifica comenzar la integración técnica con keep2. La evaluación auditiva de ambos sigue abierta. Los runners tienen SVE2 y las cifras no se extrapolan al Exynos 1380. [Keep2 ARM64](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46515096236/artifacts/15424901413) · [ZAC completo ARM64](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46515096236/artifacts/15424158084)

El binario PocketTTS publicado con la release 4.0.1 superó la comprobación SHA-256 y enumera el perfil `spanish_24l`. El repositorio de pesos respondió HTTP 401 al consultar `languages/spanish_24l/model.safetensors` fijado en `db04f0e65347`. No se obtuvo un WAV de 24 capas. La comparación con los cinco grafos INT8 existentes queda pendiente del acceso a los pesos. [Release](https://github.com/kyutai-labs/pocket-tts/releases/tag/v4.0.1) · [Repositorio con acceso](https://huggingface.co/kyutai/pocket-tts/tree/db04f0e65347)

La evaluación conserva 35 % de naturalidad, 25 % de expresividad, 20 % de fluidez, 10 % de pronunciación y 10 % de velocidad. Las pruebas del host establecen si la ruta produce audio y permiten medir recursos. Las puntuaciones de escucha, el acento, las omisiones y la continuidad de capítulos requieren pruebas auditivas. La decisión de integración también exige mantener el presupuesto instalado, demostrar la ruta Android ARM64 y verificar el derecho de redistribución de los pesos y referencias específicos.

## Muestras verificadas

Los WAV tienen nombres codificados. Para una prueba a ciegas, se pueden compartir únicamente los WAV y el texto con quien evalúe. [Corpus](../scripts/fixtures/narracion-es.txt) · [PocketTTS y Kitten Mini INT8 e INT4](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46314480571/artifacts/15331248216)

| Código | Artefacto WAV |
| --- | --- |
| A7F | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46404143000/artifacts/15370868896) |
| C6T | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46320217078/artifacts/15333717838) |
| D4G | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46320217078/artifacts/15333941603) |
| E2S | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46404143000/artifacts/15370019029) |
| H8L | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46407749237/artifacts/15372283455) |
| L9E | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46408247157/artifacts/15372658043) |
| M2N | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46407749237/artifacts/15373872143) |
| N5J | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46320217078/artifacts/15332479827) |
| R7Q | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46320217078/artifacts/15333338721) |
| S9K | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46320217078/artifacts/15333024601) |
| U5L | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46408247157/artifacts/15373448435) |
| V3B | [Descarga](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46320217078/artifacts/15334305182) |

## Implementación Android en el PR

El modo **Optimizado** conserva la planificación compatible. **Alta calidad** es la preferencia inicial y utiliza indicios comprobables del texto para ajustar el ritmo y los límites de intervención manteniendo un narrador. **Máxima calidad** separa las intervenciones con atribución y permite asignar voces del mismo motor Kokoro o Supertonic. Las conversiones guardadas conservan el modo con el que empezaron. La atribución dudosa conserva el narrador y los perfiles Médico y Académico conservan la cadencia compatible. Las diferencias comprobadas están en la segmentación, el reparto y el ritmo. La evaluación perceptiva y los controles neuronales nativos se comprueban por separado.

La regeneración sintetiza una propuesta y conserva WAV y MP3 previos hasta confirmación. Al aplicar, se preparan por completo las dos salidas y se verifican los fragmentos. Un registro de publicación permite restaurar los archivos anteriores después de una interrupción. Las posiciones y marcadores se recalculan si cambia la duración del fragmento.

La preparación optativa de PDF, DOCX y TXT muestra los cambios propuestos antes de usar una copia para síntesis. Protege cantidades, unidades, negaciones, tablas y texto clínico reconocido. Los márgenes PDF requieren coincidencia repetida en la misma posición y una marca editorial. La opción conserva el documento original y el texto de lectura. El EPUB conserva su estructura y el índice existente.

La revisión de avisos localizó el código exacto de ONNX Runtime a partir de la revisión incrustada en la biblioteca ARM64. Se añadieron la licencia y los avisos de esa revisión al paquete y a la verificación del APK. Permanecen abiertos la reproducción exacta de la compilación nativa y los derechos específicos de las conversiones de pesos y referencias anotados en el inventario. [Inventario legal](../THIRD_PARTY_NOTICES.md)

## Evidencia Android

El commit `1ef4527` pasó 16 pruebas instrumentadas de síntesis y almacenamiento en modo avión con Android 15. La suite incluyó cuatro motores, reproducción de PCM y MP3, PDF, DOCX, TXT, EPUB, cola serial, regeneración con confirmación y restauración de archivos tras un fallo. También pasó la suite de navegación, que capturó 55 pantallas con diálogos secundarios, tema oscuro y tamaños compacto, vertical y horizontal. El cálculo de la instalación de prueba fue 1.498.700.355 B. [Síntesis y almacenamiento](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46404155142/artifacts/15373220950) · [Navegación y capturas](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46404155142/artifacts/15372035400)

El APK paralelo anterior `VoxNatural-Pruebas.apk` del commit `0e710d90a64e9f21d1acc4ba1a7d34fc70694692` pesa 771.371.334 B y tiene SHA-256 `ad175a5568cc9feb6434b75a1de8c2cc5a1f22549c68f9c6f57074faaf712970`. Se verificó el hash y se instaló mediante `adb` en emulador. El ZIP que contiene el APK pesa 620.409.028 B. [Artefacto histórico](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46314480637/artifacts/15331566975)

ZONOS3 produjo un ejecutable ELF AArch64 con Android NDK r27c y API 35. La compilación conserva las dependencias dinámicas, el SHA-256 del binario y los submódulos. API 26 falló en `posix_spawn`. En un emulador Android 15 x86‑64 con traducción ARM64 y modo avión, una sesión con dos hilos cargó el backbone y ZAC keep2 en 6,32 s. Generó dos WAV de 2,67 s y 6,80 s. Los tiempos de generación más decodificación fueron 72,80 s y 140,99 s. El proceso alcanzó 1.530.040 KiB de RSS y recibió los primeros códigos a los 9,17 s y 4,79 s de cada solicitud. El emulador no representa el rendimiento de Exynos. [Compilación, WAV y métricas](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46411788450/artifacts/15375961838)

MOSS sintetizó texto libre en modo avión desde una aplicación de prueba ARM64 instalada en un emulador Android 15 x86‑64 con traducción de instrucciones. La tokenización SentencePiece JNI coincidió con la referencia Python. Se verificaron dos WAV, de 2,80 s y 8,16 s, generados en 42,34 s y 99,44 s. La inicialización tardó 10,92 s, con 2.277.692 KiB de RSS máximo del proceso. El APK principal conserva los cuatro motores existentes. El rendimiento sostenido y la calidad de narración en Exynos requieren mediciones independientes. [WAV, hashes y resultados del piloto](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46408357496/artifacts/15372479152)

La comprobación de las muestras MOSS detectó hasta 2,93 s seguidos con amplitud inferior a −50 dBFS en el WAV x86‑64 y 1,98 s en la frase clínica de Android, medidos en ventanas de 10 ms. Hubo respectivamente 155 y 30 muestras PCM a menos de 68 unidades de la escala positiva o negativa de 16 bits. Son puntos concretos para revisar durante la escucha.

En la ejecución `46411404794`, el commit `0068d57` superó compilación, navegación y síntesis. La instalación medida fue de 1.499.092.728 B. La galería contiene 65 capturas, incluido el selector de ritmo y el diálogo original/propuesta. El artefacto de síntesis contiene los dos WAV de Piper con SHA-256 distintos y las pruebas de conservación del WAV y MP3 hasta confirmar. [Galería](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46411404794/artifacts/15374827387) · [Regeneración y pruebas](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46411404794/artifacts/15375512952)

La variante interna `voxZonosLab` usa un identificador de aplicación propio, `com.voxnatural.app.zonoslab`. Los archivos de ZONOS se aprovisionan por separado en el almacenamiento privado para mantener una sola copia. La variante verifica hashes y presupuesto antes de cargar el motor y ofrece ZONOS únicamente si están presentes los archivos esperados. Usa una voz sin referencia adicional y la cadencia nativa del modelo. Si el texto atribuye tristeza de forma explícita, la capa contextual transmite `emotions.sad=2` a la API neuronal y conserva el texto íntegro. El workflow conserva los cuatro motores mediante el mismo conjunto de insumos verificados del APK Integral, ejecuta las pruebas de síntesis de los cuatro y prueba la conversión y exportación con ZONOS usando el servicio de VoxNatural. El piloto queda separado del APK Integral y de la selección definitiva de voces. [Workflow](../.github/workflows/neural-arm64.yml)

La primera prueba interna de `e45efea` convirtió un documento TXT con ZONOS en modo avión usando el servicio de VoxNatural. El WAV de 2,67 s a 44,1 kHz y el MP3 fueron reproducibles en Android y se comprobaron sus SHA-256. El WAV coincide byte por byte con la prueba aislada. La instalación de ese ensayo, que solo aprovisionaba ZONOS, ocupó 1.193.658.716 B. Esa cifra excluye los cuatro motores que la prueba conjunta incorpora en el siguiente ensayo. [Exportaciones y pruebas](https://github.com/davidcadengod-arch/VoxNatural-AI./actions/runs/46515940275/artifacts/15425329673)
