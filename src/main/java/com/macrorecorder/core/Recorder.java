package com.macrorecorder.core;

import com.macrorecorder.model.Macro;
import com.macrorecorder.model.MacroEvent;
import java.util.Objects;

/**
 * Graba eventos de entrada en memoria dentro de una instancia de {@link Macro}.
 * El primer evento de cada grabación siempre se guarda con retardo cero.
 */
public class Recorder {

    private Macro currentMacro = new Macro("macro");
    private boolean recording;
    private boolean hasFirstEvent;

    /**
     * Inicia una nueva grabación en memoria con el nombre indicado.
     */
    public synchronized void start(String macroName) {
        String name = (macroName != null && !macroName.isBlank()) ? macroName : "macro";
        this.currentMacro = new Macro(name);
        this.recording = true;
        this.hasFirstEvent = false;
    }

    /**
     * Registra un evento si la grabación está activa.
     */
    public synchronized void record(MacroEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        if (!recording) {
            return;
        }

        if (!hasFirstEvent) {
            hasFirstEvent = true;
            currentMacro.addEvent(new MacroEvent(event.type(), event.code(), event.x(), event.y(), 0L));
        } else {
            currentMacro.addEvent(event);
        }
    }

    /**
     * Detiene la grabación actual y devuelve una copia de la macro grabada.
     */
    public synchronized Macro stop() {
        this.recording = false;
        return new Macro(currentMacro.getName(), currentMacro.getEvents());
    }

    /**
     * Indica si el grabador está capturando eventos actualmente.
     */
    public synchronized boolean isRecording() {
        return recording;
    }

    /**
     * Devuelve la cantidad de eventos acumulados en la grabación actual.
     */
    public synchronized int getEventCount() {
        return currentMacro.getEvents().size();
    }
}
