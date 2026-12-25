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
import com.sun.jna.platform.win32.WinDef;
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
    private final AtomicBoolean f9Down = new AtomicBoolean(false);
    private final AtomicBoolean f10Down = new AtomicBoolean(false);
    private final AtomicBoolean f12Down = new AtomicBoolean(false);
    private final Object timingLock = new Object();
    private final NativeListener nativeListener = new NativeListener();

    private volatile Consumer<MacroEvent> eventListener;
    private volatile Runnable onRecordToggle;
    private volatile Runnable onPlayRequested;
    private volatile Runnable onStopRequested;
    private boolean hasPreviousEvent;
    private long lastEventNanos;

    @Override
    public void start(
            Consumer<MacroEvent> eventListener,
            Runnable onRecordToggle,
            Runnable onPlayRequested,
            Runnable onStopRequested
    ) {
        Objects.requireNonNull(eventListener, "eventListener must not be null");
        if (!running.compareAndSet(false, true)) {
            throw new IllegalStateException("Input capture is already running");
        }

        this.eventListener = eventListener;
        this.onRecordToggle = onRecordToggle;
        this.onPlayRequested = onPlayRequested;
        this.onStopRequested = onStopRequested;
        resetHotkeyStates();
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
            clearCallbacks();
            resetHotkeyStates();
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
            clearCallbacks();
            resetHotkeyStates();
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

    private void clearCallbacks() {
        this.eventListener = null;
        this.onRecordToggle = null;
        this.onPlayRequested = null;
        this.onStopRequested = null;
    }

    private void resetHotkeyStates() {
        f9Down.set(false);
        f10Down.set(false);
        f12Down.set(false);
    }

    private boolean handleHotkeyPressed(int keyCode) {
        // Evita múltiples disparos por auto-repetición mientras se mantiene pulsada la tecla.
        return switch (keyCode) {
            case NativeKeyEvent.VC_F9 -> {
                if (f9Down.compareAndSet(false, true)) {
                    runCallback(onRecordToggle);
                }
                yield true;
            }
            case NativeKeyEvent.VC_F10 -> {
                if (f10Down.compareAndSet(false, true)) {
                    runCallback(onPlayRequested);
                }
                yield true;
            }
            case NativeKeyEvent.VC_F12 -> {
                if (f12Down.compareAndSet(false, true)) {
                    runCallback(onStopRequested);
                }
                yield true;
            }
            default -> false;
        };
    }

    private boolean handleHotkeyReleased(int keyCode) {
        return switch (keyCode) {
            case NativeKeyEvent.VC_F9 -> {
                f9Down.set(false);
                yield true;
            }
            case NativeKeyEvent.VC_F10 -> {
                f10Down.set(false);
                yield true;
            }
            case NativeKeyEvent.VC_F12 -> {
                f12Down.set(false);
                yield true;
            }
            default -> false;
        };
    }

    private static void runCallback(Runnable callback) {
        if (callback != null) {
            callback.run();
        }
    }

    /**
     * Resuelve el Virtual-Key real de Windows usando {@code getRawCode()} y {@code keyLocation},
     * porque {@code getKeyCode()} de JNativeHook remapea teclas OEM al layout US-QWERTY.
     */
    private static int resolveVirtualKey(NativeKeyEvent e) {
        int rawCode = e.getRawCode();
        int location = e.getKeyLocation();

        if (location == NativeKeyEvent.KEY_LOCATION_RIGHT) {
            return switch (rawCode) {
                case 0x10 -> 0xA1; // VK_RSHIFT
                case 0x11 -> 0xA3; // VK_RCONTROL
                case 0x12 -> 0xA5; // VK_RMENU (AltGr)
                case 0x5B -> 0x5C; // VK_RWIN
                default -> rawCode;
            };
        }

        if (location == NativeKeyEvent.KEY_LOCATION_LEFT) {
            return switch (rawCode) {
                case 0x10 -> 0xA0; // VK_LSHIFT
                case 0x11 -> 0xA2; // VK_LCONTROL
                case 0x12 -> 0xA4; // VK_LMENU
                default -> rawCode;
            };
        }

        return rawCode;
    }

    /**
     * Calcula el scancode físico de Windows a partir de {@code getRawCode()} y el {@code HKL}
     * efectivo (priorizando el layout de la ventana en primer plano si difiere del hilo de Java).
     */
    private static int captureScanCode(NativeKeyEvent e) {
        int keyCode = e.getKeyCode();
        int location = e.getKeyLocation();
        int vk = resolveVirtualKey(e);

        WinDef.HKL effectiveHkl = KeyMapper.chooseEffectiveLayout(
                KeyMapper.getCurrentThreadKeyboardLayout(),
                KeyMapper.getForegroundKeyboardLayout()
        );

        int scanCode;
        if (location == NativeKeyEvent.KEY_LOCATION_NUMPAD && vk == 0x0D) {
            // Enter del teclado numérico lleva prefijo extendido 0xE0.
            scanCode = 0xE01C;
        } else {
            scanCode = KeyMapper.mapVirtualKeyToScanCode(vk, effectiveHkl);
            if (location == NativeKeyEvent.KEY_LOCATION_NUMPAD && (scanCode & 0xFF00) == 0xE000 && vk != 0x6F) {
                // Con Bloq Núm apagado, la navegación del numérico no es extendida (salvo '/' 0x6F).
                scanCode = scanCode & 0x00FF;
            }
        }

        // Respaldo si MapVirtualKeyEx devolvió 0.
        if (scanCode == 0) {
            scanCode = fallbackScanCodeFromKeyCode(keyCode, location);
        }

        return scanCode;
    }

    private static int fallbackScanCodeFromKeyCode(int keyCode, int location) {
        if (location == NativeKeyEvent.KEY_LOCATION_RIGHT) {
            return switch (keyCode) {
                case NativeKeyEvent.VC_CONTROL -> 0xE01D;
                case NativeKeyEvent.VC_ALT -> 0xE038;
                case NativeKeyEvent.VC_SHIFT -> 0x0036;
                case NativeKeyEvent.VC_META -> 0xE05C;
                default -> keyCode;
            };
        }
        return keyCode;
    }

    private final class NativeListener implements NativeKeyListener, NativeMouseInputListener, NativeMouseWheelListener {

        @Override
        public void nativeKeyPressed(NativeKeyEvent e) {
            if (handleHotkeyPressed(e.getKeyCode())) {
                return;
            }
            emitEvent(EventType.KEY_DOWN, captureScanCode(e), 0, 0);
        }

        @Override
        public void nativeKeyReleased(NativeKeyEvent e) {
            if (handleHotkeyReleased(e.getKeyCode())) {
                return;
            }
            emitEvent(EventType.KEY_UP, captureScanCode(e), 0, 0);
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
