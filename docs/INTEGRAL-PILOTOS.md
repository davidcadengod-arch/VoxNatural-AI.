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

El RTF divide el tiempo de síntesis por la duración generada. En ZONOS se lanzó el CLI por fragmento y el tiempo incluye la carga en cada proceso. Las ejecuciones usaron runners separados. Los valores sirven para identificar rutas prometedoras y límites de las configuraciones probadas. Las duraciones, el RTF y el RSS corresponden a x86‑64. Los bytes de entrada corresponden a los archivos verificados y no a una instalación Android medida.

El ZONOS con decodificador completo comparte el mismo backbone PTQ que keep2. La comparación mide el cambio de decodificador. La comparación de cuantización del backbone requiere un export de referencia equivalente. Con una sola copia y el punto de partida de 1.498.650.505 B, los archivos verificados dejarían el total en 2.614.126.569 B o 4.361.704.393 B respectivamente, antes de sumar el adaptador, las voces opcionales y el espacio temporal. Se prioriza probar ambos decodificadores antes de decidir por naturalidad. MOSS también merece una ruta nativa gracias a su export ONNX. Qwen 1.7B y VoxCPM2 superan el presupuesto en la configuración sin cuantizar medida.

El piloto Qwen 0.6B produjo WAV válidos en dos de tres pasadas. El último intento dio RTF 3,519 y RSS máximo 3.826,1 MiB. La pasada restante agotó el límite de 900 segundos. Chatterbox LatAm V3 necesitó restaurar los dos buffers deterministas del frontend mel, manteniendo la carga estricta de pesos. Con una sola copia, sus archivos y la instalación medida de partida sumarían 4.707.340.631 B. Kitten Ternary necesitó el vocoder S3Gen MeanFlow y los archivos exactos de su voz española 157.

El binario PocketTTS publicado con la release 4.0.1 superó la comprobación SHA-256 y enumera el perfil `spanish_24l`. El repositorio de pesos respondió HTTP 401 al consultar `languages/spanish_24l/model.safetensors` fijado en `db04f0e65347`. No se obtuvo un WAV de 24 capas. La comparación con los cinco grafos INT8 existentes queda pendiente del acceso a los pesos. [Release](https://github.com/kyutai-labs/pocket-tts/releases/tag/v4.0.1) · [Repositorio con acceso](https://huggingface.co/kyutai/pocket-tts/tree/db04f0e65347)

La evaluación conserva 35 % de naturalidad, 25 % de expresividad, 20 % de fluidez, 10 % de pronunciación y 10 % de velocidad. Las pruebas del host establecen si la ruta produce audio y permiten medir recursos. Las puntuaciones de escucha, el acento, las omisiones y la continuidad de capítulos requieren pruebas auditivas. La decisión de integración también exige mantener el presupuesto instalado, demostrar la ruta Android ARM64 y verificar el derecho de redistribución de los pesos y referencias específicos.

## Implementación Android en el PR

El modo **Compatible** conserva la planificación previa. **Narración contextual** utiliza indicios comprobables del texto para ajustar el ritmo y los límites de intervención manteniendo un narrador. **Elenco contextual** separa las intervenciones con atribución y permite asignar voces del mismo motor Kokoro o Supertonic. La atribución dudosa conserva el narrador y los perfiles Médico y Académico conservan la cadencia compatible. La implementación ajusta pausas y velocidad con los motores instalados. Las emociones nativas dependen del motor y se evalúan por separado.

La regeneración sintetiza una propuesta y conserva WAV y MP3 previos hasta confirmación. Al aplicar, se preparan por completo las dos salidas y se verifican los fragmentos. Un registro de publicación permite restaurar los archivos anteriores después de una interrupción. Las posiciones y marcadores se recalculan si cambia la duración del fragmento.

La preparación optativa de PDF, DOCX y TXT muestra los cambios propuestos antes de usar una copia para síntesis. Protege cantidades, unidades, negaciones, tablas y texto clínico reconocido. Los márgenes PDF requieren coincidencia repetida en la misma posición y una marca editorial. La opción conserva el documento original y el texto de lectura. El EPUB conserva su estructura y el índice existente.

La revisión de avisos localizó el código exacto de ONNX Runtime a partir de la revisión incrustada en la biblioteca ARM64. Se añadieron la licencia y los avisos de esa revisión al paquete y a la verificación del APK. Permanecen abiertos la reproducción exacta de la compilación nativa y los derechos específicos de las conversiones de pesos y referencias anotados en el inventario. [Inventario legal](../THIRD_PARTY_NOTICES.md)
