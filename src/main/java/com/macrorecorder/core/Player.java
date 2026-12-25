package com.macrorecorder.core;

import com.macrorecorder.input.InputSimulator;
import com.macrorecorder.model.Macro;
import com.macrorecorder.model.MacroEvent;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Reproduce una {@link Macro} en un hilo independiente con esperas interrumpibles.
 * Al finalizar o detenerse, libera cualquier tecla o botón que siga pulsado.
 */
public class Player {

    private static final long STOP_JOIN_TIMEOUT_MS = 2000L;

    private final InputSimulator simulator;
    private final AtomicBoolean playing = new AtomicBoolean(false);
    private final Object lifecycleLock = new Object();

    private Thread playbackThread;

    public Player(InputSimulator simulator) {
        this.simulator = Objects.requireNonNull(simulator, "simulator must not be null");
    }

    /**
     * Inicia la reproducción de la macro indicada una sola vez en un hilo aparte.
     *
     * @param macro      macro a reproducir
     * @param onFinished callback que recibe {@code true} si terminó completa o {@code false} si se detuvo
     */
    public void play(Macro macro, Consumer<Boolean> onFinished) {
        Objects.requireNonNull(macro, "macro must not be null");
        List<MacroEvent> snapshot = List.copyOf(macro.getEvents());

        synchronized (lifecycleLock) {
            if (!playing.compareAndSet(false, true)) {
                throw new IllegalStateException("Player is already running");
            }

            Thread thread = new Thread(() -> runPlayback(snapshot, onFinished), "macro-player");
            thread.setDaemon(true);
            this.playbackThread = thread;
            thread.start();
        }
    }

    /**
     * Solicita detener la reproducción inmediatamente e interrumpe cualquier espera en curso.
     */
    public void stop() {
        Thread threadToStop;
        synchronized (lifecycleLock) {
            playing.set(false);
            threadToStop = this.playbackThread;
            if (threadToStop != null) {
                threadToStop.interrupt();
            }
        }

        if (threadToStop != null && threadToStop != Thread.currentThread()) {
            try {
                threadToStop.join(STOP_JOIN_TIMEOUT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Indica si hay una reproducción en curso.
     */
    public boolean isPlaying() {
        return playing.get();
    }

    private void runPlayback(List<MacroEvent> events, Consumer<Boolean> onFinished) {
        boolean completed = true;
        try {
            for (MacroEvent event : events) {
                if (!playing.get() || Thread.currentThread().isInterrupted()) {
                    completed = false;
                    break;
                }

                long delayMs = event.delayMs();
                if (delayMs > 0L) {
                    try {
                        Thread.sleep(delayMs);
                    } catch (InterruptedException e) {
                        // Se interrumpió la espera para detener la reproducción al instante.
                        completed = false;
                        break;
                    }
                }

                if (!playing.get() || Thread.currentThread().isInterrupted()) {
                    completed = false;
                    break;
                }

                simulator.execute(event);
            }
        } finally {
            // Garantiza que ninguna tecla ni botón quede pulsado al parar o al terminar.
            simulator.releaseAll();

            synchronized (lifecycleLock) {
                playing.set(false);
                if (playbackThread == Thread.currentThread()) {
                    playbackThread = null;
                }
            }

            if (onFinished != null) {
                onFinished.accept(completed);
            }
        }
    }
}
