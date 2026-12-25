package com.macrorecorder.input;

import com.github.kwhat.jnativehook.keyboard.NativeKeyEvent;
import com.github.kwhat.jnativehook.mouse.NativeMouseEvent;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.platform.win32.WinDef;
import java.awt.event.InputEvent;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Traduce códigos de teclado a scancodes de Windows (para {@code SendInput})
 * y botones de ratón a máscaras de AWT (para {@link java.awt.Robot}).
 */
public class KeyMapper {

    // Constante Win32 MAPVK_VK_TO_VSC_EX: devuelve el scancode con prefijo 0xE0/0xE1 en teclas extendidas.
    private static final int MAPVK_VK_TO_VSC_EX = 4;
    private static final int VK_PAUSE = 0x13;
    private static final int VK_NUMLOCK = 0x90;

    // Código de libuiohook para la tecla ISO '<' '>' (en hardware Windows es 0x56 sin flag extendido).
    private static final int VC_LESSER_GREATER = 0x0E46;
    private static final int WINDOWS_OEM_102_SCANCODE = 0x0056;
    private static final int MAX_STANDARD_SCANCODE = 0x0058;

    /**
     * Scancode hardware de Windows y si requiere el flag {@code KEYEVENTF_EXTENDEDKEY}.
     */
    public record ScanCode(int code, boolean extended) {
    }

    /**
     * Devuelve el layout de teclado ({@code HKL}) del hilo actual de Java.
     */
    public static WinDef.HKL getCurrentThreadKeyboardLayout() {
        return User32.INSTANCE.GetKeyboardLayout(0);
    }

    /**
     * Devuelve el layout de teclado ({@code HKL}) del hilo de la ventana en primer plano.
     */
    public static WinDef.HKL getForegroundKeyboardLayout() {
        WinDef.HWND foregroundWindow = User32.INSTANCE.GetForegroundWindow();
        if (foregroundWindow == null) {
            return null;
        }
        int threadId = User32.INSTANCE.GetWindowThreadProcessId(foregroundWindow, null);
        if (threadId == 0) {
            return null;
        }
        return User32.INSTANCE.GetKeyboardLayout(threadId);
    }

    /**
     * Elige el layout efectivo: si el hilo de Java y la ventana en primer plano tienen distinto
     * {@code HKL}, usa el de la ventana en primer plano.
     */
    public static WinDef.HKL chooseEffectiveLayout(WinDef.HKL javaLayout, WinDef.HKL foregroundLayout) {
        if (foregroundLayout != null && !sameHkl(javaLayout, foregroundLayout)) {
            return foregroundLayout;
        }
        return javaLayout != null ? javaLayout : foregroundLayout;
    }

    /**
     * Compara dos {@code HKL} por su valor numérico de puntero.
     */
    public static boolean sameHkl(WinDef.HKL first, WinDef.HKL second) {
        return hklValue(first) == hklValue(second);
    }

    /**
     * Formatea un {@code HKL} en hexadecimal para depuración.
     */
    public static String formatHkl(WinDef.HKL hkl) {
        return String.format("0x%08X", hklValue(hkl));
    }

    private static long hklValue(WinDef.HKL hkl) {
        if (hkl == null || hkl.getPointer() == null) {
            return 0L;
        }
        return Pointer.nativeValue(hkl.getPointer());
    }

    /**
     * Traduce un Virtual-Key de Windows ({@code vkCode}) a scancode usando {@code MapVirtualKeyEx}
     * con el {@code HKL} indicado. Devuelve el scancode con prefijo {@code 0xE000} para teclas extendidas.
     */
    public static int mapVirtualKeyToScanCode(int vk, WinDef.HKL hkl) {
        if (vk <= 0) {
            return 0;
        }
        if (vk == VK_NUMLOCK) {
            // En SendInput, NumLock requiere KEYEVENTF_EXTENDEDKEY con el scancode 0x45.
            return 0xE045;
        }
        if (vk == VK_PAUSE) {
            return 0x0045;
        }
        return User32.INSTANCE.MapVirtualKeyEx(vk, MAPVK_VK_TO_VSC_EX, hkl);
    }

    /**
     * Traduce un scancode codificado ({@code 0xE0__}/{@code 0x0E__} para extendidas o {@code 0x01}–{@code 0x58})
     * al scancode físico de Windows para {@code SendInput} con {@code KEYEVENTF_SCANCODE}.
     */
    public Optional<ScanCode> toWindowsScanCode(int encodedScanCode) {
        if (encodedScanCode <= 0) {
            return Optional.empty();
        }

        if (encodedScanCode == VC_LESSER_GREATER) {
            return Optional.of(new ScanCode(WINDOWS_OEM_102_SCANCODE, false));
        }

        if (encodedScanCode == NativeKeyEvent.VC_PAUSE) {
            return Optional.of(new ScanCode(0x0045, false));
        }

        int prefix = encodedScanCode & 0xFF00;
        if (prefix == 0xE000 || prefix == 0x0E00) {
            int scanCode = encodedScanCode & 0x00FF;
            return scanCode > 0 ? Optional.of(new ScanCode(scanCode, true)) : Optional.empty();
        }

        if (encodedScanCode <= MAX_STANDARD_SCANCODE) {
            return Optional.of(new ScanCode(encodedScanCode, false));
        }

        return Optional.empty();
    }

    /**
     * Traduce un botón de ratón de JNativeHook a la máscara esperada por {@link java.awt.Robot}.
     * En JNativeHook, BUTTON1 es izquierdo, BUTTON2 es derecho y BUTTON3 es central.
     */
    public OptionalInt toAwtMouseButtonMask(int nativeButton) {
        return switch (nativeButton) {
            case NativeMouseEvent.BUTTON1 -> OptionalInt.of(InputEvent.BUTTON1_DOWN_MASK);
            case NativeMouseEvent.BUTTON2 -> OptionalInt.of(InputEvent.BUTTON3_DOWN_MASK);
            case NativeMouseEvent.BUTTON3 -> OptionalInt.of(InputEvent.BUTTON2_DOWN_MASK);
            case NativeMouseEvent.BUTTON4, NativeMouseEvent.BUTTON5 -> toExtraButtonMask(nativeButton);
            default -> OptionalInt.empty();
        };
    }

    private static OptionalInt toExtraButtonMask(int nativeButton) {
        try {
            return OptionalInt.of(InputEvent.getMaskForButton(nativeButton));
        } catch (IllegalArgumentException e) {
            return OptionalInt.empty();
        }
    }
}
