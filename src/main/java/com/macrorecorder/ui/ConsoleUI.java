package com.macrorecorder.ui;

import com.macrorecorder.core.MacroController;
import com.macrorecorder.model.Macro;

/**
 * Interfaz de consola para mostrar el estado y los controles del grabador de macros.
 */
public class ConsoleUI implements MacroController.Listener {

    /**
     * Muestra el mensaje inicial con los controles disponibles.
     */
    public void printBanner() {
        System.out.println("=== Grabador de macros (consola) ===");
        System.out.println("Controles:");
        System.out.println("  F9  - Grabar / detener grabación");
        System.out.println("  F10 - Reproducir la última macro una vez");
        System.out.println("  F12 - Detener reproducción o grabación (en IDLE, cierra el programa)");
        System.out.println("[ESTADO: IDLE] Listo.");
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
}
