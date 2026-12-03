# Beta 4 · mediciones internas y aceptación

## PocketTTS

Usar el export español fijado en `scripts/fetch-pocket-es.sh`, Sherpa-ONNX 2.0.1 y NumPy. Ejecutar `python scripts/benchmark-pocket.py DIRECTORIO --threads 4 --steps 10` y repetir con otros hilos, pasos y tamaños de caché. Cada proceso registra la preparación, la duración y el RTF por inferencia y el máximo RSS. El seed fijo pertenece a la prueba.

| Hilos | Pasos | Caché | RTF mediano | Síntesis acumulada | RSS máximo |
|---:|---:|---:|---:|---:|---:|
| 4 | 10 | 50 | 1,741 | 63,12 s | 591 MiB |
| 2 | 10 | 50 | 0,988 | 35,71 s | 589 MiB |
| 1 | 10 | 50 | 0,647 | 23,65 s | 591 MiB |
| 2 | 6 | 50 | 0,876 | 31,78 s | 586 MiB |
| 2 | 14 | 50 | 0,818 | 30,83 s | 586 MiB |
| 4 | 10 | 0 | 2,075 | 75,46 s | 607 MiB |

Host Linux x86-64, tres CPU visibles, dos textos y dos rondas por fila. Con 10 pasos los audios duraron 8,8845 y 9,1210 segundos en las tres configuraciones de hilos. La comparación de pasos se ejecutó en orden fijo bajo carga variable y cambió la duración, por lo que no justifica una configuración de mayor fidelidad ni un cambio del número de pasos. El perfil original de cuatro hilos y diez pasos es el respaldo predeterminado. Los perfiles de uno y dos hilos mantienen diez pasos.

En una ronda de control en el mismo host y con semilla fija, coincidió el SHA-256 del PCM de 16 bits en los dos fragmentos para 1, 2 y 4 hilos. El script registra los hashes para repetir la comparación. Esta coincidencia corresponde a ese corpus y runtime.

El runtime abre las cinco sesiones una vez por motor, reutiliza la caché de representación de la referencia y mantiene estado autorregresivo durante cada frase. Cada marco repite el flujo según los pasos. Se evita abrir las sesiones si todos los fragmentos ya son válidos, se lee la referencia integrada directamente, se reutiliza el búfer de unión y se procesa un WAV por vez. El fragmento temporal se verifica antes de publicarlo. La identificación de capítulos admite encabezados explícitos. La diferenciación de personajes sigue reservada a experimentos de escucha.

Los grafos español INT8 fijados siguen siendo la base. No se acreditó un export FP16 equivalente para esta voz ni una mejora de GPU, Vulkan o NPU con el AAR usado. ONNX Runtime exporta el punto de entrada Android de NNAPI. Las bibliotecas ARM64 de Sherpa 2.0.1 inspeccionadas contienen el mensaje de retorno a CPU por API de compilación inferior a 27 y no enlazan a ese punto de entrada. Validar NNAPI requiere otra compilación de Sherpa y medir la asignación y el rendimiento de los grafos en la tableta. La presencia de cadenas XNNPACK o QNN tampoco prueba su ejecución.

## Traducción en la edición Editorial anterior

La variante Integral retira este runtime y conserva los resultados existentes. Las medidas siguientes son históricas.

La edición opcional usa el GGUF oficial Qwen2.5-1.5B-Instruct Q4_K_M de 1.117.320.736 bytes, con licencia Apache-2.0, y llama.cpp MIT compilado para ARM64 CPU. El archivo se importa desde almacenamiento local y se verifica por SHA-256. Ningún servicio recibe texto del usuario. La traducción se serializa con la síntesis y el motor se mantiene durante los segmentos de un documento. La app conserva el original, el resultado se identifica como borrador y la comparación permite revisar cada par de segmentos.

| Candidato | Evaluación de integración |
| --- | --- |
| Qwen2.5-1.5B Q4_K_M | Un archivo oficial para los cuatro idiomas, 1,12 GB en disco, inferencia funcional en host. La prueba corta detectó errores semánticos con referencias horarias; necesita revisión humana y validación sostenida en la tableta. |
| MarianMT / OPUS-MT | Hay modelos directos EN→ES, JA→ES y KO→ES con ficha Apache-2.0. Para chino se localizó ZH→EN con CC BY 4.0; un puente por inglés añade inferencia y una traducción intermedia. Queda pendiente evaluar exportes Android equivalentes, glosarios y contexto. |
| MADLAD-400 | El candidato multilingüe de 3B merece comparación literaria. No se incorporó un export cuantizado cuya compatibilidad, memoria y calidad hayan sido verificadas en esta app. |
| ML Kit Translation | Dispone de modelos bajo demanda y trabaja localmente tras descargarlos. Su documentación limita la recomendación a traducciones simples y advierte del puente por inglés entre idiomas distintos del inglés. Queda fuera de la compilación experimental. |

## Aceptación física

1. Instala «VoxNatural AI Editorial», identificada por `com.voxnatural.app.beta4editorial`. Puede coexistir con la Beta 4 previa y con las variantes de Beta 3, incluso cuando tienen certificados distintos. Cada instalación tiene su propia biblioteca. Importa el mismo PDF y repite con 1, 2 y 4 hilos. Registra duración WAV, tiempo de conversión total, PSS y estado térmico con `adb shell dumpsys meminfo com.voxnatural.app.beta4editorial` y `adb shell dumpsys thermalservice`. Repite tras un libro largo con temperatura ambiente y estado de carga comparables. Escucha el mismo corpus con los perfiles y conserva el tempo y el timbre antes de establecer un nuevo valor predeterminado.
2. En modo avión inicia una conversión. Escucha desde el búfer, interrumpe la conversión y retómala. Comprueba la continuidad, persistencia de la posición y que la salida final abra en un reproductor externo.
3. Importa el modelo verificado desde Ajustes y vuelve a modo avión. Traduce capítulos con nombres, cifras, unidades y horarios de cada idioma. Interrumpe a mitad, reanuda, revisa pares de segmentos y exporta el borrador. Mide PSS y temperatura en documentos largos. Verifica al mismo tiempo la lectura y la reproducción minimizada con la barra de tareas visible.

Para medir el APK real con el corpus interno, instala el APK de instalación paralela y su APK de instrumentación de la misma ejecución. Ejecuta `adb shell am instrument -w -e pocketPerf true -e class com.voxnatural.app.PocketPerformanceTest com.voxnatural.app.beta4editorial.test/androidx.test.runner.AndroidJUnitRunner` y lee `adb logcat -s VoxPocketPerf:I`. PSS se toma después de cada WAV y el estado térmico se consulta desde Android. La prueba no aparece en la interfaz.

La prueba breve real del traductor en el host dio los siguientes tiempos por proceso, incluidas inicialización y síntesis del texto. El máximo RSS observado fue 1.782 MiB. Los tiempos se tomaron bajo carga compartida.

| Idioma | Tiempo | Hallazgo en un pasaje con mediodía y 25 mg |
| --- | ---: | --- |
| EN | 14,40 s | Conservó 25 mg e hipertensión. Cambió mediodía por medianoche. |
| JA | 55,79 s | Conservó 25 mg e hipertensión. Cambió «antes del mediodía» por las 12 de la mañana. |
| ZH | 45,46 s | Conservó 25 mg e hipertensión. Generalizó el horario a «antes de la tarde». |
| KO | 25,20 s | Conservó 25 mg e hipertensión. Cambió el horario a la tarde y omitió el medicamento. |

El runtime ARM64 ocupa 7.027.984 bytes tras eliminar símbolos de depuración (59.787.688 bytes antes, medición local). El GGUF sigue separado.

En una prueba adicional en el host, una sola sesión procesó doce segmentos de una narración en inglés en 48,79 s con un máximo de 1.782 MiB de RSS. Conservó cuatro encabezados de capítulo, los nombres Elena y Rafael y fechas como el 12 de octubre. Alteró la hora en varios pasajes y tradujo de formas distintas algunos objetos recurrentes. Esta prueba breve mide la reutilización de la sesión y detecta problemas de fidelidad. Queda pendiente la aceptación con libros largos en Android.

## Biblioteca Contemporánea Premium

La edición usa vistas Android nativas y conserva la MediaSession, la conversión progresiva y los perfiles de voz. Source Serif 4 y Manrope se incluyen con sus licencias OFL 1.1. El ambiente Contemporánea es el valor inicial. Una preferencia de ambiente guardada tiene prioridad.

Las portadas locales se muestrean antes de decodificarse en segundo plano. Las vistas liberan su referencia al bitmap cuando salen de la zona visible y el caché por actividad conserva hasta 5 MiB. El color dominante se estima con una cuadrícula local de la imagen. Las portadas generadas, el estado vacío y la iconografía se dibujan con vectores.

La suite `EditorialUiTest` genera portadas y documentos ficticios dentro del APK de instrumentación. Captura la interfaz real en el emulador, limpia sus libros y mide los bytes de una miniatura frente a la decodificación completa. El modo compacto usa una ventana emulada más estrecha. La aceptación física de pantalla dividida y de la barra de tareas Samsung se registra por separado.

La nueva ronda de PocketTTS usó Sherpa-ONNX 2.0.1, diez pasos, dos textos con semilla fija y una repetición por perfil. En el host Linux x86-64, los RTF medianos para cuatro, dos y un hilo fueron 1,941, 0,939 y 0,750, con RSS máximos de 589,4, 587,0 y 587,6 MiB respectivamente. Los dos hashes PCM16 coincidieron entre los tres perfiles. Estas mediciones corresponden al motor en el host. La combinación del rediseño y la síntesis en una Tab S9 FE requiere una medición separada.

En una exploración del GGUF existente, una instrucción más explícita conservó mejor mediodía y medianoche en pasajes cortos de inglés, chino y coreano. El japonés siguió alterando las horas y perdió sujetos. La instrucción experimental queda fuera de la app. En la revisión de borradores se indican ahora discrepancias en cifras escritas y se muestra el progreso por capítulos cuando hay encabezados reconocibles.

La inspección de las primeras capturas llevó a ampliar los títulos de la cuadrícula, separar el panel lateral de escucha y colecciones en tabletas horizontales y distribuir los ajustes en dos columnas cuando el ancho lo permite. En un ensayo adicional, el mismo párrafo produjo 7,97 s de audio unido y 8,15 s repartido en tres fragmentos, con tiempos de síntesis similares en dos repeticiones. El ensayo no justificó cambiar la segmentación predeterminada.
