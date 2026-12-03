# Estabilidad y validación del APK Integral

El APK paralelo usa el identificador `com.voxnatural.app.integral`. Incluye Kokoro, Piper, PocketTTS y Supertonic con Sherpa-ONNX 2.0.1 y UNAM-G2P. ZONOS se comprueba en un paquete de laboratorio separado con pesos fijados por SHA-256 que se instalan aparte. [Inventario de motores](INTEGRAL-MOTORES.md) · [Procedencia y avisos](../THIRD_PARTY_NOTICES.md)

| Estado de integración | Motores y evidencia |
| --- | --- |
| Disponibles en Integral | Kokoro, Piper DaveFX, Supertonic 3 INT8 y PocketTTS español Hushfox INT8. Los cuatro pasaron síntesis Android offline. DaveFX declara es-ES. El acento y la calidad narrativa siguen sujetos a escucha humana. |
| Experimental funcional | ZONOS3‑Mini con decodificador keep2. El piloto en Linux ARM64 verificó recuperaciones por oración durante 68 fragmentos. El flujo Android usa la misma sesión para recuperar pasajes y aplica la misma dirección emocional nativa a cada oración. |
| Prototipos aislados | MOSS‑TTS‑Nano generó muestras en Android. KittenTTS 2 Mini generó audios en Linux x86‑64. La estabilidad sostenida en Exynos y la licencia de los pesos y las voces requieren evaluación antes de la integración. |
| Bloqueados o fuera del objetivo | Qwen 1.7B produjo el primer PCM en Android y agotó el tiempo del ensayo antes de completar una frase. Qwen 0.6B Arm tiene resultados en Linux ARM64. Chatterbox ONNX Q4 produjo audio con RTF 5,661 en Linux ARM64. KittenTTS 2 Ternary se reconstruyó a BF16 en x86‑64 y excedió los recursos razonables para competir en ese piloto. |

Los ensayos comparativos y sus artefactos miden carga, memoria, RTF y tamaño por configuración. Linux ARM64 y el emulador Android tienen resultados separados. Los datos disponibles no representan mediciones de Exynos. [Resultados por candidato y cuantización](INTEGRAL-PILOTOS.md)

## Recuperación y métricas

ZONOS reintenta hasta tres veces por pasaje con semillas reproducibles. Si persiste un fallo recuperable, vuelve a generar por oración con la misma voz y el mismo control emocional. Rechaza WAV corrupto, síntesis sin fin explícito, desviación PCM inferior a 98 y cinco segundos consecutivos de señal casi nula. Cada oración debe ser válida antes de publicar el fragmento. Las uniones completan la pausa que falta y conservan los fonemas. Pausa y cancelación se comprueban entre llamadas de inferencia y durante la unión. El índice de conversión y las huellas previas permiten reanudar el libro.

El laboratorio en **Ajustes → Almacenamiento y rendimiento** ofrece Piper DaveFX en modo avión y textos sintéticos de duración nominal de 1, 5, 15, 30 o 60 minutos. La duración real depende de la cadencia del modelo. Cada prueba usa la misma cola exclusiva de síntesis, la misma escritura y comprobación de fragmentos, y la misma exportación que la conversión ordinaria. El JSON registra tiempo de carga, primer audio de la ejecución, síntesis, recuentos, PSS máximo observado, batería, estado térmico de Android, hitos por audio verificado y WAV/MP3 con sus huellas. El RTF total se calcula si todos los fragmentos se sintetizaron en una sola ejecución. La longitud del silencio se mide como muestras consecutivas dentro de ±64 unidades PCM.

## PocketTTS español y derechos

La revisión oficial de 24 capas anuncia 672.178.676 B de pesos. Los metadatos del repositorio son visibles y la descarga requiere aceptar las condiciones de acceso. El ensayo con la CLI 4.0.1 identificó el perfil y concluyó con HTTP 401. Para Integral se mantiene el export Hushfox INT8 con atribuciones, los cinco grafos fijados y síntesis Android verificada. El export público LiteRT comunitario de 126.033.928 B es la segunda ruta estudiada. Está pendiente comprobar el rendimiento ARM64, las referencias Lola/Alba y las diferencias de generación. [Comparación y versiones](INTEGRAL-MOTORES.md) · [Prueba de acceso](INTEGRAL-PILOTOS.md)

La API de Hugging Face identifica CC BY 4.0 y las condiciones de acceso de Kyutai para la revisión fijada. La colección de Alex publica con CC BY 4.0 la muestra sintética utilizada y acredita Kokoro Apache 2.0 y Kyutai. El APK contiene el WAV sintético, los avisos, la licencia y la descripción de su repetición cuando es corta. El peso de clonación que requiere acceso y el estado de voz de la colección quedan fuera del paquete. La reproducción independiente de los pesos originales restringidos, la calibración de Supertonic y el mapa reproducible de algunos binarios de Sherpa siguen abiertos. [Aviso PocketTTS](../POCKET-NOTICE.md) · [Metadatos de Kyutai](https://huggingface.co/api/models/kyutai/pocket-tts/revision/3e82814a68665eec246ff649b14c71331f955c06)

## Validación en la Galaxy Tab S9 FE

1. Instalar el APK paralelo, activar modo avión y abrir el laboratorio. Empezar por un minuto y revisar el WAV/MP3 y la duración real en el JSON exportado.
2. Probar 5 y 15 minutos. Pausar una prueba después del primer fragmento. Cerrar la app, abrirla y reanudar. El informe debe contar los fragmentos reutilizados y conservar los WAV verificados.
3. Completar 30 minutos reales de audio y, si es viable, 60. Registrar si se apagó la pantalla, si el dispositivo estaba cargando y si Android interrumpió el servicio. El máximo térmico del JSON es un estado del sistema, no una lectura en grados.
4. Escuchar muestras a ciegas y puntuar naturalidad 35 %, expresividad 25 %, fluidez 20 %, pronunciación 10 % y velocidad 10 %. Anotar los tiempos de omisiones, repeticiones o pronunciaciones problemáticas antes de revelar el motor. [Protocolo de escucha](INTEGRAL-MOTORES.md)
