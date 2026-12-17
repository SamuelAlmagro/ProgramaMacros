package com.macrorecorder.input;

import com.macrorecorder.model.MacroEvent;
import java.util.function.Consumer;

/**
 * Contrato para la captura global de eventos de teclado y ratón.
 */
public interface InputCapture {

    /**
     * Inicia la captura enviando cada evento al consumidor indicado.
     */
    default void start(Consumer<MacroEvent> eventListener) {
        start(eventListener, null);
    }

    /**
     * Inicia la captura enviando cada evento al consumidor indicado y notificando si se solicita parada (F12).
     */
    void start(Consumer<MacroEvent> eventListener, Runnable onStopRequested);

    /**
     * Detiene la captura y libera los recursos asociados.
     */
    void stop();

    /**
     * Indica si la captura está activa actualmente.
     */
    boolean isRunning();
}
