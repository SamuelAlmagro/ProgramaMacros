package com.macrorecorder.storage;

import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.macrorecorder.model.Macro;
import com.macrorecorder.model.MacroEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Repositorio para guardar, listar y cargar macros en archivos JSON individuales
 * dentro de {@code %APPDATA%\MacroRecorder\macros}.
 */
public class MacroRepository {

    public static final int CURRENT_VERSION = 1;

    private static final String JSON_EXTENSION = ".json";
    private static final Set<String> RESERVED_WINDOWS_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private final Path directory;
    private final ObjectMapper objectMapper;

    /**
     * DTO interno para incluir {@code version} en el JSON sin modificar {@link Macro} ni {@link MacroEvent}.
     */
    private record StoredMacro(int version, String name, List<MacroEvent> events) {
    }

    /**
     * Error controlado de lectura, escritura o validación de macros en disco.
     */
    public static class MacroStorageException extends RuntimeException {
        public MacroStorageException(String message) {
            super(message);
        }

        public MacroStorageException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /**
     * Crea un repositorio usando la carpeta por defecto {@code %APPDATA%\MacroRecorder\macros}.
     */
    public MacroRepository() {
        this(resolveDefaultDirectory());
    }

    /**
     * Crea un repositorio apuntando a la carpeta indicada.
     */
    public MacroRepository(Path directory) {
        this.directory = Objects.requireNonNull(directory, "directory must not be null")
                .toAbsolutePath()
                .normalize();
        this.objectMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    }

    /**
     * Devuelve la carpeta donde se almacenan los archivos JSON de macros.
     */
    public Path getDirectory() {
        return directory;
    }

    /**
     * Indica si ya existe un archivo JSON para el nombre de macro indicado.
     */
    public boolean exists(String name) {
        Path target = resolveMacroPath(name);
        return Files.exists(target);
    }

    /**
     * Guarda una macro en formato JSON legible. Si {@code overwrite} es {@code false}
     * y el archivo ya existe, lanza {@link MacroStorageException} sin sobrescribirlo.
     */
    public Path save(Macro macro, String name, boolean overwrite) {
        Objects.requireNonNull(macro, "macro must not be null");
        String displayName = normalizeDisplayName(name);
        Path target = resolveMacroPath(displayName);
        ensureDirectoryExists();

        if (!overwrite && Files.exists(target)) {
            throw new MacroStorageException("Ya existe una macro guardada con ese nombre: " + target.getFileName());
        }

        // MacroEvent.code se serializa tal cual (scancode físico, botón o rotación), sin interpretarlo.
        StoredMacro payload = new StoredMacro(CURRENT_VERSION, displayName, macro.getEvents());
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new MacroStorageException("No se pudo serializar la macro a JSON: " + e.getOriginalMessage(), e);
        }

        writeAtomically(target, json);
        return target;
    }

    /**
     * Lista los nombres de las macros {@code .json} existentes en la carpeta (sin extensión), ordenados.
     */
    public List<String> list() {
        ensureDirectoryExists();

        try (Stream<Path> stream = Files.list(directory)) {
            return stream
                    .filter(Files::isRegularFile)
                    .map(path -> path.getFileName().toString())
                    .filter(fileName -> fileName.toLowerCase(Locale.ROOT).endsWith(JSON_EXTENSION))
                    .map(fileName -> fileName.substring(0, fileName.length() - JSON_EXTENSION.length()))
                    .sorted(Comparator.comparing(s -> s.toLowerCase(Locale.ROOT)))
                    .toList();
        } catch (IOException e) {
            throw new MacroStorageException("No se pudo leer la carpeta de macros: " + directory, e);
        }
    }

    /**
     * Carga y valida una macro desde su archivo JSON. Lanza {@link MacroStorageException}
     * con un mensaje legible si no existe o está corrupto.
     */
    public Macro load(String name) {
        Path target = resolveMacroPath(name);
        ensureDirectoryExists();

        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            throw new MacroStorageException("No existe el archivo de macro: " + target.getFileName());
        }

        String rawJson;
        try {
            rawJson = Files.readString(target, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new MacroStorageException("No se pudo leer el archivo " + target.getFileName() + ": " + e.getMessage(), e);
        }

        if (rawJson.isBlank()) {
            throw new MacroStorageException("El archivo " + target.getFileName() + " está vacío o corrupto.");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson);
        } catch (JacksonException e) {
            throw new MacroStorageException(
                    "El archivo " + target.getFileName() + " no es un JSON válido: " + e.getOriginalMessage(),
                    e
            );
        }

        if (root == null || !root.isObject()) {
            throw new MacroStorageException("El archivo " + target.getFileName() + " no tiene un objeto JSON válido.");
        }

        JsonNode versionNode = root.get("version");
        if (versionNode == null || !versionNode.canConvertToInt() || !versionNode.isIntegralNumber()) {
            throw new MacroStorageException(
                    "El archivo " + target.getFileName() + " no contiene un campo 'version' numérico válido."
            );
        }

        int version = versionNode.intValue();
        if (version != CURRENT_VERSION) {
            throw new MacroStorageException(
                    "Versión no soportada (" + version + ") en " + target.getFileName()
                            + ". Se esperaba la versión " + CURRENT_VERSION + "."
            );
        }

        JsonNode eventsNode = root.get("events");
        if (eventsNode == null || !eventsNode.isArray()) {
            throw new MacroStorageException(
                    "El archivo " + target.getFileName() + " no contiene una lista 'events' válida."
            );
        }

        List<MacroEvent> events = new ArrayList<>(eventsNode.size());
        for (int i = 0; i < eventsNode.size(); i++) {
            try {
                MacroEvent event = objectMapper.treeToValue(eventsNode.get(i), MacroEvent.class);
                if (event == null) {
                    throw new MacroStorageException(
                            "Evento nulo en la posición " + i + " de " + target.getFileName() + "."
                    );
                }
                events.add(event);
            } catch (JacksonException | IllegalArgumentException e) {
                throw new MacroStorageException(
                        "Evento inválido en la posición " + i + " de " + target.getFileName() + ": " + e.getMessage(),
                        e
                );
            }
        }

        String defaultName = stripJsonExtension(target.getFileName().toString());
        JsonNode nameNode = root.get("name");
        String macroName = (nameNode != null && nameNode.isTextual() && !nameNode.asText().isBlank())
                ? nameNode.asText().trim()
                : defaultName;

        return new Macro(macroName, events);
    }

    /**
     * Elimina el archivo JSON correspondiente al nombre de macro indicado.
     */
    public void delete(String name) {
        Path target = resolveMacroPath(name);
        ensureDirectoryExists();

        if (!Files.exists(target) || !Files.isRegularFile(target)) {
            throw new MacroStorageException("No existe el archivo de macro: " + target.getFileName());
        }

        try {
            Files.delete(target);
        } catch (IOException e) {
            throw new MacroStorageException(
                    "No se pudo borrar el archivo " + target.getFileName() + ": " + e.getMessage(),
                    e
            );
        }
    }

    /**
     * Convierte el nombre de macro en una ruta segura dentro de {@link #directory}.
     */
    public Path resolveMacroPath(String name) {
        String safeBaseName = sanitizeFileName(name);
        Path resolved = directory.resolve(safeBaseName + JSON_EXTENSION).normalize();
        if (!resolved.startsWith(directory)) {
            throw new MacroStorageException("Nombre de archivo no permitido: " + name);
        }
        return resolved;
    }

    private void ensureDirectoryExists() {
        try {
            Files.createDirectories(directory);
        } catch (IOException e) {
            throw new MacroStorageException("No se pudo crear la carpeta de macros: " + directory, e);
        }
    }

    private void writeAtomically(Path target, String content) {
        Path tempFile = null;
        try {
            tempFile = Files.createTempFile(directory, "macro-", ".tmp");
            Files.writeString(tempFile, content, StandardCharsets.UTF_8);
            try {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Se ignora el error al limpiar el archivo temporal.
                }
            }
            throw new MacroStorageException("No se pudo escribir el archivo " + target.getFileName() + ": " + e.getMessage(), e);
        }
    }

    private static Path resolveDefaultDirectory() {
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isBlank()) {
            return Path.of(appData, "MacroRecorder", "macros");
        }
        String userHome = System.getProperty("user.home", ".");
        return Path.of(userHome, "AppData", "Roaming", "MacroRecorder", "macros");
    }

    private static String normalizeDisplayName(String name) {
        if (name == null) {
            throw new MacroStorageException("El nombre de la macro no puede estar vacío.");
        }
        String trimmed = stripJsonExtension(name.trim()).trim();
        if (trimmed.isEmpty()) {
            throw new MacroStorageException("El nombre de la macro no puede estar vacío.");
        }
        return trimmed;
    }

    private static String sanitizeFileName(String name) {
        String raw = normalizeDisplayName(name);
        StringBuilder sanitized = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (isInvalidWindowsFileNameChar(ch)) {
                sanitized.append('_');
            } else {
                sanitized.append(ch);
            }
        }

        // Windows no permite nombres terminados en espacio ni en punto.
        String result = sanitized.toString().trim();
        while (result.endsWith(".") || result.endsWith(" ")) {
            result = result.substring(0, result.length() - 1);
        }

        if (result.isEmpty()) {
            throw new MacroStorageException("El nombre de la macro no contiene caracteres válidos para Windows.");
        }

        String baseBeforeDot = result;
        int dotIndex = result.indexOf('.');
        if (dotIndex >= 0) {
            baseBeforeDot = result.substring(0, dotIndex);
        }
        if (RESERVED_WINDOWS_NAMES.contains(baseBeforeDot.toUpperCase(Locale.ROOT))) {
            result = "_" + result;
        }

        return result;
    }

    private static boolean isInvalidWindowsFileNameChar(char ch) {
        return ch < 0x20 || "<>:\"/\\|?*".indexOf(ch) >= 0;
    }

    private static String stripJsonExtension(String value) {
        if (value.toLowerCase(Locale.ROOT).endsWith(JSON_EXTENSION)) {
            return value.substring(0, value.length() - JSON_EXTENSION.length());
        }
        return value;
    }
}
