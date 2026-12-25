package com.macrorecorder.input;

import com.macrorecorder.model.MacroEvent;

/**
 * Contrato para simular eventos de teclado y ratón durante la reproducción de una macro.
 */
public interface InputSimulator {

    /**
     * Simula un único evento de macro.
     */
    void execute(MacroEvent event);

    /**
     * Libera todas las teclas y botones del ratón que hayan quedado pulsados.
     */
    void releaseAll();
}
