package com.macrorecorder.model;

import java.util.Objects;

/**
 * Evento individual dentro de una macro.
 * Almacena el tipo de evento, el código original de JNativeHook (o desplazamiento de rueda),
 * las coordenadas del ratón y el retardo en milisegundos respecto al evento anterior.
 */
public record MacroEvent(EventType type, int code, int x, int y, long delayMs) {

    /**
     * Valida los invariantes básicos del evento.
     */
    public MacroEvent {
        Objects.requireNonNull(type, "type must not be null");
        if (delayMs < 0) {
            throw new IllegalArgumentException("delayMs must not be negative: " + delayMs);
        }
    }
}
