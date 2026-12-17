package com.macrorecorder.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Representa una macro compuesta por un nombre y una secuencia ordenada de eventos.
 */
public class Macro {

    private String name;
    private List<MacroEvent> events;

    /**
     * Constructor vacío requerido para deserialización y creación inicial.
     */
    public Macro() {
        this.name = "";
        this.events = new ArrayList<>();
    }

    /**
     * Crea una macro vacía con el nombre indicado.
     */
    public Macro(String name) {
        this(name, List.of());
    }

    /**
     * Crea una macro con nombre y una copia de la lista de eventos indicada.
     */
    public Macro(String name, List<MacroEvent> events) {
        this.name = name != null ? name : "";
        this.events = copyEvents(events);
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name != null ? name : "";
    }

    /**
     * Devuelve una vista de solo lectura de los eventos de la macro.
     */
    public List<MacroEvent> getEvents() {
        return Collections.unmodifiableList(events);
    }

    public void setEvents(List<MacroEvent> events) {
        this.events = copyEvents(events);
    }

    /**
     * Añade un evento al final de la macro.
     */
    public void addEvent(MacroEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        this.events.add(event);
    }

    /**
     * Elimina todos los eventos de la macro.
     */
    public void clearEvents() {
        this.events.clear();
    }

    private static List<MacroEvent> copyEvents(List<MacroEvent> events) {
        return events != null ? new ArrayList<>(List.copyOf(events)) : new ArrayList<>();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Macro macro)) {
            return false;
        }
        return Objects.equals(name, macro.name) && Objects.equals(events, macro.events);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, events);
    }

    @Override
    public String toString() {
        return "Macro{name='" + name + "', events=" + events.size() + "}";
    }
}
