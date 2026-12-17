package com.macrorecorder.input;

import com.github.kwhat.jnativehook.GlobalScreen;
import com.github.kwhat.jnativehook.NativeHookException;
import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.keyboard.NativeKeyListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseInputListener;
import com.github.kwhat.jnativehook.mouse.NativeMouseWheelEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseWheelListener;
import com.macrorecorder.model.EventType;
import com.macrorecorder.model.MacroEvent;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Implementación de {@link InputCapture} basada en JNativeHook.
 * Traduce los eventos nativos de teclado y ratón a {@link MacroEvent} sin bloquear los callbacks.
 */
public class JNativeHookCapture implements InputCapture {

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean stopTriggered = new AtomicBoolean(false);
    private final Object timingLock = new Object();
    private final NativeListener nativeListener = new NativeListener();

    private volatile Consumer<MacroEvent> eventListener;
    private volatile Runnable onStopRequested;
    private boolean hasPreviousEvent;
    private long lastEventNanos;

    @Override
    public void start(Consumer<MacroEvent> eventListener, Runnable onStopRequested) {
        Objects.requireNonNull(eventListener, "eventListener must not be null");
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Input capture is already running");
        }

        this.eventListener = eventListener;
        this.onStopRequested = onStopRequested;
        this.stopTriggered.set(false);
        synchronized (timingLock) {
            this.hasPreviousEvent = false;
            this.lastEventNanos = 0L;
        }

        disableLibraryLogging();
        registerListeners();

        try {
            if (!GlobalScreen.isNativeHookRegistered()) {
                GlobalScreen.registerNativeHook();
            }
        } catch (NativeHookException e) {
            unregisterListeners();
            running.set(false);
            this.eventListener = null;
            this.onStopRequested = null;
            throw new IllegalStateException("Failed to register native input hook", e);
        }
    }

    @Override
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }

        unregisterListeners();
        try {
            if (GlobalScreen.isNativeHookRegistered()) {
                GlobalScreen.unregisterNativeHook();
            }
        } catch (NativeHookException e) {
            throw new IllegalStateException("Failed to unregister native input hook", e);
        } finally {
            this.eventListener = null;
            this.onStopRequested = null;
        }
    }

    @Override
    public boolean isRunning() {
        return running.get();
    }

    private void registerListeners() {
        GlobalScreen.addNativeKeyListener(nativeListener);
        GlobalScreen.addNativeMouseListener(nativeListener);
        GlobalScreen.addNativeMouseMotionListener(nativeListener);
        GlobalScreen.addNativeMouseWheelListener(nativeListener);
    }

    private void unregisterListeners() {
        GlobalScreen.removeNativeKeyListener(nativeListener);
        GlobalScreen.removeNativeMouseListener(nativeListener);
        GlobalScreen.removeNativeMouseMotionListener(nativeListener);
        GlobalScreen.removeNativeMouseWheelListener(nativeListener);
    }

    private static void disableLibraryLogging() {
        // Evita que JNativeHook sature la consola con trazas internas de cada evento.
        Logger logger = Logger.getLogger(GlobalScreen.class.getPackage().getName());
        logger.setLevel(Level.WARNING);
        logger.setUseParentHandlers(false);
    }

    private void emitEvent(EventType type, int code, int x, int y) {
        Consumer<MacroEvent> listener = this.eventListener;
        if (!running.get() || listener == null) {
            return;
        }

        long now = System.nanoTime();
        long delayMs;
        synchronized (timingLock) {
            if (!hasPreviousEvent) {
                delayMs = 0L;
                hasPreviousEvent = true;
            } else {
                delayMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(now - lastEventNanos));
            }
            lastEventNanos = now;
        }

        listener.accept(new MacroEvent(type, code, x, y, delayMs));
    }

    private static boolean isReservedHotkey(int keyCode) {
        return keyCode == NativeKeyEvent.VC_F9
                || keyCode == NativeKeyEvent.VC_F10
                || keyCode == NativeKeyEvent.VC_F12;
    }

    private void triggerStopIfRequested() {
        Runnable stopCallback = this.onStopRequested;
        if (stopCallback != null && stopTriggered.compareAndSet(false, true)) {
            stopCallback.run();
        }
    }

    private final class NativeListener implements NativeKeyListener, NativeMouseInputListener, NativeMouseWheelListener {

        @Override
        public void nativeKeyPressed(NativeKeyEvent e) {
            int keyCode = e.getKeyCode();
            if (isReservedHotkey(keyCode)) {
                if (keyCode == NativeKeyEvent.VC_F12) {
                    triggerStopIfRequested();
                }
                return;
            }
            emitEvent(EventType.KEY_DOWN, keyCode, 0, 0);
        }

        @Override
        public void nativeKeyReleased(NativeKeyEvent e) {
            int keyCode = e.getKeyCode();
            if (isReservedHotkey(keyCode)) {
                return;
            }
            emitEvent(EventType.KEY_UP, keyCode, 0, 0);
        }

        @Override
        public void nativeMousePressed(NativeMouseEvent e) {
            emitEvent(EventType.MOUSE_DOWN, e.getButton(), e.getX(), e.getY());
        }

        @Override
        public void nativeMouseReleased(NativeMouseEvent e) {
            emitEvent(EventType.MOUSE_UP, e.getButton(), e.getX(), e.getY());
        }

        @Override
        public void nativeMouseMoved(NativeMouseEvent e) {
            emitEvent(EventType.MOUSE_MOVE, 0, e.getX(), e.getY());
        }

        @Override
        public void nativeMouseDragged(NativeMouseEvent e) {
            // El arrastre se representa como movimiento de ratón mientras un botón permanece pulsado.
            emitEvent(EventType.MOUSE_MOVE, 0, e.getX(), e.getY());
        }

        @Override
        public void nativeMouseWheelMoved(NativeMouseWheelEvent e) {
            emitEvent(EventType.MOUSE_WHEEL, e.getWheelRotation(), e.getX(), e.getY());
        }
    }
}
