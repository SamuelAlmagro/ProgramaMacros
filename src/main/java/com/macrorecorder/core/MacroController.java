package com.macrorecorder.core;

import com.macrorecorder.model.Macro;
import com.macrorecorder.model.MacroEvent;
import com.macrorecorder.storage.MacroRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Coordina el estado global del grabador de macros ({@link State#IDLE}, {@link State#RECORDING}, {@link State#PLAYING}).
 */
public class MacroController {

    private static final String DEFAULT_MACRO_NAME = "macro";

    public enum State {
        IDLE,
        RECORDING,
        PLAYING
    }

    /**
     * Notificaciones emitidas por el controlador hacia las capas de interfaz.
     */
    public interface Listener {
        void onRecordingStarted();

        void onRecordingStopped(Macro macro);

        void onPlaybackStarted(Macro macro);

        void onPlaybackFinished(Macro macro, boolean stopped);

        void onPlaybackRejectedEmpty();

        void onExitRequested();

        default void onStateChanged(State newState) {
        }

        default void onMacroSaved(String name, Path path) {
        }

        default void onMacroLoaded(Macro macro) {
        }

        default void onMacroDeleted(String name) {
        }
    }

    private final Recorder recorder;
    private final Player player;
    private final MacroRepository repository;
    private final Object stateLock = new Object();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private State state = State.IDLE;
    private Macro lastMacro;

    public MacroController(Recorder recorder, Player player) {
        this(recorder, player, null);
    }

    public MacroController(Recorder recorder, Player player, MacroRepository repository) {
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.player = Objects.requireNonNull(player, "player must not be null");
        this.repository = repository;
    }

    /**
     * Sustituye la lista de listeners por uno único (o la vacía si es {@code null}).
     */
    public void setListener(Listener listener) {
        listeners.clear();
        if (listener != null) {
            listeners.add(listener);
        }
    }

    /**
     * Registra un listener adicional para recibir cambios de estado y eventos del controlador.
     */
    public void addListener(Listener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    /**
     * Elimina un listener registrado previamente.
     */
    public void removeListener(Listener listener) {
        if (listener != null) {
            listeners.remove(listener);
        }
    }

    /**
     * Recibe un evento capturado y solo lo envía al {@link Recorder} en estado RECORDING.
     */
    public void handleEvent(MacroEvent event) {
        if (event == null) {
            return;
        }
        synchronized (stateLock) {
            if (state == State.RECORDING) {
                recorder.record(event);
            }
        }
    }

    /**
     * Acción de F9: inicia o detiene la grabación cuando no se está reproduciendo.
     */
    public void toggleRecording() {
        Macro recorded = null;
        boolean started = false;

        synchronized (stateLock) {
            if (state == State.IDLE) {
                recorder.start(DEFAULT_MACRO_NAME);
                state = State.RECORDING;
                started = true;
            } else if (state == State.RECORDING) {
                recorded = recorder.stop();
                lastMacro = recorded;
                state = State.IDLE;
            } else {
                return;
            }
        }

        if (started) {
            notifyStateChanged(State.RECORDING);
            notifyRecordingStarted();
        } else {
            notifyStateChanged(State.IDLE);
            notifyRecordingStopped(recorded);
        }
    }

    /**
     * Acción de F10: reproduce una vez la última macro grabada si el sistema está en IDLE.
     */
    public void playLastMacro() {
        Macro macroToPlay;

        synchronized (stateLock) {
            if (state != State.IDLE) {
                return;
            }
            if (lastMacro == null || lastMacro.getEvents().isEmpty()) {
                macroToPlay = null;
            } else {
                macroToPlay = lastMacro;
                state = State.PLAYING;
            }
        }

        if (macroToPlay == null) {
            notifyPlaybackRejectedEmpty();
            return;
        }

        notifyStateChanged(State.PLAYING);
        notifyPlaybackStarted(macroToPlay);

        try {
            player.play(macroToPlay, completed -> onPlaybackEnded(macroToPlay, completed));
        } catch (RuntimeException e) {
            onPlaybackEnded(macroToPlay, false);
            throw e;
        }
    }

    /**
     * Acción de F12: detiene la reproducción o la grabación activa; en estado IDLE solicita salir.
     */
    public void stopOrExit() {
        State previousState;
        Macro recorded = null;

        synchronized (stateLock) {
            previousState = state;
            if (previousState == State.RECORDING) {
                recorded = recorder.stop();
                lastMacro = recorded;
                state = State.IDLE;
            }
        }

        if (previousState == State.PLAYING) {
            // Se detiene fuera del lock para evitar deadlock con el hilo de reproducción.
            player.stop();
        } else if (previousState == State.RECORDING) {
            notifyStateChanged(State.IDLE);
            notifyRecordingStopped(recorded);
        } else {
            notifyExitRequested();
        }
    }

    /**
     * Detiene de forma segura cualquier grabación o reproducción activa al cerrar el programa.
     */
    public void shutdown() {
        boolean wasPlaying;
        synchronized (stateLock) {
            wasPlaying = (state == State.PLAYING);
            if (state == State.RECORDING) {
                lastMacro = recorder.stop();
                state = State.IDLE;
            }
        }

        if (wasPlaying || player.isPlaying()) {
            player.stop();
        }
    }

    public State getState() {
        synchronized (stateLock) {
            return state;
        }
    }

    public Macro getLastMacro() {
        synchronized (stateLock) {
            return lastMacro != null ? new Macro(lastMacro.getName(), lastMacro.getEvents()) : null;
        }
    }

    /**
     * Devuelve el número de eventos capturados en la grabación actual (0 si no se está grabando).
     */
    public int getRecordingEventCount() {
        synchronized (stateLock) {
            return state == State.RECORDING ? recorder.getEventCount() : 0;
        }
    }

    /**
     * Calcula la duración total en milisegundos de una macro sumando sus retardos.
     */
    public long getMacroDurationMs(Macro macro) {
        if (macro == null) {
            return 0L;
        }
        long total = 0L;
        for (MacroEvent event : macro.getEvents()) {
            total += event.delayMs();
        }
        return total;
    }

    /**
     * Devuelve la carpeta configurada para guardar macros en disco.
     */
    public Path getStorageDirectory() {
        return requireRepository().getDirectory();
    }

    /**
     * Indica si hay una macro con eventos disponible en memoria para guardar.
     */
    public boolean hasMacroToSave() {
        synchronized (stateLock) {
            return lastMacro != null && !lastMacro.getEvents().isEmpty();
        }
    }

    /**
     * Comprueba si ya existe un archivo guardado para el nombre indicado.
     */
    public boolean macroFileExists(String name) {
        return requireRepository().exists(name);
    }

    /**
     * Guarda la última macro grabada o cargada en disco (solo permitido en estado IDLE).
     */
    public Path saveLastMacro(String name, boolean overwrite) {
        MacroRepository repo = requireRepository();
        Macro snapshot;
        synchronized (stateLock) {
            if (state != State.IDLE) {
                throw new IllegalStateException("Solo puedes guardar macros cuando el programa está en IDLE.");
            }
            if (lastMacro == null || lastMacro.getEvents().isEmpty()) {
                throw new IllegalStateException("No hay ninguna macro en memoria para guardar.");
            }
            snapshot = new Macro(name, lastMacro.getEvents());
        }

        Path savedPath = repo.save(snapshot, name, overwrite);
        String trimmedName = name.trim();
        synchronized (stateLock) {
            if (lastMacro != null && state == State.IDLE) {
                lastMacro.setName(trimmedName);
            }
        }
        notifyMacroSaved(trimmedName, savedPath);
        return savedPath;
    }

    /**
     * Lista los nombres de las macros guardadas en la carpeta de macros.
     */
    public List<String> listSavedMacros() {
        return requireRepository().list();
    }

    /**
     * Carga una macro desde disco y la deja como última macro activa para reproducirla con F10.
     */
    public Macro loadMacro(String name) {
        MacroRepository repo = requireRepository();
        synchronized (stateLock) {
            if (state != State.IDLE) {
                throw new IllegalStateException("Solo puedes cargar macros cuando el programa está en IDLE.");
            }
        }

        Macro loaded = repo.load(name);
        synchronized (stateLock) {
            if (state != State.IDLE) {
                throw new IllegalStateException("Solo puedes cargar macros cuando el programa está en IDLE.");
            }
            lastMacro = new Macro(loaded.getName(), loaded.getEvents());
        }
        notifyMacroLoaded(loaded);
        return loaded;
    }

    /**
     * Borra una macro guardada en disco (solo permitido en estado IDLE).
     */
    public void deleteMacro(String name) {
        MacroRepository repo = requireRepository();
        synchronized (stateLock) {
            if (state != State.IDLE) {
                throw new IllegalStateException("Solo puedes borrar macros cuando el programa está en IDLE.");
            }
        }

        repo.delete(name);
        notifyMacroDeleted(name);
    }

    private MacroRepository requireRepository() {
        if (repository == null) {
            throw new IllegalStateException("El repositorio de macros no está configurado.");
        }
        return repository;
    }

    private void onPlaybackEnded(Macro macro, boolean completed) {
        boolean transitioned = false;

        synchronized (stateLock) {
            if (state == State.PLAYING) {
                state = State.IDLE;
                transitioned = true;
            }
        }

        if (transitioned) {
            notifyStateChanged(State.IDLE);
            notifyPlaybackFinished(macro, !completed);
        }
    }

    private void notifyStateChanged(State newState) {
        for (Listener l : listeners) {
            l.onStateChanged(newState);
        }
    }

    private void notifyRecordingStarted() {
        for (Listener l : listeners) {
            l.onRecordingStarted();
        }
    }

    private void notifyRecordingStopped(Macro macro) {
        for (Listener l : listeners) {
            l.onRecordingStopped(macro);
        }
    }

    private void notifyPlaybackStarted(Macro macro) {
        for (Listener l : listeners) {
            l.onPlaybackStarted(macro);
        }
    }

    private void notifyPlaybackFinished(Macro macro, boolean stopped) {
        for (Listener l : listeners) {
            l.onPlaybackFinished(macro, stopped);
        }
    }

    private void notifyPlaybackRejectedEmpty() {
        for (Listener l : listeners) {
            l.onPlaybackRejectedEmpty();
        }
    }

    private void notifyExitRequested() {
        for (Listener l : listeners) {
            l.onExitRequested();
        }
    }

    private void notifyMacroSaved(String name, Path path) {
        for (Listener l : listeners) {
            l.onMacroSaved(name, path);
        }
    }

    private void notifyMacroLoaded(Macro macro) {
        for (Listener l : listeners) {
            l.onMacroLoaded(macro);
        }
    }

    private void notifyMacroDeleted(String name) {
        for (Listener l : listeners) {
            l.onMacroDeleted(name);
        }
    }
}
