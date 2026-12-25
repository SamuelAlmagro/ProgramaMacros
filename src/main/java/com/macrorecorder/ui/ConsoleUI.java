package com.macrorecorder.ui;

import com.macrorecorder.core.MacroController;
import com.macrorecorder.model.Macro;
import com.macrorecorder.storage.MacroRepository;
import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Interfaz de consola para mostrar el estado, los atajos globales y los comandos de almacenamiento.
 */
public class ConsoleUI implements MacroController.Listener {

    /**
     * Muestra el mensaje inicial con los atajos globales y comandos de consola.
     */
    public void printBanner() {
        System.out.println("=== Grabador de macros (consola) ===");
        printHelp();
        System.out.println("[ESTADO: IDLE] Listo.");
    }

    /**
     * Muestra la ayuda de teclas globales y comandos disponibles.
     */
    public void printHelp() {
        System.out.println("Teclas globales:");
        System.out.println("  F9  - Grabar / detener grabación");
        System.out.println("  F10 - Reproducir la última macro una vez");
        System.out.println("  F12 - Detener reproducción o grabación (en IDLE, cierra el programa)");
        System.out.println("Comandos de consola:");
        System.out.println("  save <nombre> - Guarda la última macro en JSON (admite espacios)");
        System.out.println("  list          - Lista las macros guardadas");
        System.out.println("  load <nombre> - Carga una macro guardada en memoria (lista para F10)");
        System.out.println("  help          - Muestra esta ayuda");
    }

    /**
     * Inicia la lectura de comandos por consola en un hilo daemon para no bloquear
     * el bucle principal ni el cierre con F12.
     */
    public void startCommandReader(MacroController controller) {
        Thread readerThread = new Thread(() -> runCommandLoop(controller), "console-commands");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    /**
     * Muestra el mensaje final cuando se libera el hook global y termina el programa.
     */
    public void printShutdownComplete() {
        System.out.println("Programa cerrado y hook liberado.");
    }

    @Override
    public void onRecordingStarted() {
        System.out.println("[ESTADO: RECORDING] Grabando eventos... Pulsa F9 para detener.");
    }

    @Override
    public void onRecordingStopped(Macro macro) {
        int count = macro != null ? macro.getEvents().size() : 0;
        System.out.println("[ESTADO: IDLE] Grabación detenida. Eventos guardados en memoria: " + count + ".");
    }

    @Override
    public void onPlaybackStarted(Macro macro) {
        int count = macro != null ? macro.getEvents().size() : 0;
        System.out.println("[ESTADO: PLAYING] Reproduciendo " + count + " eventos... Pulsa F12 para detener.");
    }

    @Override
    public void onPlaybackFinished(Macro macro, boolean stopped) {
        if (stopped) {
            System.out.println("[ESTADO: IDLE] Reproducción detenida.");
        } else {
            System.out.println("[ESTADO: IDLE] Reproducción completada.");
        }
    }

    @Override
    public void onPlaybackRejectedEmpty() {
        System.out.println("[ESTADO: IDLE] No hay ninguna macro grabada para reproducir.");
    }

    @Override
    public void onExitRequested() {
        System.out.println("[ESTADO: IDLE] Saliendo...");
    }

    private void runCommandLoop(MacroController controller) {
        Console console = System.console();
        Charset charset = console != null ? console.charset() : StandardCharsets.UTF_8;
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, charset));

        try {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                handleCommand(controller, reader, trimmed);
            }
        } catch (IOException e) {
            System.out.println("[ERROR] Se interrumpió la lectura de comandos de consola: " + e.getMessage());
        }
    }

    private void handleCommand(MacroController controller, BufferedReader reader, String input) throws IOException {
        String lower = input.toLowerCase(Locale.ROOT);

        if (lower.equals("help")) {
            printHelp();
            return;
        }

        if (lower.equals("list")) {
            handleList(controller);
            return;
        }

        if (lower.equals("save")) {
            System.out.println("Uso: save <nombre>");
            return;
        }

        if (lower.startsWith("save ")) {
            String name = input.substring(5).trim();
            handleSave(controller, reader, name);
            return;
        }

        if (lower.equals("load")) {
            System.out.println("Uso: load <nombre>");
            return;
        }

        if (lower.startsWith("load ")) {
            String name = input.substring(5).trim();
            handleLoad(controller, name);
            return;
        }

        System.out.println("Comando no reconocido: '" + input + "'. Escribe 'help' para ver los comandos.");
    }

    private void handleSave(MacroController controller, BufferedReader reader, String name) throws IOException {
        if (name.isEmpty()) {
            System.out.println("Uso: save <nombre>");
            return;
        }

        if (controller.getState() != MacroController.State.IDLE) {
            System.out.println("[AVISO] Solo puedes guardar macros en estado IDLE.");
            return;
        }

        if (!controller.hasMacroToSave()) {
            System.out.println("[AVISO] No hay ninguna macro en memoria para guardar. Graba una con F9 o carga una con 'load'.");
            return;
        }

        try {
            boolean overwrite = false;
            if (controller.macroFileExists(name)) {
                System.out.print("Ya existe una macro llamada '" + name + "'. ¿Sobrescribir? [s/n]: ");
                System.out.flush();
                String answer = reader.readLine();
                if (!isConfirmationYes(answer)) {
                    System.out.println("Guardado cancelado.");
                    return;
                }
                overwrite = true;
            }

            Path savedPath = controller.saveLastMacro(name, overwrite);
            System.out.println("Macro guardada en: " + savedPath);
        } catch (MacroRepository.MacroStorageException | IllegalStateException e) {
            System.out.println("[ERROR] " + e.getMessage());
        }
    }

    private void handleList(MacroController controller) {
        try {
            Path directory = controller.getStorageDirectory();
            List<String> macros = controller.listSavedMacros();
            if (macros.isEmpty()) {
                System.out.println("La carpeta de macros está vacía (" + directory + ").");
                return;
            }

            System.out.println("Macros guardadas (" + directory + "):");
            for (int i = 0; i < macros.size(); i++) {
                System.out.println("  " + (i + 1) + ". " + macros.get(i));
            }
        } catch (MacroRepository.MacroStorageException | IllegalStateException e) {
            System.out.println("[ERROR] " + e.getMessage());
        }
    }

    private void handleLoad(MacroController controller, String name) {
        if (name.isEmpty()) {
            System.out.println("Uso: load <nombre>");
            return;
        }

        try {
            Macro loaded = controller.loadMacro(name);
            System.out.println(
                    "Macro '" + loaded.getName() + "' cargada en memoria ("
                            + loaded.getEvents().size() + " eventos). Pulsa F10 para reproducirla."
            );
        } catch (MacroRepository.MacroStorageException | IllegalStateException e) {
            System.out.println("[ERROR] " + e.getMessage());
        }
    }

    private static boolean isConfirmationYes(String answer) {
        if (answer == null) {
            return false;
        }
        String normalized = answer.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("s")
                || normalized.equals("si")
                || normalized.equals("sí")
                || normalized.equals("y")
                || normalized.equals("yes");
    }
}
