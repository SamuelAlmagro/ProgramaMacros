package com.macrorecorder.core;

import com.macrorecorder.model.Macro;
import com.macrorecorder.model.MacroEvent;
import com.macrorecorder.storage.MacroRepository;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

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
     * Notificaciones emitidas por el controlador hacia la capa de interfaz.
     */
    public interface Listener {
        void onRecordingStarted();

        void onRecordingStopped(Macro macro);

        void onPlaybackStarted(Macro macro);

        void onPlaybackFinished(Macro macro, boolean stopped);

        void onPlaybackRejectedEmpty();

        void onExitRequested();
    }

    private final Recorder recorder;
    private final Player player;
    private final MacroRepository repository;
    private final Object stateLock = new Object();

    private State state = State.IDLE;
    private Macro lastMacro;
    private volatile Listener listener;

    public MacroController(Recorder recorder, Player player) {
        this(recorder, player, null);
    }

    public MacroController(Recorder recorder, Player player, MacroRepository repository) {
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.player = Objects.requireNonNull(player, "player must not be null");
        this.repository = repository;
    }

    public void setListener(Listener listener) {
        this.listener = listener;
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
        Listener currentListener = this.listener;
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

        if (currentListener != null) {
            if (started) {
                currentListener.onRecordingStarted();
            } else {
                currentListener.onRecordingStopped(recorded);
            }
        }
    }

    /**
     * Acción de F10: reproduce una vez la última macro grabada si el sistema está en IDLE.
     */
    public void playLastMacro() {
        Listener currentListener = this.listener;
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
            if (currentListener != null) {
                currentListener.onPlaybackRejectedEmpty();
            }
            return;
        }

        if (currentListener != null) {
            currentListener.onPlaybackStarted(macroToPlay);
        }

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
        Listener currentListener = this.listener;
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
            if (currentListener != null) {
                currentListener.onRecordingStopped(recorded);
            }
        } else if (currentListener != null) {
            currentListener.onExitRequested();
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
        synchronized (stateLock) {
            if (lastMacro != null && state == State.IDLE) {
                lastMacro.setName(name.trim());
            }
        }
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
        return loaded;
    }

    private MacroRepository requireRepository() {
        if (repository == null) {
            throw new IllegalStateException("El repositorio de macros no está configurado.");
        }
        return repository;
    }

    private void onPlaybackEnded(Macro macro, boolean completed) {
        Listener currentListener = this.listener;
        boolean transitioned = false;

        synchronized (stateLock) {
            if (state == State.PLAYING) {
                state = State.IDLE;
                transitioned = true;
            }
        }

        if (transitioned && currentListener != null) {
            currentListener.onPlaybackFinished(macro, !completed);
        }
    }
}
