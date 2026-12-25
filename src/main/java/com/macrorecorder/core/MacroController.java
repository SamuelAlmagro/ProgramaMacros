package com.macrorecorder.core;

import com.macrorecorder.model.Macro;
import com.macrorecorder.model.MacroEvent;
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
    private final Object stateLock = new Object();

    private State state = State.IDLE;
    private Macro lastMacro;
    private volatile Listener listener;

    public MacroController(Recorder recorder, Player player) {
        this.recorder = Objects.requireNonNull(recorder, "recorder must not be null");
        this.player = Objects.requireNonNull(player, "player must not be null");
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
